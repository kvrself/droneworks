package com.lowtierchud.droneworks.remote;

import com.lowtierchud.droneworks.Droneworks;
import com.lowtierchud.droneworks.DroneworksConfig;
import com.lowtierchud.droneworks.content.CommanderSeatBlock;
import com.lowtierchud.droneworks.content.DroneCameraBlock;
import com.lowtierchud.droneworks.mixin.ChunkMapAccessor;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server-side drone remote view sessions. Deliberately MINIMAL — we do NOT force chunk loading or sub-level tracking
 * (every forcing attempt fought Sable's distance systems and caused desyncs: unbreakable ghost craft, dead Linked
 * Controller, and a "non-existent sub-level" packet flood + freeze). The remote view simply relocates the client
 * camera to a drone Sable is ALREADY syncing under its normal {@code sub_level_tracking_range} (default 320 blocks
 * from the operator's standing position). A session only:
 * <ul>
 *   <li>sends a {@link RemoteViewStatusPayload} so the client knows which seat/craft to point the camera at;</li>
 *   <li>validates the seat/craft still exist and enforces the configured operator-to-drone range (0 = unlimited,
 *       effective ceiling is Sable's 320-block tracking range) — a breach ends the session.</li>
 * </ul>
 * Loading/syncing a drone further than 320 blocks is left to a dedicated sub-level chunk-loading mod.
 */
@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class DroneRemoteSessions {
    private static final int STATUS_INTERVAL = 10;

    private record Session(UUID playerId, ResourceKey<Level> dimension, BlockPos seatPos) {
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static int tickCounter;

    // --- Prototype: stream terrain around the drone to the operator so it renders far from the body ---
    /** Radius (chunks) of terrain streamed around the drone. Keep near the client render distance. */
    private static final int STREAM_RADIUS = 6;
    /** Max chunks sent per tick per operator, so a moving drone doesn't spike bandwidth. */
    private static final int MAX_SENDS_PER_TICK = 8;
    /** Per-operator set of chunk positions (packed) we have streamed, so we can forget them when they leave. */
    private static final Map<UUID, LongOpenHashSet> STREAMED = new HashMap<>();
    /** Per-operator drone world centre while remote — read by the entity-tracking redirect (see TrackedEntityMixin). */
    private static final Map<UUID, Vec3> REMOTE_CENTER = new HashMap<>();
    /** Per-operator set of entity ids currently streamed from around the drone, so we can un-track them on the move. */
    private static final Map<UUID, IntOpenHashSet> STREAMED_ENTITIES = new HashMap<>();

    /**
     * The drone world position an operator is viewing remotely, or null if they are not in a remote session. Used by
     * {@link com.lowtierchud.droneworks.mixin.TrackedEntityMixin} to view entity visibility from the drone.
     */
    public static Vec3 remoteViewCenter(ServerPlayer player) {
        return player == null ? null : REMOTE_CENTER.get(player.getUUID());
    }

    private DroneRemoteSessions() {
    }

    /** Right-click toggle from the remote item: start a session if none, end the current one otherwise. */
    public static void toggle(ServerPlayer player, BlockPos seatPos, ResourceLocation dimension) {
        Session existing = SESSIONS.get(player.getUUID());
        if (existing != null) {
            end(player, existing, "droneworks.remote.disconnected");
            return;
        }
        if (seatPos == null || dimension == null) {
            player.displayClientMessage(Component.translatable("droneworks.remote.not_linked"), true);
            return;
        }
        if (!player.serverLevel().dimension().location().equals(dimension)) {
            player.displayClientMessage(Component.translatable("droneworks.remote.wrong_dimension"), true);
            return;
        }
        Session session = new Session(player.getUUID(), player.serverLevel().dimension(), seatPos);
        String failure = validate(player, session);
        if (failure != null) {
            player.displayClientMessage(Component.translatable(failure), true);
            return;
        }
        SESSIONS.put(player.getUUID(), session);
        sendStatus(player, session, true);
        player.displayClientMessage(Component.translatable("droneworks.remote.connected"), true);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        tickCounter++;
        List<UUID> ended = new ArrayList<>();
        for (Session session : List.copyOf(SESSIONS.values())) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(session.playerId());
            if (player == null) {
                ended.add(session.playerId()); // logged out; silently drop
                continue;
            }
            String failure = validate(player, session);
            if (failure != null) {
                end(player, session, failure);
                continue;
            }
            if (tickCounter % STATUS_INTERVAL == 0) {
                sendStatus(player, session, true);
            }
            streamTerrainAroundDrone(player, session);
        }
        ended.forEach(id -> {
            SESSIONS.remove(id);
            STREAMED.remove(id); // logged-out client is gone; just drop our tracking (no packets to send)
            STREAMED_ENTITIES.remove(id);
            REMOTE_CENTER.remove(id);
        });
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        SESSIONS.clear();
        STREAMED.clear();
        STREAMED_ENTITIES.clear();
        REMOTE_CENTER.clear();
    }

    /** Returns a failure message key, or null when the session is (still) valid. */
    private static String validate(ServerPlayer player, Session session) {
        if (player.isDeadOrDying()) {
            return "droneworks.remote.disconnected";
        }
        if (!player.serverLevel().dimension().equals(session.dimension())) {
            return "droneworks.remote.wrong_dimension";
        }
        ServerLevel level = player.serverLevel();
        var linkedBlock = level.getBlockState(session.seatPos()).getBlock();
        if (!(linkedBlock instanceof CommanderSeatBlock) && !(linkedBlock instanceof DroneCameraBlock)) {
            return "droneworks.remote.seat_missing";
        }
        if (findSubLevel(level, session.seatPos()) == null) {
            return "droneworks.remote.seat_missing"; // seat exists but is not on an assembled craft
        }
        double range = DroneworksConfig.REMOTE_RANGE.get();
        if (range > 0.0d) {
            Vec3 craftCenter = craftWorldCenter(level, session);
            if (craftCenter != null && player.position().distanceTo(craftCenter) > range) {
                return "droneworks.remote.out_of_range";
            }
        }
        return null;
    }

    private static void end(ServerPlayer player, Session session, String messageKey) {
        SESSIONS.remove(session.playerId());
        stopStreaming(player);
        sendStatus(player, session, false);
        player.displayClientMessage(Component.translatable(messageKey), true);
    }

    private static void sendStatus(ServerPlayer player, Session session, boolean active) {
        Vec3 center = active ? craftWorldCenter(player.serverLevel(), session) : Vec3.ZERO;
        if (center == null) {
            center = player.position();
        }
        boolean firstPerson = player.serverLevel().getBlockState(session.seatPos()).getBlock() instanceof DroneCameraBlock;
        PacketDistributor.sendToPlayer(player, new RemoteViewStatusPayload(active, session.seatPos(),
                center.x, center.y, center.z, DroneworksConfig.REMOTE_RANGE.get(), firstPerson));
    }

    /** The craft's current WORLD centre, straight from the sub-level's world-space bounding box. */
    private static Vec3 craftWorldCenter(ServerLevel level, Session session) {
        ServerSubLevel subLevel = level != null ? findSubLevel(level, session.seatPos()) : null;
        if (subLevel == null) {
            return null;
        }
        var center = subLevel.boundingBox().center();
        return new Vec3(center.x(), center.y(), center.z());
    }

    /**
     * PROTOTYPE — stream world terrain around the drone to the operator so it renders far from the operator's body.
     *
     * <p>Minecraft only streams chunks around the player's own body, so a remote camera hundreds of blocks away looks
     * into unrendered void. Here we (1) keep a bubble around the drone loaded, (2) tell the operator's client to
     * re-centre its chunk cache on the drone — crucially this makes the client ACCEPT the far chunks instead of
     * rejecting them (the reject-and-re-request flood is what froze earlier attempts) — and (3) stream the loaded
     * chunks, forgetting them as the drone moves on. The body's own surroundings unload while remote (the operator is
     * piloting by wireless redstone and isn't looking there); {@link #stopStreaming} restores them on exit.
     */
    private static void streamTerrainAroundDrone(ServerPlayer player, Session session) {
        ServerLevel level = player.serverLevel();
        Vec3 center = craftWorldCenter(level, session);
        if (center == null) {
            return;
        }
        REMOTE_CENTER.put(player.getUUID(), center); // let the entity-tracking redirect view from the drone
        int cx = SectionPos.blockToSectionCoord(Mth.floor(center.x));
        int cz = SectionPos.blockToSectionCoord(Mth.floor(center.z));
        ServerChunkCache chunkSource = level.getChunkSource();

        // Keep the bubble loaded server-side (self-expiring ticket, re-added each tick) so there is real data to stream.
        ChunkPos centerChunk = new ChunkPos(cx, cz);
        chunkSource.addRegionTicket(TicketType.PORTAL, centerChunk, STREAM_RADIUS + 1, centerChunk.getWorldPosition());
        // Pin the client's chunk-cache centre on the drone so it accepts these chunks.
        player.connection.send(new ClientboundSetChunkCacheCenterPacket(cx, cz));

        LongOpenHashSet sent = STREAMED.computeIfAbsent(player.getUUID(), key -> new LongOpenHashSet());

        // Forget chunks that have left the bubble.
        for (LongIterator it = sent.iterator(); it.hasNext(); ) {
            long packed = it.nextLong();
            int x = ChunkPos.getX(packed);
            int z = ChunkPos.getZ(packed);
            if (Math.abs(x - cx) > STREAM_RADIUS || Math.abs(z - cz) > STREAM_RADIUS) {
                player.connection.send(new ClientboundForgetLevelChunkPacket(new ChunkPos(x, z)));
                it.remove();
            }
        }

        // Send new, already-loaded chunks nearest-first, throttled per tick.
        int budget = MAX_SENDS_PER_TICK;
        for (int ring = 0; ring <= STREAM_RADIUS && budget > 0; ring++) {
            for (int dx = -ring; dx <= ring && budget > 0; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue; // walk one ring at a time, closest first
                    }
                    int x = cx + dx;
                    int z = cz + dz;
                    long packed = ChunkPos.asLong(x, z);
                    if (sent.contains(packed)) {
                        continue;
                    }
                    LevelChunk chunk = chunkSource.getChunkNow(x, z);
                    if (chunk == null) {
                        continue; // not generated/loaded yet — retry a later tick
                    }
                    player.connection.send(
                            new ClientboundLevelChunkWithLightPacket(chunk, chunkSource.getLightEngine(), null, null));
                    sent.add(packed);
                    if (--budget <= 0) {
                        break;
                    }
                }
            }
        }
        streamEntitiesAroundDrone(player, level, center);
    }

    /**
     * Show the operator the entities (mobs, items, and OTHER PLAYERS) near the drone. We reuse vanilla's entity
     * tracking: {@link com.lowtierchud.droneworks.mixin.TrackedEntityMixin} makes each entity's visibility test view
     * from the drone for this operator, and here we force that test to run each tick for entities in the bubble
     * (vanilla only re-runs it when the viewer moves, and the operator's body is parked). Entities that drift out of
     * the bubble are re-tested (now "far" from the drone → despawned for the operator).
     */
    private static void streamEntitiesAroundDrone(ServerPlayer player, ServerLevel level, Vec3 center) {
        ChunkMap chunkMap = level.getChunkSource().chunkMap;
        Int2ObjectMap<?> tracked = ((ChunkMapAccessor) chunkMap).getEntityMap();
        double radius = STREAM_RADIUS * 16.0d;
        AABB box = new AABB(center.x - radius, level.getMinBuildHeight(), center.z - radius,
                center.x + radius, level.getMaxBuildHeight(), center.z + radius);

        IntOpenHashSet current = new IntOpenHashSet();
        for (Entity entity : level.getEntities((Entity) null, box, entity -> entity != player)) {
            current.add(entity.getId());
            forceTrack(tracked, entity.getId(), player);
        }
        IntOpenHashSet previous = STREAMED_ENTITIES.put(player.getUUID(), current);
        if (previous != null) {
            for (int id : previous) {
                if (!current.contains(id)) {
                    forceTrack(tracked, id, player); // left the bubble → re-test → despawn for this operator
                }
            }
        }
    }

    /** Re-run vanilla's per-player visibility test for one entity id, if it is still tracked. */
    private static void forceTrack(Int2ObjectMap<?> tracked, int entityId, ServerPlayer player) {
        if (tracked.get(entityId) instanceof RemoteTrackedEntity trackedEntity) {
            trackedEntity.droneworks$forceUpdatePlayer(player);
        }
    }

    /** Forget every streamed chunk and put the operator's client view back on their own body. */
    private static void stopStreaming(ServerPlayer player) {
        UUID operatorId = player.getUUID();
        REMOTE_CENTER.remove(operatorId); // redirect views entity visibility from the body again
        restoreEntityTracking(player, STREAMED_ENTITIES.remove(operatorId));
        LongOpenHashSet sent = STREAMED.remove(operatorId);
        if (sent != null) {
            for (long packed : sent) {
                player.connection.send(
                        new ClientboundForgetLevelChunkPacket(new ChunkPos(ChunkPos.getX(packed), ChunkPos.getZ(packed))));
            }
        }
        // Recentre on the body and resend the body-area chunks the relocation dropped.
        ServerLevel level = player.serverLevel();
        ServerChunkCache chunkSource = level.getChunkSource();
        int cx = SectionPos.blockToSectionCoord(player.getBlockX());
        int cz = SectionPos.blockToSectionCoord(player.getBlockZ());
        player.connection.send(new ClientboundSetChunkCacheCenterPacket(cx, cz));
        int viewDistance = level.getServer().getPlayerList().getViewDistance();
        for (int dx = -viewDistance; dx <= viewDistance; dx++) {
            for (int dz = -viewDistance; dz <= viewDistance; dz++) {
                LevelChunk chunk = chunkSource.getChunkNow(cx + dx, cz + dz);
                if (chunk != null) {
                    player.connection.send(
                            new ClientboundLevelChunkWithLightPacket(chunk, chunkSource.getLightEngine(), null, null));
                }
            }
        }
    }

    /** Despawn the drone-area entities for the operator and re-show the ones around their own body. */
    private static void restoreEntityTracking(ServerPlayer player, IntOpenHashSet streamed) {
        ServerLevel level = player.serverLevel();
        ChunkMap chunkMap = level.getChunkSource().chunkMap;
        Int2ObjectMap<?> tracked = ((ChunkMapAccessor) chunkMap).getEntityMap();
        if (streamed != null) {
            for (int id : streamed) {
                forceTrack(tracked, id, player); // now far from the body → despawned for the operator
            }
        }
        double radius = level.getServer().getPlayerList().getViewDistance() * 16.0d;
        AABB box = new AABB(player.getX() - radius, level.getMinBuildHeight(), player.getZ() - radius,
                player.getX() + radius, level.getMaxBuildHeight(), player.getZ() + radius);
        for (Entity entity : level.getEntities((Entity) null, box, entity -> entity != player)) {
            forceTrack(tracked, entity.getId(), player); // back in range of the body → re-shown
        }
    }

    private static ServerSubLevel findSubLevel(ServerLevel level, BlockPos seatPos) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !container.inBounds(seatPos)) {
            return null;
        }
        LevelPlot plot = container.getPlot(new ChunkPos(seatPos));
        return plot != null && plot.getSubLevel() instanceof ServerSubLevel subLevel ? subLevel : null;
    }
}
