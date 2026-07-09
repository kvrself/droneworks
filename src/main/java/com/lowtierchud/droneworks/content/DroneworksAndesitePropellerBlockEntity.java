package com.lowtierchud.droneworks.content;

import com.lowtierchud.droneworks.registry.DroneworksBlockEntities;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.INamedIconOptions;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour;
import com.simibubi.create.foundation.gui.AllIcons;
import dev.eriksonn.aeronautics.content.blocks.propeller.behaviour.PropellerActorBehaviour;
import dev.eriksonn.aeronautics.content.blocks.propeller.small.andesite.AndesitePropellerBlockEntity;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Quaterniond;
import org.joml.Vector3d;

public class DroneworksAndesitePropellerBlockEntity extends AndesitePropellerBlockEntity {
    // Reaction torque: the blades torque the craft about the prop axis, opposite their spin (Newton's third law).
    // Opposite-geared props cancel -> yaw stability; an imbalance yaws the craft — that's a feature, and it's also the
    // yaw ACTUATOR: the core's yaw command differentially trims blade RPM through the transmission (see physics tick).
    // Applied as an angular-velocity delta (rad/s per blade-RPM per second) because Rapier torque impulses are inert
    // against the craft's huge yaw inertia (measured: torque ~12 -> ~0 rotation). Sign: flip if yaw comes out mirrored.
    private static final double REACTION_RATE_PER_RPM = 0.005d;
    // Blade-RPM differential budget the transmission gives the yaw command at full effort. The thrust ripple of that
    // differential is neglected (on a real quad it nets out across the CW/CCW pairs).
    private static final double YAW_AUTHORITY_RPM = 192.0d;

    /**
     * BLADE spin direction, like fitting a CW or a CCW prop on a real quad: it does NOT change lift — lift up/down
     * follows the SHAFT's rotation direction, exactly like the base Aeronautics prop (reverse the shaft below to
     * reverse lift). The mode only mirrors the blade rotation (transmission output + matching blade handedness), which
     * flips the REACTION TORQUE: two parallel props on same-direction shafts with opposite modes both lift while their
     * torques cancel; same modes and the imbalance yaws the craft.
     */
    public enum PropellerMode implements INamedIconOptions {
        // spinSign = rotation FUNCTION (sign of blade direction + reaction torque). Signs swapped 2026-07-04 per user:
        // the "right" mode was rotating left, so now LEFT=+1 / RIGHT=-1 makes each label match its actual in-game
        // rotation. Icons: no CW-rotate icon exists in Create's set; I_REFRESH is drawn clockwise, I_ROTATE_CCW is not.
        // Order = scroll-menu order (SPIN_LEFT first/default); swapping the SIGN swaps the function WITHOUT moving the
        // menu entries.
        SPIN_LEFT(AllIcons.I_ROTATE_CCW, "droneworks.propeller.mode.spin_left", 1),
        SPIN_RIGHT(AllIcons.I_REFRESH, "droneworks.propeller.mode.spin_right", -1);

        private final AllIcons icon;
        private final String translationKey;
        private final int spinSign;

        PropellerMode(AllIcons icon, String translationKey, int spinSign) {
            this.icon = icon;
            this.translationKey = translationKey;
            this.spinSign = spinSign;
        }

        @Override
        public AllIcons getIcon() {
            return icon;
        }

        @Override
        public String getTranslationKey() {
            return translationKey;
        }
    }

