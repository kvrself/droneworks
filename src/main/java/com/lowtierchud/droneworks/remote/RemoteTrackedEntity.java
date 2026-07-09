package com.lowtierchud.droneworks.remote;

import net.minecraft.server.level.ServerPlayer;

/**
 * Duck interface mixed onto {@code ChunkMap$TrackedEntity} so we can re-run vanilla's per-player visibility check on
 * demand. Vanilla only re-evaluates an entity for a player when the PLAYER moves; a remote operator's body is
 * stationary, so we force the evaluation each tick for entities near the drone (see {@code DroneRemoteSessions}).
 */
public interface RemoteTrackedEntity {
    void droneworks$forceUpdatePlayer(ServerPlayer player);
}
