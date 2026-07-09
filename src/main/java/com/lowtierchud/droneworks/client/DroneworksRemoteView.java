package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.Droneworks;
import com.lowtierchud.droneworks.content.DroneCameraBlock;
import com.lowtierchud.droneworks.remote.RemoteViewStatusPayload;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Drone Remote Control view — OUR OWN copy of Sable's sub-level camera mechanism (per user direction, after the
 * camera-type / fake-rider routes proved unreachable: Sable validates its camera types against its own
 * vehicle-on-sub-level tracking, which nothing client-side can fake). What Sable's seated camera actually does
 * (read from bytecode): put the camera at the craft's {@code renderPose().position()} and back it off by a
 * SCROLL-ADJUSTED zoom. We reproduce exactly that in a {@code Camera.setup} TAIL mixin, with our own scroll handler
 * (mouse wheel = camera distance, hotbar stays on the number keys — the same UX as sitting in the seat) and the
 * first-person hand hidden. No camera entity swap, no camera types: the player stays completely normal to the
 * server and other players; only this client's rendered viewpoint changes.
 */
@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneworksRemoteView {
    private static final double MAX_CATCHUP_DEG_PER_SEC = 180.0d;
    private static final double ZOOM_DEFAULT = 8.0d;
    private static final double ZOOM_MIN = 2.0d;
    private static final double ZOOM_MAX = 48.0d;
    private static final double ZOOM_STEP = 2.0d;
    /** FPV analog-interference tuning: baseline grain, peak grain, and where (fraction of range) the ramp begins. */
    private static final float BASE_GRAIN = 0.18f;
    private static final float MAX_GRAIN = 0.90f;
    private static final float RAMP_START = 0.5f;
    /** Post-process shader that pixelates the world into a poorer-resolution analog feed while remote. */
    private static final ResourceLocation FPV_SHADER =
            ResourceLocation.fromNamespaceAndPath(Droneworks.MOD_ID, "shaders/post/fpv.json");

    private static boolean active;
    private static BlockPos seatPos;
    private static final Vector3d craftCenter = new Vector3d();
    private static float targetHeading = Float.NaN;
    private static float cameraHeading = Float.NaN;
    private static long lastFrameNanos;
    private static double zoomDistance = ZOOM_DEFAULT;
    private static double range;
    private static float signalProximity;
    /** True when linked to a Drone Camera (fixed first-person) rather than a Commander Seat (3rd-person follow). */
    private static boolean firstPerson;

    private DroneworksRemoteView() {
    }

    /** Camera placement for one frame; null when the remote view is not active. Roll is 0 for the 3rd-person view. */
    public record CameraPose(double x, double y, double z, float yaw, float pitch, float roll) {
    }

    public static void handleStatus(RemoteViewStatusPayload payload) {
        boolean wasActive = active;
        active = payload.active();
        seatPos = payload.seatPos();
        craftCenter.set(payload.x(), payload.y(), payload.z());
        range = payload.range();
        firstPerson = payload.firstPerson();
        if (!active) {
            targetHeading = Float.NaN;
            cameraHeading = Float.NaN;
            lastFrameNanos = 0L;
            signalProximity = 0.0f;
        }
        if (active != wasActive) {
            applyFpvShader(active);
        }
    }

    /** Load (or drop) the poorer-resolution post-process feed when the remote view turns on/off. */
    private static void applyFpvShader(boolean on) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (on) {
                // loadEffect self-catches load/parse/compile errors (logs a warning, no crash). Under an active Iris
                // shaderpack the vanilla post pipeline is bypassed, so this simply has no effect there.
                minecraft.gameRenderer.loadEffect(FPV_SHADER);
            } else {
                minecraft.gameRenderer.shutdownEffect();
            }
        });
    }

    public static boolean isActive() {
        Minecraft minecraft = Minecraft.getInstance();
        return active && seatPos != null && minecraft.level != null && minecraft.player != null;
    }

    /** The observed craft's sub-level, resolved deterministically from the linked seat's plot. */
    public static ClientSubLevel getObservedSubLevel() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!isActive()) {
            return null;
        }
        SubLevelContainer container = SubLevelContainer.getContainer(minecraft.level);
        if (container == null || !container.inBounds(seatPos)) {
            return null;
        }
        LevelPlot plot = container.getPlot(new ChunkPos(seatPos));
        return plot != null && plot.getSubLevel() instanceof ClientSubLevel clientSubLevel ? clientSubLevel : null;
    }

    /** Mouse wheel = camera distance while the remote view is on (hotbar keeps the number keys), like the seat. */
    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!isActive() || firstPerson || Minecraft.getInstance().player.getVehicle() != null) {
            return; // the camera (first-person) feed is fixed — no zoom, scroll passes through to the hotbar
        }
        zoomDistance = Mth.clamp(zoomDistance - event.getScrollDeltaY() * ZOOM_STEP, ZOOM_MIN, ZOOM_MAX);
        event.setCanceled(true);
    }

    /** The remote feed is a third-person view: never draw the operator's first-person hand over it. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (isActive() && Minecraft.getInstance().player.getVehicle() == null) {
            event.setCanceled(true);
        }
    }

    /** Called from the Camera mixin each frame while a session is active. */
    public static CameraPose computeCameraPose(float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!isActive()) {
            lastFrameNanos = 0L;
            return null;
        }
        if (minecraft.player.getVehicle() != null) {
            return null; // physically riding something (e.g. actually seated) — the real view wins
        }

        // Base point = the craft's render-pose position, the SAME base Sable's seated camera uses.
        ClientSubLevel subLevel = getObservedSubLevel();
        Vec3 base;
        float raw = Float.NaN;
        if (subLevel != null) {
            Vector3dc posePosition = subLevel.renderPose(partialTick).position();
            base = new Vec3(posePosition.x(), posePosition.y(), posePosition.z());
            raw = DroneworksCommanderCamera.computeCraftHeading(subLevel, partialTick);
        } else {
            base = new Vec3(craftCenter.x, craftCenter.y, craftCenter.z);
        }

        // Analog signal strength: how close the drone is to the remote range limit (0 = plenty, 1 = at the edge).
        double distance = base.distanceTo(minecraft.player.position());
        float targetProximity = range > 0.0d ? (float) Mth.clamp(distance / range, 0.0d, 1.0d) : 0.0f;
        signalProximity += (targetProximity - signalProximity) * 0.08f;

        if (firstPerson) {
            return firstPersonPose(minecraft, subLevel, partialTick);
        }

        // Continuous + rate-limited heading ease, identical to the commander camera.
        if (!Float.isNaN(raw)) {
            targetHeading = Float.isNaN(targetHeading)
                    ? raw
                    : targetHeading + Mth.degreesDifference(targetHeading, raw);
        }
        if (Float.isNaN(targetHeading)) {
            targetHeading = 0.0f;
        }
        long now = System.nanoTime();
        double deltaSeconds = lastFrameNanos == 0L ? 0.05d : Math.min((now - lastFrameNanos) / 1.0e9d, 0.25d);
        lastFrameNanos = now;
        if (Float.isNaN(cameraHeading)) {
            cameraHeading = targetHeading;
        } else {
            float maxStep = (float) (MAX_CATCHUP_DEG_PER_SEC * deltaSeconds);
            cameraHeading += Mth.clamp(Mth.degreesDifference(cameraHeading, targetHeading), -maxStep, maxStep);
        }

        // Back off from the base along the view direction: yaw locked to the craft, pitch on the operator's mouse.
        float pitch = Mth.clamp(minecraft.player.getViewXRot(partialTick), -80.0f, 80.0f);
        Vec3 look = Vec3.directionFromRotation(pitch, cameraHeading);
        Vec3 camPos = base.subtract(look.scale(zoomDistance));
        return new CameraPose(camPos.x, camPos.y, camPos.z, cameraHeading, pitch, 0.0f);
    }

    /**
     * Fixed FIRST-PERSON pose from a Drone Camera block: positioned at the camera's world spot and RIGIDLY oriented
     * with the craft — yaw, pitch AND roll all come from the sub-level pose applied to the camera's mounting facing,
     * so the view banks and tumbles exactly like an onboard FPV camera. No zoom, no operator mouse input.
     */
    private static CameraPose firstPersonPose(Minecraft minecraft, ClientSubLevel subLevel, float partialTick) {
        if (subLevel == null) {
            return null; // craft not loaded on the client — nothing to orient to this frame
        }
        Pose3dc pose = subLevel.renderPose(partialTick);
        Direction facing = cameraFacing(minecraft);
        Vec3 forward = pose.transformNormal(
                new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ())).normalize();
        Vec3 up = pose.transformNormal(new Vec3(0.0d, 1.0d, 0.0d)).normalize();

        // Camera position = the block's local centre mapped to world, nudged forward so we render just outside the lens.
        Vec3 worldPos = pose.transformPosition(
                new Vec3(seatPos.getX() + 0.5d, seatPos.getY() + 0.5d, seatPos.getZ() + 0.5d));
        Vec3 eye = worldPos.add(forward.scale(0.32d));

        float yaw = (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));
        float pitch = (float) Math.toDegrees(-Math.asin(Mth.clamp(forward.y, -1.0d, 1.0d)));
        float roll = computeRoll(forward, up);
        return new CameraPose(eye.x, eye.y, eye.z, yaw, pitch, roll);
    }

    /** The mounting facing of the linked Drone Camera, read from the client-side block state (default NORTH). */
    private static Direction cameraFacing(Minecraft minecraft) {
        BlockState state = minecraft.level.getBlockState(seatPos);
        return state.getBlock() instanceof DroneCameraBlock ? state.getValue(DroneCameraBlock.FACING) : Direction.NORTH;
    }

    /** Signed roll (degrees) of the craft's up vector about the view forward axis. Flip the result if it banks wrong. */
    private static float computeRoll(Vec3 forward, Vec3 up) {
        Vec3 right = forward.cross(new Vec3(0.0d, 1.0d, 0.0d));
        if (right.lengthSqr() < 1.0e-6d) {
            return 0.0f; // looking straight up/down — roll is undefined, keep level
        }
        right = right.normalize();
        Vec3 levelUp = right.cross(forward).normalize();
        return (float) Math.toDegrees(Math.atan2(up.dot(right), up.dot(levelUp)));
    }

    /** Whether the FPV analog overlay should be drawn (remote view active). */
    public static boolean fpvActive() {
        return isActive();
    }

    /** Overall analog interference 0..1: baseline grain that ramps toward {@code MAX_GRAIN} as the drone nears the limit. */
    public static float signalInterference() {
        float ramp = smoothstep(RAMP_START, 1.0f, signalProximity);
        return BASE_GRAIN + (MAX_GRAIN - BASE_GRAIN) * ramp;
    }

    /** 0..1 fraction of the remote range currently used — drives the rolling-bar frequency near the limit. */
    public static float signalProximity() {
        return signalProximity;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }
}