    private ScrollOptionBehaviour<PropellerMode> thrustModeOption;
    private AutoConnectScrollOptionBehaviour autoConnectOption;
    private static final int SIGNAL_RANGE = 15;
    private static final double MAX_TILT_DEGREES = 60.0d;
    // Blade-RPM cap = a regular andesite propeller's shaft cap. The internal transmission means the blades reach this
    // regardless of shaft speed, but never EXCEED it — the drone prop's edge is torque, not top speed (see multiplier).
    private static final double MAX_CONTROLLED_RPM = 256.0d;
    private static final float STRESS_IMPACT_AT_MAX_RPM = 8.0f; // unlinked props: plain constant impact, like the base prop
    // The transmission trades shaft speed for torque, so its POWER demand is constant for a given blade RPM: total load
    // = SU_PER_BLADE_RPM * commandedRpm no matter how slow the input shaft turns. Create computes load as impact *
    // shaft RPM, so the impact is target/shaftSpeed — a slow shaft pays a huge per-RPM impact (that's the torque) and a
    // weak power source overstresses instead of giving free full thrust.
    private static final double SU_PER_BLADE_RPM = 8.0d;
    private static final double SYNC_EPSILON = 0.05d;
    private static final double ALTITUDE_HOLD_RESPONSE = 0.45d;
    private static final double ALTITUDE_HOLD_DAMPING = 0.22d;
    // Throttle-independent pitch/roll control authority (airmode), as a thrust-equivalent RPM at full per-prop control
    // demand. Added as a signed couple on top of the collective so attitude works even at low/zero throttle. Kept at
    // the blade-RPM cap: a prop's differential can never exceed its own maximum thrust.
    private static final double CONTROL_AUTHORITY_RPM = 256.0d;
    // Torque advantage over a regular andesite prop: static thrust is multiplied by this. Top speed is NOT ours to
    // model — Sable's own `getAirflowScaling()` inside `getScaledThrust()` already fades thrust linearly to ZERO once
    // the craft's speed along the prop axis reaches `getAirflow()` (confirmed from bytecode: clamp((airflow + v·axis)
    // / airflow, 0, 1)). A thrust multiplier steepens acceleration but cannot raise that airflow-anchored top speed.
    private static final double STATIC_THRUST_MULTIPLIER = 3.0d;
    // ...which means top speed ∝ reported airflow ∝ commanded RPM. Capping blade RPM at 256 (regular-prop parity)
    // halved the airflow and stalled axial flight at ~90 km/h (flight-tested; the old 512-RPM build reached ~180).
    // The transmission's blades are higher-pitch: they move air at 2x the wash speed of a base prop at the same RPM,
    // restoring the ~180-200 km/h axial top speed while blade RPM stays at the regular cap. Raise for a faster drone.
    private static final double AIRFLOW_MULTIPLIER = 2.0d;
    // Failsafe: if the owning core stops sending commands (broken, unloaded, off the sub-level) the prop cuts to zero
    // instead of flying away on its last order — like a real drone's signal-loss failsafe.
    private static final long COMMAND_FAILSAFE_TICKS = 10L;

    private BlockPos linkedCore;
    private double coreControlSignal;
    private double coreYawEffort;
    private double coreThrottle;
    private double coreCommandedRpm;
    private boolean coreStabilizationEnabled;
    private double altitudeHoldThrottle = 0.5d;
    private long lastCoreCommandTick; // 0, not Long.MIN_VALUE: gameTime - MIN_VALUE overflows and never trips the failsafe
    // Client-side visual blade rotation (degrees): the transmission spins the blades at the commanded RPM, so the
    // visual must follow THRUST (synced via the core's effective-thrust percent), not the input shaft speed.
    private float visualBladeAngle;
    private float visualBladeAnglePrev;
    private Vector3d holdTargetPosition;
    private double visualTiltAxisX;
    private double visualTiltAxisY = 1.0d;
    private double visualTiltAxisZ;
    private double visualTiltAngle;

