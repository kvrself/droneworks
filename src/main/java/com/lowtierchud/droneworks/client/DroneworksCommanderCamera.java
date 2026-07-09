package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.Droneworks;
import com.lowtierchud.droneworks.content.CommanderSeatBlock;
import com.lowtierchud.droneworks.content.DroneCoreBlock;
import com.lowtierchud.droneworks.content.DroneCoreBlockEntity;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinhelpers.camera.new_camera_types.SableCameraTypes;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/**
 * Commander Seat camera. While seated we select Sable's {@link SableCameraTypes#SUB_LEVEL_VIEW_UNLOCKED} type (plain
 * world-space third-person that sticks to the moving contraption; vanilla/Sable keep owning the camera POSITION so
 * scroll-to-zoom still works) and steer the view to follow the craft's heading. Holding the free-look key releases it.
 *
 * <p>FOLLOW MODEL (rate-limited, not a hard lock): we track a continuous TARGET heading (the craft's yaw) and move the
 * actual CAMERA heading toward it by at most {@link #MAX_CATCHUP_DEG_PER_SEC} per second. When the per-frame target
 * change is small (normal flight) the cap never binds, so the camera tracks the heading EXACTLY with no lag. When the
 * target jumps a lot (after a flip/aggressive maneuver, or when the heading resumes after a near-inversion hold) the
 * camera EASES to it smoothly instead of snapping/teleporting — i.e. it "unlocks" during the maneuver and slides back
 * to the heading afterwards. This also makes the old spike guard unnecessary (a glitch frame is just eased away).
 *
 * <p>TARGET HEADING ({@link #computeRawHeading}): the craft's rotation about world-up, extracted as the swing-twist of
 * the render-pose orientation about Y and applied to the Drone Core's facing. Stable through steep pitch/roll (unlike
 * projecting the tilted nose onto horizontal, which collapses near 90° pitch). It's accumulated CONTINUOUSLY so it never
 * wraps at ±180 (north). Near FULL inversion the swing-twist is ill-conditioned, so the target is HELD there
 * ({@link #INVERSION_HOLD_SQR}); the camera, already at the held value, simply waits and eases out when it resumes.
 */
