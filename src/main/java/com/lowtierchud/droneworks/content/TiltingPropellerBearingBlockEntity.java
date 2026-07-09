package com.lowtierchud.droneworks.content;

import com.lowtierchud.droneworks.registry.DroneworksBlockEntities;
import dev.eriksonn.aeronautics.content.blocks.propeller.bearing.propeller_bearing.PropellerBearingBlockEntity;
import dev.ryanhcode.sable.api.block.propeller.BlockEntitySubLevelPropellerActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * A propeller bearing whose THRUST can be steered with analog redstone, like an unlinked Drone Propeller: each side's
 * signal pulls the thrust vector toward that side (up to {@link #MAX_TILT_DEGREES}), so a bearing-driven craft can
 * vector its thrust without tilting the whole hull. The spinning rotor also applies REACTION TORQUE to the craft
 * (momentum, like the drone propellers) — an uncountered bearing slowly rotates the hull against its rotor.
 *
 * <p>Only the thrust vector tilts; the assembled rotor contraption keeps spinning visually level (tilting a live
 * contraption's render pose is out of scope).
 */
public class TiltingPropellerBearingBlockEntity extends PropellerBearingBlockEntity implements BlockEntitySubLevelPropellerActor {
    private static final int SIGNAL_RANGE = 15;
    private static final double MAX_TILT_DEGREES = 60.0d;
    private static final double SYNC_EPSILON = 0.05d;
    // Signal-loss failsafe while linked to a Drone Core: no command for this long -> thrust is cut (throttle 0) until
    // the core speaks again. Mirrors the drone propeller failsafe.
    private static final long COMMAND_FAILSAFE_TICKS = 10L;
    // Reaction torque, applied as an angular-velocity delta about the bearing axis (Rapier torque impulses are inert
    // against craft inertia — same finding as the drone propeller). Scales with the SAME quantity as the bearing's
    // thrust: sailPower^1.5 x rotor speed (more sails = more drag torque on the rotor = more counter-torque on the
    // craft) — a bare bearing barely reacts, a big sail rotor visibly twists the hull. Flip the sign if the craft
    // rotates WITH the rotor instead of against it; raise/lower the factor to tune how violent the momentum feels.
    private static final double REACTION_RATE_PER_SAIL_RPM = 5.0e-4d;

    private double tiltAxisX;
    private double tiltAxisY = 1.0d;
    private double tiltAxisZ;
    private double tiltAngle;
    private boolean stockAngleForLogic; // guards getInterpolatedAngle's visual flip away from slowdown-logic callers
    private AutoConnectScrollOptionBehaviour autoConnectOption;
    // Our replacement for the inherited spin-direction option (same behaviour type + NBT key, so old values load) —
    // the parent's instance has an unmovable centre slot that clipped into the auto-connect box.
    private com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour<DroneworksAndesitePropellerBlockEntity.PropellerMode> spinDirectionOption;
    // Drone Core link: the core's throttle acts as a COLLECTIVE multiplier on the rotor's mechanical thrust (like
    // helicopter collective pitch) — throttle 0 = no lift even at full shaft speed. Redstone tilt keeps working.
    private BlockPos linkedCore;
    private double coreThrottle = 1.0d;
    // Pitch/roll control demand from the core (-1..1), distributed by moment arm like the drone propellers: it raises
    // or lowers this bearing's collective so a spread of bearings produces a pitch/roll couple (thrust differential).
    private double coreControlSignal;
    private static final double CONTROL_AUTHORITY = 0.6d; // how far the control demand pushes collective around throttle
    // Commanded yaw from the core (-1..1): bearings have no native yaw mechanism, so a bearing-lift craft could not
    // turn. Applied as a velocity delta about the craft's UP axis, scaled by rotor speed x sail power (like reaction).
    private double coreYawEffort;
    // Yaw authority relative to the passive-reaction scale. Lowered 4.0 -> 1.0 (2026-07-04): a velocity-delta yaw is
    // far snappier than the torque-based pitch/roll differential, so it needs a much smaller gain to feel comparable.
    private static final double BEARING_YAW_GAIN = 1.0d;
    private long lastCoreCommandTick; // 0, not Long.MIN_VALUE (gameTime - MIN_VALUE overflows; see the prop failsafe)

    public TiltingPropellerBearingBlockEntity(BlockPos pos, BlockState state) {
        super(DroneworksBlockEntities.TILTING_PROPELLER_BEARING.get(), pos, state);
    }

    @Override
    public void addBehaviours(java.util.List<com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour> behaviours) {
        super.addBehaviours(behaviours);
        // Two menus SIDE BY SIDE on the horizontal faces. The parent's spin-direction option sits immovably at the
        // face centre (its slot transform is fixed at construction), which clipped into a second box — so replace it
        // with our own instance on the LEFT (same behaviour type + "ScrollValue" NBT key: saved values carry over;
        // the parent's field keeps pointing at the orphaned instance, but its only runtime reader is
        // getDirectionIndependentSpeed, which we override).
        behaviours.remove(getThrustDirectionOption());
        spinDirectionOption = new com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour<>(
                DroneworksAndesitePropellerBlockEntity.PropellerMode.class,
                net.minecraft.network.chat.Component.translatable("droneworks.propeller.mode"), this,
                new com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform(
                        (state, direction) -> direction.getAxis().isHorizontal()) {
                    @Override
                    protected net.minecraft.world.phys.Vec3 getSouthLocation() {
                        return new net.minecraft.world.phys.Vec3(5.0d / 16.0d, 8.0d / 16.0d, 15.5d / 16.0d);
                    }
                });
        behaviours.add(spinDirectionOption);
        // RIGHT: auto-connect to the Drone Core network (default YES; own behaviour TYPE so both coexist in the map).
        autoConnectOption = new AutoConnectScrollOptionBehaviour(this,
                new com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform(
                        (state, direction) -> direction.getAxis().isHorizontal()) {
                    @Override
                    protected net.minecraft.world.phys.Vec3 getSouthLocation() {
                        return new net.minecraft.world.phys.Vec3(11.0d / 16.0d, 8.0d / 16.0d, 15.5d / 16.0d);
                    }
                });
        behaviours.add(autoConnectOption);
    }

    /** Whether the Drone Core on this sub-level may link this bearing (scroll option; default = yes). */
    public boolean isAutoConnectEnabled() {
        return autoConnectOption == null || autoConnectOption.getValue() != AutoConnectMode.IGNORE.ordinal();
    }

    /**
     * Called every tick by the owning Drone Core: {@code throttle} is the collective multiplier and {@code
     * controlSignal} is this bearing's share of the pitch/roll effort (moment-arm distributed by the core, like a drone
     * propeller). Both together set the effective collective, so a spread of bearings makes a pitch/roll couple.
     */
    public void setCoreControl(BlockPos corePos, double controlSignal, double yawEffort, double throttle) {
        linkedCore = corePos;
        coreControlSignal = net.minecraft.util.Mth.clamp(controlSignal, -1.0d, 1.0d);
        coreYawEffort = net.minecraft.util.Mth.clamp(yawEffort, -1.0d, 1.0d);
        coreThrottle = net.minecraft.util.Mth.clamp(throttle, 0.0d, 1.0d);
        lastCoreCommandTick = level != null ? level.getGameTime() : lastCoreCommandTick;
    }

    /** Effective collective while linked: throttle raised/lowered by the pitch/roll control demand (0 for standalone). */
    private double effectiveCollective() {
        if (linkedCore == null) {
            return 1.0d;
        }
        return net.minecraft.util.Mth.clamp(coreThrottle + coreControlSignal * CONTROL_AUTHORITY, 0.0d, 1.5d);
    }

    /** Core throttle + pitch/roll demand scale the rotor's mechanical thrust while linked; standalone is unaffected. */
    @Override
    public double getScaledThrust() {
        // Sable's default formula, inlined (Java forbids Interface.super here because the parent class already
        // implements BlockEntityPropeller; formula verified from the Sable bytecode).
        double scaled = -getThrust() * getAirflowScaling() * getCurrentAirPressure();
        return scaled * effectiveCollective();
    }

    @Override
    public void tick() {
        super.tick();
        if (level != null && !level.isClientSide()) {
            refreshRedstoneTilt();
            if (linkedCore != null
                    && (!(level.getBlockEntity(linkedCore) instanceof DroneCoreBlockEntity) || !isAutoConnectEnabled())) {
                // Core gone, or the pilot flipped this bearing to IGNORE: back to standalone (full mechanical thrust).
                linkedCore = null;
                coreThrottle = 1.0d;
                coreControlSignal = 0.0d;
                coreYawEffort = 0.0d;
            } else if (linkedCore != null && level.getGameTime() - lastCoreCommandTick > COMMAND_FAILSAFE_TICKS) {
                // Signal-loss failsafe: the core exists but stopped commanding — cut lift rather than fly away.
                coreThrottle = 0.0d;
                coreControlSignal = 0.0d;
                coreYawEffort = 0.0d;
            }
        }
        pushTiltToContraption();
    }

    /**
     * Drives the contraption entity's own PUBLIC tilt quaternion (both sides; tilt fields are client-synced). This
     * is how the rotor visually leans AND how the contraption's actor/collision transforms follow the tilt —
     * {@code applyRotation}/{@code reverseRotation} include this quat, and {@code applyLocalTransforms} renders it,
     * so no render mixin is needed for the tilt itself. previousTiltQuat/tiltQuat give the renderer a smooth slerp.
     */
    private void pushTiltToContraption() {
        var contraption = getMovedContraption();
        if (contraption == null) {
            return;
        }
        contraption.previousTiltQuat.set(contraption.tiltQuat);
        if (tiltAngle > 1.0e-4d) {
            contraption.tiltQuat.rotationAxis(
                    (float) Math.toRadians(tiltAngle), (float) tiltAxisX, (float) tiltAxisY, (float) tiltAxisZ);
        } else {
            contraption.tiltQuat.identity();
        }
    }

    /** Same steering scheme as the unlinked Drone Propeller: each side's analog signal pulls the thrust toward it. */
    private void refreshRedstoneTilt() {
        Direction facing = getBlockDirection();
        Vector3d facingVector = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        Vector3d tilt = new Vector3d();
        for (Direction side : Direction.values()) {
            int signal = readSignal(side);
            tilt.add(side.getStepX() * signal, side.getStepY() * signal, side.getStepZ() * signal);
        }
        // Only the component perpendicular to the bearing axis steers; signal along the axis is meaningless here.
        tilt.sub(new Vector3d(facingVector).mul(tilt.dot(facingVector)));

        double tiltLength = tilt.length();
        double newAngle = Math.min(tiltLength / SIGNAL_RANGE, 1.0d) * MAX_TILT_DEGREES;
        double newAxisX = 0.0d;
        double newAxisY = 1.0d;
        double newAxisZ = 0.0d;
        if (tiltLength > 1.0e-5d && newAngle > 1.0e-5d) {
            tilt.div(tiltLength);
            Vector3d axis = facingVector.cross(tilt, new Vector3d());
            if (axis.lengthSquared() > 1.0e-10d) {
                axis.normalize();
                newAxisX = axis.x;
                newAxisY = axis.y;
                newAxisZ = axis.z;
            }
        }

        if (Math.abs(newAngle - tiltAngle) > SYNC_EPSILON
                || Math.abs(newAxisX - tiltAxisX) > SYNC_EPSILON
                || Math.abs(newAxisY - tiltAxisY) > SYNC_EPSILON
                || Math.abs(newAxisZ - tiltAxisZ) > SYNC_EPSILON) {
            tiltAxisX = newAxisX;
            tiltAxisY = newAxisY;
            tiltAxisZ = newAxisZ;
            tiltAngle = newAngle;
            applyTiltToThrustVector();
            setChanged();
            sendData();
        }
    }

    private int readSignal(Direction side) {
        // Dual-convention read, mirrored from the Drone Core/prop (the old single-convention query missed
        // directly-adjacent directional sources like repeaters and dust — see the prop's readSignal).
        BlockPos sourcePos = worldPosition.relative(side);
        int towardBearing = Math.max(
                level.getSignal(sourcePos, side.getOpposite()),
                level.getDirectSignal(sourcePos, side.getOpposite()));
        int fromBearingSide = Math.max(
                level.getSignal(sourcePos, side),
                level.getDirectSignal(sourcePos, side));
        int neighborSignal = level.getBestNeighborSignal(sourcePos); // breadth: powered blocks near the side
        return Mth.clamp(Math.max(Math.max(towardBearing, fromBearingSide), neighborSignal), 0, SIGNAL_RANGE);
    }

    /**
     * The inherited scroll option gets DRONE-PROPELLER semantics here: it is the rotor's SPIN DIRECTION (blade
     * handedness), flipping the visual rotation (render-only, via the contraption mixin) and the reaction torque —
     * NEVER the lift. (The base bearing instead used it to flip the sign of {@code getDirectionIndependentSpeed()},
     * i.e. reverse the thrust. Do NOT flip {@code getAngularSpeed()} for the visual: the server's authoritative angle
     * and the slowdown controller keep the stock direction, and the periodic sync snapped the rotor back every
     * second — the "struggling/stuttering" bug.)
     */
    public int getSpinSign() {
        // Same enum as the Drone Propeller (SPIN_LEFT=0 -> +1, SPIN_RIGHT=1 -> -1): the menu now shows left/right.
        return spinDirectionOption != null && spinDirectionOption.getValue() == 1 ? -1 : 1;
    }

    /**
     * The block's own rotating HEAD (renderer + Flywheel visual read this) follows the spin-direction option, so the
     * head and the (mixin-reversed) contraption always spin the SAME way. Pure sign flip on read — the underlying
     * angle field still advances stock, so nothing fights the sync (unlike the getAngularSpeed attempt).
     */
    @Override
    public float getInterpolatedAngle(float partialTicks) {
        float angle = super.getInterpolatedAngle(partialTicks);
        return stockAngleForLogic ? angle : angle * getSpinSign();
    }

    /** The disassembly slowdown controller seeds itself from getInterpolatedAngle — feed it the STOCK angle. */
    @Override
    public void startDisassemblySlowdown() {
        stockAngleForLogic = true;
        try {
            super.startDisassemblySlowdown();
        } finally {
            stockAngleForLogic = false;
        }
    }

    /** Lift is NOT affected by the spin-direction option: parent formula minus the option's sign flip. */
    @Override
    public float getDirectionIndependentSpeed() {
        return getBlockState().getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)
                .getAxisDirection().getStep() * getClampedRotationRate() * 3.3333333f;
    }

    /** Current tilt in degrees (0-60), synced to the client; used by the contraption-tilt render mixin. */
    public double getTiltAngleDegrees() {
        return tiltAngle;
    }

    public double getTiltAxisX() {
        return tiltAxisX;
    }

    public double getTiltAxisY() {
        return tiltAxisY;
    }

    public double getTiltAxisZ() {
        return tiltAxisZ;
    }

    private Vector3d getTiltedThrustDirection() {
        Direction facing = getBlockDirection();
        Vector3d direction = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        if (tiltAngle <= 1.0e-5d) {
            return direction;
        }
        return new Quaterniond()
                .rotationAxis(Math.toRadians(tiltAngle), tiltAxisX, tiltAxisY, tiltAxisZ)
                .transform(direction)
                .normalize();
    }

    // The base bearing shares ONE mutable vector between the BE (`thrustDirection` field) and the particle behaviour
    // (which stores a live REFERENCE to it, set once in the constructor), and the particle position sampler reads the
    // field directly. So the tilt must MUTATE that shared vector in place — replacing the behaviour's reference (the
    // first attempt) left the field untouched and the particles/lift visuals never tilted.
    private void applyTiltToThrustVector() {
        thrustDirection.set(getTiltedThrustDirection());
    }

    // Assembly resets the shared thrust vector to the raw facing; re-apply the steering on top.
    @Override
    public void contraptionInitialize() {
        super.contraptionInitialize();
        applyTiltToThrustVector();
    }

    @Override
    public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        if (timeStep <= 0.0d) {
            return;
        }
        // Reaction torque (momentum): the craft is torqued opposite the rotor's spin, like the drone propellers.
        // Magnitude follows the thrust formula (sailPower^1.5 x speed), so it grows with the number of sails. The
        // axis is the TILTED rotor axis, not the raw facing — the rendered rotor disc leans with the redstone
        // steering (tiltrotor-style), so its spin axis and therefore its reaction torque lean with it; steering the
        // thrust also steers where the counter-torque points. Axis must be WORLD-frame (see Sable frame notes).
        // Effective blade spin = mechanical rotor speed x the spin-direction option (matches the flipped visual).
        float rotorSpeed = getRotationSpeed() * getSpinSign();
        if (Math.abs(rotorSpeed) > 1.0e-5f && totalSailPower > 0.0f && !isOverStressed()) {
            double sailScale = Math.pow(totalSailPower, 1.5d);
            // Passive reaction torque about the tilted rotor axis (momentum).
            Vector3d worldAxis = subLevel.logicalPose().transformNormal(getTiltedThrustDirection(), new Vector3d());
            Vector3d angularDelta = worldAxis.mul(-rotorSpeed * sailScale * REACTION_RATE_PER_SAIL_RPM * timeStep);
            // Commanded yaw from the core, about the craft's UP axis (WORLD frame — an untransformed axis would flip
            // sign when the craft inverts and become positive feedback). Sign is unverified: flip BEARING_YAW_GAIN if
            // the craft yaws the wrong way or spins out.
            if (linkedCore != null && Math.abs(coreYawEffort) > 1.0e-6d) {
                Vector3d craftUp = subLevel.logicalPose().transformNormal(new Vector3d(0.0d, 1.0d, 0.0d), new Vector3d());
                if (craftUp.lengthSquared() > 1.0e-9d) {
                    double yawMag = coreYawEffort * Math.abs(rotorSpeed) * sailScale
                            * REACTION_RATE_PER_SAIL_RPM * BEARING_YAW_GAIN * timeStep;
                    angularDelta.add(craftUp.normalize().mul(yawMag));
                }
            }
            handle.addLinearAndAngularVelocity(new Vector3d(), angularDelta);
        }

        // Thrust along the redstone-steered vector instead of the raw facing (this replaces the interface default,
        // which calls applyForces with the block direction).
        if (getPropeller().isActive()) {
            Vector3d direction = getTiltedThrustDirection();
            applyForces(subLevel, new Vec3(direction.x, direction.y, direction.z), timeStep);
        }
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putDouble("TiltAxisX", tiltAxisX);
        tag.putDouble("TiltAxisY", tiltAxisY);
        tag.putDouble("TiltAxisZ", tiltAxisZ);
        tag.putDouble("TiltAngle", tiltAngle);
        tag.putDouble("CoreThrottle", coreThrottle);
        if (linkedCore != null) {
            tag.putLong("LinkedCore", linkedCore.asLong());
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        tiltAxisX = tag.getDouble("TiltAxisX");
        tiltAxisY = tag.contains("TiltAxisY") ? tag.getDouble("TiltAxisY") : 1.0d;
        tiltAxisZ = tag.getDouble("TiltAxisZ");
        tiltAngle = tag.getDouble("TiltAngle");
        coreThrottle = tag.contains("CoreThrottle") ? tag.getDouble("CoreThrottle") : 1.0d;
        linkedCore = tag.contains("LinkedCore") ? BlockPos.of(tag.getLong("LinkedCore")) : null;
        applyTiltToThrustVector();
    }
}