    public DroneworksAndesitePropellerBlockEntity(BlockPos pos, BlockState state) {
        super(DroneworksBlockEntities.DRONE_PROPELLER.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        super.addBehaviours(behaviours);
        // Two scroll menus on the faces around the propeller's axis (never on the blade faces). Layout follows the
        // mounting: prop facing up/down -> side-by-side row near the base plate; prop facing sideways (wall-mounted,
        // blades vertical) -> stacked vertically. Left/top: blade spin direction; right/bottom: auto-connect (its own
        // behaviour TYPE — a second plain scroll option would replace the spin one in the behaviour map).
        thrustModeOption = new ScrollOptionBehaviour<>(PropellerMode.class,
                Component.translatable("droneworks.propeller.mode"), this,
                new PropellerOptionSlot(
                        new net.minecraft.world.phys.Vec3(4.0d / 16.0d, 3.0d / 16.0d, 15.5d / 16.0d),
                        new net.minecraft.world.phys.Vec3(8.0d / 16.0d, 12.0d / 16.0d, 15.5d / 16.0d)));
        behaviours.add(thrustModeOption);
        autoConnectOption = new AutoConnectScrollOptionBehaviour(this,
                new PropellerOptionSlot(
                        new net.minecraft.world.phys.Vec3(12.0d / 16.0d, 3.0d / 16.0d, 15.5d / 16.0d),
                        new net.minecraft.world.phys.Vec3(8.0d / 16.0d, 4.0d / 16.0d, 15.5d / 16.0d)));
        behaviours.add(autoConnectOption);
    }

    /**
     * Value-box slot that adapts to the propeller's mounting: shown only on faces off the spin axis; a horizontal
     * row (flat location) when the prop faces up/down, a vertical stack (upright location) when it faces sideways.
     */
    private static class PropellerOptionSlot extends CenteredSideValueBoxTransform {
        private final net.minecraft.world.phys.Vec3 flatLocation;
        private final net.minecraft.world.phys.Vec3 uprightLocation;
        private boolean upright;

        PropellerOptionSlot(net.minecraft.world.phys.Vec3 flatLocation, net.minecraft.world.phys.Vec3 uprightLocation) {
            super((state, direction) -> direction.getAxis() != state.getValue(BlockStateProperties.FACING).getAxis());
            this.flatLocation = flatLocation;
            this.uprightLocation = uprightLocation;
        }

        @Override
        public net.minecraft.world.phys.Vec3 getLocalOffset(net.minecraft.world.level.LevelAccessor level,
                                                            BlockPos pos,
                                                            BlockState state) {
            upright = state.getValue(BlockStateProperties.FACING).getAxis().isHorizontal();
            return super.getLocalOffset(level, pos, state);
        }

        @Override
        protected net.minecraft.world.phys.Vec3 getSouthLocation() {
            return upright ? uprightLocation : flatLocation;
        }
    }

    /** Whether the Drone Core on this sub-level may link this prop (scroll option; default = yes). */
    public boolean isAutoConnectEnabled() {
        return autoConnectOption == null || autoConnectOption.getValue() != AutoConnectMode.IGNORE.ordinal();
    }

    private PropellerMode getMode() {
        if (thrustModeOption == null) {
            return PropellerMode.SPIN_LEFT; // matches the new default (first menu entry)
        }
        int i = Mth.clamp(thrustModeOption.getValue(), 0, PropellerMode.values().length - 1);
        return PropellerMode.values()[i];
    }

    /** Blade spin direction sign from the scroll option (+1 right, -1 left); flips visuals and reaction torque only. */
    public int getSpinSign() {
        return getMode().spinSign;
    }

    /**
     * Actual blade spin handedness right now: mode sign x shaft direction, 0 when the shaft is stopped. The core
     * counts these to know how BALANCED the prop set is — commanded yaw torque can only be traded between
     * counter-spinning pairs, so an all-same-spin build has no yaw authority (and visibly spins from its imbalance).
     */
    public int getBladeHandedness() {
        float speed = getSpeed();
        if (Math.abs(speed) <= 1.0e-5f) {
            return 0;
        }
        return (int) Math.signum(speed) * getSpinSign();
    }

    @Override
    public void initialize() {
        super.initialize();
        if (level != null && !level.isClientSide()) {
            refreshRedstoneTilt();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level != null && level.isClientSide()) {
            advanceVisualBladeAngle();
        }
        if (level != null && !level.isClientSide()) {
            if (linkedCore != null
                    && (!(level.getBlockEntity(linkedCore) instanceof DroneCoreBlockEntity) || !isAutoConnectEnabled())) {
                // Core gone, or the pilot flipped this prop to IGNORE: fully unlink so redstone tilt works again.
                // MUST sync: the client picks its blade visual by linkedCore — a stale client-side link kept
                // disconnected props visually spinning with the core's thrust telemetry (user-reported).
                linkedCore = null;
                clearCoreCommands();
                setChanged();
                sendData();
            } else if (linkedCore != null && level.getGameTime() - lastCoreCommandTick > COMMAND_FAILSAFE_TICKS) {
                // Signal-loss failsafe: the core hasn't refreshed its command recently (it refreshes every tick while
                // controlling) — cut to zero rather than keep flying the stale order. The link itself stays; commands
                // resume the moment the core speaks again.
                clearCoreCommands();
            }
            refreshRedstoneTilt();
        }
    }

    // Client visual: linked blades spin at a rate driven by the core's synced effective-thrust percent (the
    // transmission spins the blades at commanded RPM, not the input shaft speed — the old shaft-driven visual never
    // sped up with throttle). Direction = shaft direction x spin mode; a small idle floor keeps a powered drone's
    // blades visibly turning; stalled/unpowered (shaft speed 0) freezes them.
    private void advanceVisualBladeAngle() {
        visualBladeAnglePrev = visualBladeAngle;
        if (linkedCore == null || !(level.getBlockEntity(linkedCore) instanceof DroneCoreBlockEntity core)) {
            return;
        }
        float spinDirection = Math.signum(getSpeed()) * getSpinSign();
        if (spinDirection == 0.0f) {
            return;
        }
        // Visual spin: under thrust the transmission drives the blades at the COMMANDED RPM; with no thrust command the
        // blades just follow the rotation SOURCE (the Create shaft speed), so a powered-but-idle prop shows its real
        // shaft RPM instead of a fixed floor. VISUAL ONLY — no physics change.
        double commandedRpm = core.getCommandedRpm();
        float visualRpm = commandedRpm > 1.0e-3d ? (float) commandedRpm : Math.abs(getSpeed());
        // deg per tick = rpm * 360 deg / (60 s * 20 ticks) = rpm * 0.3
        visualBladeAngle += spinDirection * visualRpm * 0.3f;
        if (Math.abs(visualBladeAngle) > 3600.0f) { // keep the accumulator small; shift both so interpolation is unaffected
            float shift = Math.signum(visualBladeAngle) * 3600.0f;
            visualBladeAngle -= shift;
            visualBladeAnglePrev -= shift;
        }
    }

    /** Interpolated client-side blade angle in degrees for the renderer (linked props only). */
    public float getVisualBladeAngle(float partialTicks) {
        return visualBladeAnglePrev + (visualBladeAngle - visualBladeAnglePrev) * partialTicks;
    }

    private void clearCoreCommands() {
        coreThrottle = 0.0d;
        coreCommandedRpm = 0.0d;
        coreControlSignal = 0.0d;
        coreYawEffort = 0.0d;
        coreStabilizationEnabled = false;
        holdTargetPosition = null;
    }

    public void refreshRedstoneTilt() {
        if (level == null) {
            return;
        }

        if (linkedCore != null) {
            return;
        }

        Direction facing = getBlockState().getValue(BlockStateProperties.FACING);
        double facingX = facing.getStepX();
        double facingY = facing.getStepY();
        double facingZ = facing.getStepZ();
        double tiltX = 0.0d;
        double tiltY = 0.0d;
        double tiltZ = 0.0d;

        for (Direction side : Direction.values()) {
            int signal = readSignal(side);
            tiltX += side.getStepX() * signal;
            tiltY += side.getStepY() * signal;
            tiltZ += side.getStepZ() * signal;
        }

        double alongFacing = tiltX * facingX + tiltY * facingY + tiltZ * facingZ;
        tiltX -= facingX * alongFacing;
        tiltY -= facingY * alongFacing;
        tiltZ -= facingZ * alongFacing;

        double tiltLength = Math.sqrt(tiltX * tiltX + tiltY * tiltY + tiltZ * tiltZ);
        double newAngle = Math.min(tiltLength / SIGNAL_RANGE, 1.0d) * MAX_TILT_DEGREES;
        double newAxisX = 0.0d;
        double newAxisY = 1.0d;
        double newAxisZ = 0.0d;

        if (tiltLength > 1.0e-5d && newAngle > 1.0e-5d) {
            tiltX /= tiltLength;
            tiltY /= tiltLength;
            tiltZ /= tiltLength;

            newAxisX = facingY * tiltZ - facingZ * tiltY;
            newAxisY = facingZ * tiltX - facingX * tiltZ;
            newAxisZ = facingX * tiltY - facingY * tiltX;

            double axisLength = Math.sqrt(newAxisX * newAxisX + newAxisY * newAxisY + newAxisZ * newAxisZ);
            if (axisLength > 1.0e-5d) {
                newAxisX /= axisLength;
                newAxisY /= axisLength;
                newAxisZ /= axisLength;
            }
        }

        if (Math.abs(newAngle - visualTiltAngle) > SYNC_EPSILON
                || Math.abs(newAxisX - visualTiltAxisX) > SYNC_EPSILON
                || Math.abs(newAxisY - visualTiltAxisY) > SYNC_EPSILON
                || Math.abs(newAxisZ - visualTiltAxisZ) > SYNC_EPSILON) {
            visualTiltAxisX = newAxisX;
            visualTiltAxisY = newAxisY;
            visualTiltAxisZ = newAxisZ;
            visualTiltAngle = newAngle;
            updatePropellerThrustDirection();
            syncVisualTilt();
        }
    }

    @Override
    public PropellerActorBehaviour createBehavior() {
        PropellerActorBehaviour behavior = super.createBehavior();
        configureTiltedAirParticles(behavior);
        return behavior;
    }

    public double getVisualTiltAxisX() {
        return visualTiltAxisX;
    }

    public double getVisualTiltAxisY() {
        return visualTiltAxisY;
    }

    public double getVisualTiltAxisZ() {
        return visualTiltAxisZ;
    }

    public double getVisualTiltAngle() {
        return visualTiltAngle;
    }

    public BlockPos getLinkedCore() {
        return linkedCore;
    }

    public void setLinkedCore(BlockPos corePos) {
        linkedCore = corePos;
        setChanged();
    }

    public void clearLinkedCore(BlockPos corePos) {
        if (linkedCore != null && linkedCore.equals(corePos)) {
            linkedCore = null;
            clearCoreCommands();
            setControlledTilt(new Vector3d(0.0d, 0.0d, 0.0d), 0.0d);
        }
    }

    public void setCoreControl(BlockPos corePos, double controlSignal, double yawEffort, double throttle, double commandedRpm, boolean stabilizationEnabled) {
        boolean wasStabilizing = coreStabilizationEnabled;
        boolean linkChanged = !corePos.equals(linkedCore);
        linkedCore = corePos;
        lastCoreCommandTick = level != null ? level.getGameTime() : lastCoreCommandTick;
        if (linkChanged) {
            setChanged();
            sendData(); // sync the link to the client immediately — it switches the blade visual to thrust-driven
        }
        coreStabilizationEnabled = stabilizationEnabled;
        if (coreStabilizationEnabled && !wasStabilizing) {
            holdTargetPosition = null;
            // Seed altitude hold from the pilot's current throttle instead of a fixed half-power baseline,
            // so engaging stabilization doesn't slam thrust to full when the hover point is lower.
            altitudeHoldThrottle = Mth.clamp(throttle, 0.0d, 1.0d);
        }
        if (!coreStabilizationEnabled) {
            coreThrottle = Mth.clamp(throttle, 0.0d, 1.0d);
            coreCommandedRpm = Mth.clamp(commandedRpm, 0.0d, MAX_CONTROLLED_RPM);
            holdTargetPosition = null;
        }
        coreControlSignal = Mth.clamp(controlSignal, -1.0d, 1.0d);
        coreYawEffort = Mth.clamp(yawEffort, -1.0d, 1.0d);
        updateNetworkStress();
        // Steering tilt is unused (the craft leans via the differential couple); keep the tilt neutral while linked.
        setControlledTilt(new Vector3d(), MAX_TILT_DEGREES);
    }

    /**
     * Fraction of the CURRENTLY AVAILABLE thrust this prop is actually using: the throttle in effect (pilot stick, or
     * the altitude-hold trim in stabilization mode), 0 when stalled/overstressed/unpowered. Normalised against current
     * conditions on purpose — full stick reads 100% at any airspeed/altitude. (Normalising against absolute static
     * max let Sable's airflow/pressure scaling drag a full-throttle reading down to ~25%, which read as broken.)
     */
    public double getAppliedThrustFraction() {
        if (linkedCore == null || isOverStressed() || Math.abs(getDirectionIndependentSpeed()) <= 1.0e-5f) {
            return 0.0d;
        }
        return Mth.clamp(coreThrottle, 0.0d, 1.0d);
    }

    @Override
    public float calculateStressApplied() {
        if (linkedCore == null) {
            return STRESS_IMPACT_AT_MAX_RPM;
        }
        // Transmission economics: the blades demand a constant POWER for the commanded RPM, however slow the input
        // shaft is. Create computes total load as impact * shaft RPM, so impact = (SU_PER_BLADE_RPM * commandedRpm) /
        // shaftSpeed — a fast shaft pays a small per-RPM impact, a slow shaft pays a huge one (torque conversion), and
        // an underpowered network overstresses and stalls instead of yielding free full thrust. The divisor is floored
        // at 1 RPM so near-zero shaft speeds don't blow the impact up to infinity (sub-1-RPM shafts just pay less).
        // The 0.9999 margin absorbs float rounding in the divide: at shaft speeds that don't divide the SU target
        // exactly in binary, impact*speed rounded a hair ABOVE the target, so an engine sized EXACTLY to the props
        // (e.g. 8192 SU for 4x2048) tripped overstress by ~0.0002 SU. Never demand a whisker more than advertised.
        float shaftSpeed = Math.abs(getTheoreticalSpeed());
        if (shaftSpeed <= 1.0e-5f || coreCommandedRpm <= 1.0e-5d) {
            return 0.0f;
        }
        return (float) (SU_PER_BLADE_RPM * coreCommandedRpm * 0.9999d / Math.max(shaftSpeed, 1.0f));
    }

    @Override
    public boolean isActive() {
        return linkedCore != null
                ? (coreStabilizationEnabled && Math.abs(getDirectionIndependentSpeed()) > 1.0e-5f)
                        || coreCommandedRpm > 1.0e-5d
                        || Math.abs(coreControlSignal) > 1.0e-5d // roll/pitch command spins this prop up even at zero throttle
                : super.isActive();
    }

    @Override
    public double getThrust() {
        return linkedCore != null ? getConfigThrust() * getSignedCommandedRpm() : super.getThrust();
    }

    @Override
    public double getAirflow() {
        // AIRFLOW_MULTIPLIER sets the axial top speed: Sable's getAirflowScaling() zeroes thrust at this airspeed.
        return linkedCore != null ? getConfigAirflow() * getSignedCommandedRpm() * AIRFLOW_MULTIPLIER : super.getAirflow();
    }

    @Override
    public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        if (timeStep <= 0.0d) {
            return;
        }
        // Propeller power: a prop whose shaft isn't actually spinning, OR whose Create network is OVERSTRESSED,
        // produces NOTHING — no thrust, no reaction torque, no yaw authority (like any overstressed kinetic machine, it
        // stalls). This is what makes the overstress real instead of a cosmetic warning: run the network out of
        // capacity and the drone loses everything and falls.
        double shaftSpeed = getSpeed();
        boolean powered = Math.abs(getDirectionIndependentSpeed()) > 1.0e-5f && !isOverStressed();
        if (!powered) {
            return;
        }

        Vector3d direction = getTiltedThrustDirection();

        // Reaction torque about the prop axis, opposite the BLADE spin (Newton's third law). Blade spin = shaft
        // direction mirrored by the spin-direction mode, so two parallel props on same-direction shafts with opposite
        // modes both lift while their reactions cancel (real-quad CW/CCW pair); same modes and the imbalance yaws the
        // craft. For linked props the blades turn at the commanded RPM (transmission); unlinked props spin with the
        // shaft. The core's yaw command rides on top as a blade-RPM differential trimmed by the transmission — its
        // sign is chosen per-prop so every prop's reaction CHANGE points the same way, which is exactly what
        // differentially speeding CW props and slowing CCW props does on a real quad. Applied as an angular-velocity
        // delta because Rapier torque impulses are inert at this scale.
        double bladeRpm = linkedCore != null ? coreCommandedRpm : Math.abs(shaftSpeed);
        double reactionRpm = -Math.signum(shaftSpeed) * getSpinSign() * bladeRpm + coreYawEffort * YAW_AUTHORITY_RPM;
        if (Math.abs(reactionRpm) > 1.0e-5d) {
            // FRAME MATTERS: addLinearAndAngularVelocity takes WORLD-frame vectors (applyImpulseAtPoint below is
            // plot-local). The prop axis must be transformed through the craft's pose — applying it untransformed
            // matched upright flight but reversed the torque's body-frame sign once inverted (180-degree pitch), so
            // the yaw damping loop became positive feedback and spun the craft up uncontrollably.
            Vector3d worldAxis = subLevel.logicalPose().transformNormal(direction, new Vector3d());
            Vector3d angularDelta = worldAxis.mul(reactionRpm * REACTION_RATE_PER_RPM * timeStep);
            handle.addLinearAndAngularVelocity(new Vector3d(), angularDelta);
        }

        if (!isActive()) {
            return;
        }

        updateLinkedStabilizedControl(subLevel, handle, timeStep);
        // Thrust = collective (throttle / altitude-hold) + a pitch/roll control couple. getScaledThrust() is SIGNED —
        // its sign encodes the lift direction for this prop's facing/spin (it can legitimately be negative), so the total
        // is clamped to a symmetric magnitude, NOT to [0, max]. (Clamping to [0, max] zeroed lift for props whose lift
        // value is negative.) Pitch/roll still works at any throttle via the control couple. Yaw is the reaction torque.
        // Torque advantage: much higher static thrust than the base prop. getScaledThrust() already contains Sable's
        // airflow scaling (thrust → 0 at getAirflow() airspeed along the axis), so the multiplier steepens acceleration
        // while the top speed stays anchored by AIRFLOW_MULTIPLIER — no separate wash model needed here.
        double collectiveThrust = getScaledThrust();
        if (linkedCore != null) {
            collectiveThrust *= STATIC_THRUST_MULTIPLIER;
        }
        double controlThrust = getConfigThrust() * CONTROL_AUTHORITY_RPM * coreControlSignal;
        // Clamp ceiling must fit the FULL collective PLUS the FULL control couple, otherwise a large collective
        // saturates both props and squeezes the pitch/roll couple to ~0 — killing attitude authority mid-flip.
        // Reserving that headroom keeps the couple intact at any throttle/orientation.
        double maxThrustMagnitude = Math.abs(getConfigThrust())
                * (MAX_CONTROLLED_RPM * STATIC_THRUST_MULTIPLIER + CONTROL_AUTHORITY_RPM);
        double scaledThrust = Mth.clamp(collectiveThrust + controlThrust, -maxThrustMagnitude, maxThrustMagnitude);
        if (!Double.isFinite(scaledThrust) || Math.abs(scaledThrust) <= 1.0e-7d) {
            return;
        }

        Vector3d impulse = direction.mul(scaledThrust * timeStep);
        Vector3d point = new Vector3d(
                worldPosition.getX() + 0.5d,
                worldPosition.getY() + 0.5d,
                worldPosition.getZ() + 0.5d
        );
        handle.applyImpulseAtPoint(point, impulse);
    }