@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneworksCommanderCamera {
    // How fast the camera heading eases to the craft heading after a big change. Above the max yaw rate (~114°/s) so
    // steady flight tracks exactly (cap doesn't bind); low enough that a big jump slides over a fraction of a second.
    private static final double MAX_CATCHUP_DEG_PER_SEC = 180.0d;
    // Hold the heading when the swing-twist about world-up is ill-conditioned, i.e. the craft is near FULL inversion.
    // twistLengthSqr (q.y²+q.w²) is 1 upright / for any pure yaw, ~0.5 at 90° pitch (tracks), → 0 at 180°.
    private static final double INVERSION_HOLD_SQR = 0.03d;

    private static CameraType previousCameraType;
    private static boolean active;
    private static float targetHeading = Float.NaN; // continuous craft heading (swing-twist); holds near inversion
    private static float cameraHeading = Float.NaN;  // continuous; eased toward targetHeading (the actual camera yaw)

    private DroneworksCommanderCamera() {
    }

    /** True while the local player is seated in a Commander Seat (camera engaged). Used to gate the flight HUD. */
    public static boolean isActive() {
        return active;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        Options options = minecraft.options;
        if (player == null || options == null) {
            return;
        }

        // SEATED-ONLY: the remote view has its own fully self-contained camera (CameraMixin + DroneworksRemoteView)
        // and must not touch Sable's camera types — Sable validates them against its own vehicle-on-sub-level
        // tracking and force-resets them for anyone not genuinely riding, which broke every shared-type attempt.
        if (isInCommanderSeat(player)) {
            if (!active) {
                previousCameraType = options.getCameraType();
                targetHeading = Float.NaN;
                cameraHeading = Float.NaN;
                active = true;
            }
            if (options.getCameraType() != SableCameraTypes.SUB_LEVEL_VIEW_UNLOCKED) {
                options.setCameraType(SableCameraTypes.SUB_LEVEL_VIEW_UNLOCKED);
            }
        } else if (active) {
            options.setCameraType(previousCameraType != null ? previousCameraType : CameraType.FIRST_PERSON);
            active = false;
            targetHeading = Float.NaN;
            cameraHeading = Float.NaN;
        }
    }

    // Advances the target + eased camera heading and pins the player yaw before camera setup (this positions the
    // third-person camera behind the craft).
    @SubscribeEvent
    public static void onRenderFramePre(RenderFrameEvent.Pre event) {
        if (!active) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);

        // SEATED-ONLY yaw pinning; the remote view computes its own heading in DroneworksRemoteView.
        if (!isInCommanderSeat(player)) {
            return;
        }
        Entity vehicle = player.getVehicle();
        if (vehicle == null) {
            return;
        }
        Entity pinTarget = player;
        float raw = computeRawHeading(player, vehicle, partialTick);

        if (DroneworksKeyMappings.COMMANDER_FREELOOK.isDown()) {
            return;
        }

        // Continuous target: accumulate the wrap-safe delta so it never wraps at ±180; hold through the inversion NaN.
        if (!Float.isNaN(raw)) {
            targetHeading = Float.isNaN(targetHeading)
                    ? raw
                    : targetHeading + Mth.degreesDifference(targetHeading, raw);
        }
        if (Float.isNaN(targetHeading)) {
            return; // engaged while inverted; no heading yet
        }

        // Ease the camera toward the target, rate-limited. Small per-frame change (normal flight) -> cap doesn't bind ->
        // camera == target exactly (no lag). Big change (maneuver/inversion resume) -> slides over a fraction of a sec.
        if (Float.isNaN(cameraHeading)) {
            cameraHeading = targetHeading;
        } else {
            float maxStep = (float) (MAX_CATCHUP_DEG_PER_SEC * 0.05d * event.getPartialTick().getRealtimeDeltaTicks());
            // Shortest angular path: wrap the difference to (-180, 180] so the camera never chases accumulated full
            // turns. A 360° spin reads as ~0° of correction (already there), not an extra circle, and it can't overshoot
            // the correct heading and come around again.
            cameraHeading += Mth.clamp(Mth.degreesDifference(cameraHeading, targetHeading), -maxStep, maxStep);
        }

        pinYaw(pinTarget, cameraHeading);
    }

    // Pins every yaw field vanilla might interpolate from, so the third-person camera sits exactly behind the target.
    private static void pinYaw(Entity target, float yaw) {
        target.setYRot(yaw);
        target.yRotO = yaw;
        if (target instanceof net.minecraft.world.entity.LivingEntity living) {
            living.setYBodyRot(yaw);
            living.yBodyRotO = yaw;
            living.setYHeadRot(yaw);
            living.yHeadRotO = yaw;
        }
    }

    // Sets the camera's look yaw (the eased heading) and forces roll level, during camera setup.
    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!active || DroneworksKeyMappings.COMMANDER_FREELOOK.isDown() || Float.isNaN(cameraHeading)) {
            return;
        }
        event.setYaw(cameraHeading);
        event.setRoll(0.0f);
    }

    // Raw craft heading (degrees, in (-180, 180]) at the given partial-tick, or NaN if the sub-level / a meaningful
    // heading isn't available. We extract the craft's rotation ABOUT WORLD-UP (swing-twist of the render-pose
    // orientation about Y) and apply it to the core's facing — stable through steep pitch/roll, undefined only near a
    // full inversion (where twistLengthSqr -> 0 and we return NaN so the caller holds).
    private static float computeRawHeading(LocalPlayer player, Entity vehicle, float partialTick) {
        SubLevel subLevel = Sable.HELPER.getContaining(player.level(), vehicle.position());
        if (!(subLevel instanceof ClientSubLevel clientSubLevel)) {
            return Float.NaN;
        }
        return computeCraftHeading(clientSubLevel, partialTick);
    }

    /**
     * The craft's heading in degrees, or NaN near full inversion (heading ill-conditioned; callers hold). Shared by
     * the commander (seated) camera and the remote-view camera.
     */
    public static float computeCraftHeading(ClientSubLevel clientSubLevel, float partialTick) {
        Direction coreFacing = findCoreFacing(clientSubLevel);
        Vector3d localForward = coreFacing != null
                ? new Vector3d(coreFacing.getStepX(), 0.0d, coreFacing.getStepZ())
                : new Vector3d(0.0d, 0.0d, 1.0d);

        Quaterniondc orientation = clientSubLevel.renderPose(partialTick).orientation();
        double qy = orientation.y();
        double qw = orientation.w();
        double twistLengthSqr = qy * qy + qw * qw;
        if (twistLengthSqr < INVERSION_HOLD_SQR) {
            return Float.NaN; // craft near full inversion: heading about world-up is ill-conditioned → hold
        }
        double inv = 1.0d / Math.sqrt(twistLengthSqr);
        // Pure rotation about world-up (Y); localForward is horizontal so the result stays horizontal.
        Vector3d forward = new Quaterniond(0.0d, qy * inv, 0.0d, qw * inv).transform(localForward);
        return (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));
    }

    // Facing of the OWNER Drone Core on this contraption (same lowest-position rule as the server-side mixer), in the
    // sub-level's local frame, or null if none.
    private static Direction findCoreFacing(ClientSubLevel subLevel) {
        DroneCoreBlockEntity core = DroneworksClientCores.findOwnerCore(subLevel);
        return core != null ? core.getBlockState().getValue(DroneCoreBlock.FACING) : null;
    }

    private static boolean isInCommanderSeat(LocalPlayer player) {
        Entity vehicle = player.getVehicle();
        if (!(vehicle instanceof SeatEntity)) {
            return false;
        }
        BlockPos seatPos = vehicle.blockPosition();
        return player.level().getBlockState(seatPos).getBlock() instanceof CommanderSeatBlock
                || player.level().getBlockState(seatPos.below()).getBlock() instanceof CommanderSeatBlock;
    }
}