    private Vector3d getTiltedThrustDirection() {
        Direction facing = getBlockState().getValue(BlockStateProperties.FACING);
        Vector3d direction = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        if (visualTiltAngle <= 1.0e-5d) {
            return direction;
        }

        return new Quaterniond()
                .rotationAxis(
                        Math.toRadians(visualTiltAngle),
                        visualTiltAxisX,
                        visualTiltAxisY,
                        visualTiltAxisZ
                )
                .transform(direction)
                .normalize();
    }

    private void configureTiltedAirParticles(PropellerActorBehaviour behavior) {
        behavior.setThrustDirection(getTiltedThrustDirection());
        behavior.setParticlePositionUpdater((particlePosition, random) -> {
            if (behavior.getLayers().isEmpty()) {
                particlePosition.set(0.0d, 0.0d, 0.0d);
                return;
            }

            PropellerActorBehaviour.PropellerLayer layer = behavior.getLayers().get(random.nextInt(behavior.getLayers().size()));
            double radius = Math.sqrt(Mth.lerp(random.nextFloat(), layer.innerRadiusSquared(), layer.outerRadiusSquared()));
            double angle = Math.PI * 2.0d * random.nextFloat();

            particlePosition.set(
                    Math.cos(angle) * radius,
                    layer.offset(),
                    Math.sin(angle) * radius
            );
            getBlockDirection().getRotation().transform(particlePosition);
            applyTiltRotation(particlePosition);
        });
    }

    private void updatePropellerThrustDirection() {
        if (prop != null) {
            prop.setThrustDirection(getTiltedThrustDirection());
        }
    }

    private void setControlledTilt(Vector3d desiredHorizontalTilt, double maxDegrees) {
        Direction facing = getBlockState().getValue(BlockStateProperties.FACING);
        Vector3d facingVector = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        Vector3d tiltVector = new Vector3d(desiredHorizontalTilt);
        tiltVector.sub(new Vector3d(facingVector).mul(tiltVector.dot(facingVector)));

        double tiltLength = tiltVector.length();
        double newAngle = Mth.clamp(tiltLength, 0.0d, 1.0d) * maxDegrees;
        double newAxisX = 0.0d;
        double newAxisY = 1.0d;
        double newAxisZ = 0.0d;

        if (tiltLength > 1.0e-5d && newAngle > 1.0e-5d) {
            tiltVector.normalize();
            Vector3d axis = facingVector.cross(tiltVector, new Vector3d());
            if (axis.lengthSquared() > 1.0e-10d) {
                axis.normalize();
                newAxisX = axis.x;
                newAxisY = axis.y;
                newAxisZ = axis.z;
            }
        }

        boolean shouldSync = Math.abs(newAngle - visualTiltAngle) > SYNC_EPSILON
                || Math.abs(newAxisX - visualTiltAxisX) > SYNC_EPSILON
                || Math.abs(newAxisY - visualTiltAxisY) > SYNC_EPSILON
                || Math.abs(newAxisZ - visualTiltAxisZ) > SYNC_EPSILON;

        if (shouldSync) {
            visualTiltAxisX = newAxisX;
            visualTiltAxisY = newAxisY;
            visualTiltAxisZ = newAxisZ;
            visualTiltAngle = newAngle;
            updatePropellerThrustDirection();
            syncVisualTilt();
        }
    }

    private void applyTiltRotation(Vector3d vector) {
        if (visualTiltAngle <= 1.0e-5d) {
            return;
        }

        new Quaterniond()
                .rotationAxis(
                        Math.toRadians(visualTiltAngle),
                        visualTiltAxisX,
                        visualTiltAxisY,
                        visualTiltAxisZ
                )
                .transform(vector);
    }

    private void updateLinkedStabilizedControl(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        if (linkedCore == null) {
            return;
        }

        // Attitude (pitch/roll/yaw) is handled entirely by the core's control loops driving the prop differential.
        // The propeller itself only runs the throttle PD (altitude hold) in stabilization mode.
        if (coreStabilizationEnabled) {
            updateAltitudeHoldThrottle(subLevel, handle, timeStep);
        }
    }

    private void updateAltitudeHoldThrottle(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        Vector3d currentPosition = new Vector3d(subLevel.logicalPose().position());
        if (holdTargetPosition == null) {
            holdTargetPosition = new Vector3d(currentPosition);
        }

        double altitudeError = holdTargetPosition.y - currentPosition.y;
        double verticalVelocity = handle.getLinearVelocity().y();
        double throttleChange = (altitudeError * ALTITUDE_HOLD_RESPONSE - verticalVelocity * ALTITUDE_HOLD_DAMPING) * timeStep;
        altitudeHoldThrottle = Mth.clamp(altitudeHoldThrottle + throttleChange, 0.0d, 1.0d);
        coreThrottle = altitudeHoldThrottle;
        coreCommandedRpm = coreThrottle * MAX_CONTROLLED_RPM;
        updateNetworkStress();
    }

    private double getSignedCommandedRpm() {
        float actualSpeed = getDirectionIndependentSpeed();
        if (Math.abs(actualSpeed) <= 1.0e-5f) {
            return 0.0d;
        }
        // Lift direction follows the SHAFT rotation only, like the base Aeronautics prop (reverse the shaft below to
        // reverse lift). The spin-direction mode deliberately does NOT appear here — it flips blade spin (visual +
        // reaction torque), never the thrust.
        return Math.signum(actualSpeed) * coreCommandedRpm;
    }

    private void updateNetworkStress() {
        if (hasNetwork()) {
            getOrCreateNetwork().updateStressFor(this, calculateStressApplied());
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putDouble("VisualTiltAxisX", visualTiltAxisX);
        tag.putDouble("VisualTiltAxisY", visualTiltAxisY);
        tag.putDouble("VisualTiltAxisZ", visualTiltAxisZ);
        tag.putDouble("VisualTiltAngle", visualTiltAngle);
        tag.putDouble("CoreThrottle", coreThrottle);
        tag.putDouble("CoreCommandedRpm", coreCommandedRpm);
        tag.putBoolean("CoreStabilizationEnabled", coreStabilizationEnabled);
        tag.putDouble("AltitudeHoldThrottle", altitudeHoldThrottle);
        if (linkedCore != null) {
            tag.putLong("LinkedCore", linkedCore.asLong());
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        visualTiltAxisX = tag.getDouble("VisualTiltAxisX");
        visualTiltAxisY = tag.contains("VisualTiltAxisY") ? tag.getDouble("VisualTiltAxisY") : 1.0d;
        visualTiltAxisZ = tag.getDouble("VisualTiltAxisZ");
        visualTiltAngle = tag.getDouble("VisualTiltAngle");
        coreThrottle = tag.contains("CoreThrottle") ? tag.getDouble("CoreThrottle") : 0.0d;
        coreCommandedRpm = tag.contains("CoreCommandedRpm") ? tag.getDouble("CoreCommandedRpm") : 0.0d;
        coreStabilizationEnabled = tag.getBoolean("CoreStabilizationEnabled");
        altitudeHoldThrottle = tag.contains("AltitudeHoldThrottle") ? tag.getDouble("AltitudeHoldThrottle") : 0.5d;
        linkedCore = tag.contains("LinkedCore") ? BlockPos.of(tag.getLong("LinkedCore")) : null;
        updatePropellerThrustDirection();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        write(tag, registries, true);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        read(packet.getTag(), registries, true);
    }

    private int readSignal(Direction side) {
        // Same dual-convention read as the Drone Core (proven): vanilla's convention is getSignal(pos.relative(side),
        // side) — the old single query with side.getOpposite() missed directly-adjacent DIRECTIONAL sources
        // (repeaters/comparators/dust pointing into the prop), which the broad neighbor fallback doesn't cover either
        // (it only sees blocks AROUND the adjacent position, not the one at it). User-reported as "directional
        // redstone input doesn't work".
        BlockPos sourcePos = worldPosition.relative(side);
        int towardProp = Math.max(
                level.getSignal(sourcePos, side.getOpposite()),
                level.getDirectSignal(sourcePos, side.getOpposite()));
        int fromPropSide = Math.max(
                level.getSignal(sourcePos, side),
                level.getDirectSignal(sourcePos, side));
        int neighborSignal = level.getBestNeighborSignal(sourcePos); // legacy breadth: powered blocks near the side
        return Mth.clamp(Math.max(Math.max(towardProp, fromPropSide), neighborSignal), 0, SIGNAL_RANGE);
    }

    private void syncVisualTilt() {
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

}
