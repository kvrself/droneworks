package com.lowtierchud.droneworks.content;

import com.lowtierchud.droneworks.registry.DroneworksBlockEntities;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.joml.Vector3d;

public class DroneCoreBlockEntity extends SmartBlockEntity implements BlockEntitySubLevelActor {
    private static final int SIGNAL_RANGE = 15;
    // The propeller's internal transmission spins the blades at the commanded RPM regardless of shaft speed, but never
    // faster than a regular andesite propeller's shaft cap — the drone prop's advantage is TORQUE (acceleration and
    // control authority), not top speed. Top speed itself is capped by the prop-wash model in the propeller.
    private static final double MAX_RPM = 256.0d;
    private static final double RPM_PER_SIGNAL = MAX_RPM / SIGNAL_RANGE;
    private static final double COMMAND_EPSILON = 1.0e-5d;
    // Quadratic aerodynamic body drag (replaces the old hard velocity clamp): dv = -v*|v|*DRAG*dt each physics tick.
    // Gives a natural terminal velocity (~sqrt(g/DRAG) ~ 58 m/s free fall) and preserved momentum; the POWERED top
    // speed is set by the propellers' wash speed, so leaning hard doesn't break the speed envelope.
    private static final double DRAG_COEFFICIENT = 0.003d;

    // Real-drone differential mixer: pitch/roll come from a thrust differential across ALL props, not per-prop tilt.
    // Rate controller (like a flight-controller rate loop): the stick commands a desired BODY rotation rate, and the
    // differential is proportional to the rate ERROR — so holding a stick settles at a bounded rate and releasing it
    // damps rotation back to zero. Open-loop (stick -> torque directly) ran away at idle throttle and tumbled.
    // Pitch/roll stick sensitivity: the Drone Core's scroll menu picks a percentage of these BASE rates. 100% = the
    // original tuning (6.0 rad/s, too twitchy for most builds), default 50% = 3.0 rad/s.
    private static final double BASE_PITCH_RATE = 6.0d;       // rad/s at full pitch stick and 100% sensitivity
    private static final double BASE_ROLL_RATE = 6.0d;        // rad/s at full roll stick and 100% sensitivity
    private static final int DEFAULT_SENSITIVITY_PERCENT = 50;
    // While COMMANDING, the drive gain reaches the rate fast; once the stick is CENTERED we damp with the much weaker
    // RATE_DAMP_GAIN so the rotation COASTS to a stop (keeps momentum) instead of braking instantly.
    private static final double PITCH_RATE_GAIN = 0.3d;       // control effort (toward 1) per rad/s of pitch-rate error
    private static final double ROLL_RATE_GAIN = 0.3d;        // control effort (toward 1) per rad/s of roll-rate error
    private static final double RATE_DAMP_GAIN = 0.05d;       // gentle damping when the stick is released -> momentum
    // ANGLE mode (stabilization ON), the textbook flight-controller architecture: stick commands a TILT ANGLE (not a
    // rate); an outer angle loop turns the angle error into a desired rate, which feeds the same rate loop -> the same
    // physical prop differential. Releasing the stick targets 0 tilt, so the craft self-levels through its propellers —
    // no direct angular-velocity leveling, so leveling authority is honestly bounded by what the props can produce.
    private static final double MAX_TILT_ANGLE = Math.toRadians(30.0d); // full stick = 30 degrees of lean
    private static final double ANGLE_GAIN = 4.0d;            // desired rate (rad/s) per rad of tilt-angle error

    // Yaw: commanded via a blade-RPM DIFFERENTIAL through the propellers' transmissions (reaction-torque imbalance),
    // exactly like a real multirotor. The core runs the rate loop and sends a yaw effort in [-1, 1] to every prop; the
    // props turn it into reaction torque. No prop power -> no yaw authority, automatically.
    private static final double MAX_YAW_RATE = 2.0d;          // rad/s at full yaw input / max heading-correction rate
    // Loop tuning (2026-07-02, after visible left-right yaw hunting in free fall): heading gain 3.0 / rate gain 0.5
    // gave a damping ratio of ~0.4 — every correction overshot ~25% and swung back, a sustained wag with the 20Hz
    // command latency and no aero yaw damping. Lower heading pull + firmer rate damping ≈ 0.7 (barely overshoots).
    private static final double YAW_RATE_GAIN = 0.8d;         // yaw effort (toward 1) per rad/s of yaw-rate error
    private static final double YAW_HEADING_GAIN = 1.5d;      // desired yaw rate (rad/s) per rad of heading error
    // Inside this heading error the hold stops steering and only damps the rate (target stays locked): kills the
    // micro-correction limit cycle around zero without letting real drift build up (~1.5 degrees is invisible).
    private static final double YAW_HEADING_DEADBAND = Math.toRadians(1.5d);
    // Heading-hold engages only when the craft is within ~60 degrees of upright (bodyUp.y above this). Beyond that the
    // forward reference axis tilts/flips (pitching to 180 flips "forward"), which would read as a phantom yaw error.
    private static final double YAW_HEADING_HOLD_MIN_UP = 0.5d;

    private static final Vector3d LOCAL_UP = new Vector3d(0.0d, 1.0d, 0.0d);

    private double yawCommand;
    private boolean controllingDrone;
    private double stabilityMultiplier = 1.0d; // ANGLE-mode strength from the Drone Controls menu (1.0 = baseline, 2.0 = max)
    private Vector3d yawHeadingTarget;
    private boolean headingErrorValid;
    private double headingError;
    // Body rates/attitude measured in the physics tick (has the pose + angular velocity), consumed by the control
    // loops in applyControls. localForward/localRight are the craft's local axes, published by applyControls.
    private double bodyPitchRate;
    private double bodyRollRate;
    private double bodyYawRate;
    private double bodyPitchAngle; // rad, positive = nose-down (matches pitchEffort sign convention)
    private double bodyRollAngle;  // rad, positive = rolled right
    private final Vector3d localForward = new Vector3d();
    private final Vector3d localRight = new Vector3d();
    // Top-face redstone (throttle) signal, synced to the client for the flight HUD.
    private int topRedstoneSignal;
    // ACTUAL thrust 0-100% (average applied-thrust fraction of the props: includes altitude-hold trim and the airflow
    // fade at speed, zero when stalled/overstressed), synced so the HUD and sound follow real thrust, not the command.
    private int effectiveThrustSignal;
    private ScrollValueBehaviour sensitivityOption;

    public DroneCoreBlockEntity(BlockPos pos, BlockState state) {
        super(DroneworksBlockEntities.DRONE_CORE.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        // Create scroll menu: pitch/roll stick sensitivity as a percentage of the BASE rates (100% = original tuning).
        sensitivityOption = new ScrollValueBehaviour(
                Component.translatable("droneworks.core.sensitivity"), this, new CenteredSideValueBoxTransform())
                .between(1, 100)
                .withFormatter(value -> value + "%");
        sensitivityOption.value = DEFAULT_SENSITIVITY_PERCENT;
        behaviours.add(sensitivityOption);
    }

    /** Pitch/roll sensitivity percent (1-100). Legacy cores saved before the option existed read 0 → default. */
    private int getSensitivityPercent() {
        int value = sensitivityOption != null ? sensitivityOption.getValue() : DEFAULT_SENSITIVITY_PERCENT;
        return value <= 0 ? DEFAULT_SENSITIVITY_PERCENT : value;
    }

    @Override
    public void tick() {
        super.tick();
        if (level != null && !level.isClientSide()) {
            applyControls(level, getBlockState());
        }
    }

    private void applyControls(Level level, BlockState state) {
        // Cleared up front; only set true once this core is confirmed the sub-level's single owner below. The
        // physics tick reads this so non-owner cores (and cores off a sub-level) do nothing.
        controllingDrone = false;

        // The drone is the set of blocks sharing this core's Sable sub-level. Off a sub-level there is no drone to fly.
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !container.inBounds(worldPosition)) {
            return;
        }
        LevelPlot plot = container.getPlot(new ChunkPos(worldPosition));
        if (plot == null) {
            return;
        }

        List<DroneworksAndesitePropellerBlockEntity> propellers = new ArrayList<>();
        List<TiltingPropellerBearingBlockEntity> bearings = new ArrayList<>();
        DroneControlsBlockEntity controls = null;
        BlockPos ownerCorePos = worldPosition;
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) {
                continue;
            }
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity instanceof DroneworksAndesitePropellerBlockEntity propeller) {
                    // Props set to IGNORE stay standalone: excluded from the mixer, never commanded, keep redstone tilt.
                    if (propeller.isAutoConnectEnabled()) {
                        propellers.add(propeller);
                    }
                } else if (blockEntity instanceof TiltingPropellerBearingBlockEntity bearing) {
                    if (bearing.isAutoConnectEnabled()) {
                        bearings.add(bearing);
                    }
                } else if (blockEntity instanceof DroneControlsBlockEntity foundControls) {
                    // Deterministic single controller: lowest packed position wins.
                    if (controls == null || foundControls.getBlockPos().asLong() < controls.getBlockPos().asLong()) {
                        controls = foundControls;
                    }
                } else if (blockEntity instanceof DroneCoreBlockEntity core && core != this) {
                    // Deterministic single owner per sub-level: lowest packed position controls; others stay idle.
                    if (core.getBlockPos().asLong() < ownerCorePos.asLong()) {
                        ownerCorePos = core.getBlockPos();
                    }
                }
            }
        }

        if (!ownerCorePos.equals(worldPosition)) {
            return;
        }
        controllingDrone = true;
        // ANGLE-mode (stabilization) strength from the Drone Controls menu: 0% = baseline (1.0x), 100% = 2.0x. Applied
        // to the angle gain, the leveling-rate cap AND the rate-loop gain, so the swing compounds and is clearly felt
        // (the old +30% on the angle gain alone vanished behind the rate clamp and was imperceptible in flight).
        stabilityMultiplier = 1.0d + (controls != null ? controls.getStabilityPercent() : 0) / 100.0d;

        int throttleSignal = readSignal(Direction.UP);
        if (throttleSignal != topRedstoneSignal) {
            topRedstoneSignal = throttleSignal; // sync to client for the flight HUD (only on change, not every tick)
            setChanged();
            sendData();
        }
        double commandedRpm = throttleSignal == 0 ? 0.0d : Math.min(throttleSignal * RPM_PER_SIGNAL, MAX_RPM);
        double throttle = commandedRpm / MAX_RPM;
        boolean stabilizationEnabled = readSignal(Direction.DOWN) >= SIGNAL_RANGE;

        // Flip/acro mode toggle: redstone >=15 on the core's RIGHT face (its FACING turned clockwise) swaps the stable
        // rate controller for the OPEN-LOOP response (stick -> torque directly). No rate limit -> very fast flips
        // and rolls (~1s barrel roll). Default (no signal) keeps the bounded, self-damping rate controller.
        boolean directControlMode = readSignal(state.getValue(DroneCoreBlock.FACING).getClockWise()) >= SIGNAL_RANGE;

        DroneControlsBlockEntity.ControlInput input = controls != null ? controls.sample() : null;
        double forward = input != null ? input.pitch() : 0.0d;
        double strafe = input != null ? input.roll() : 0.0d;
        double yaw = input != null ? input.yaw() : 0.0d;
        yawCommand = yaw; // read by the physics tick to decide when to capture/drop the heading-hold target
        // Forward/main direction is the DRONE CORE's own facing: rotating the core changes which props are front/back
        // and where the commander camera looks. The Drone Controls block only supplies the pitch/roll/yaw magnitudes.
        Direction front = state.getValue(DroneCoreBlock.FACING);
        Direction right = front.getClockWise();

        // The controls block reads pitch/roll in ITS OWN facing frame; re-express them in the CORE frame so the command
        // matches the core-defined forward (and the commander camera). With the controls block faced the same way as the
        // core this is identity; otherwise it projects the pilot input onto the core axes instead of applying a
        // controls-frame value along core axes — which is what read as inverted/rotated input.
        if (input != null && input.facing() != front) {
            Vector3d controlsForward = directionVector(input.facing());
            Vector3d controlsRight = directionVector(input.facing().getClockWise());
            Vector3d coreForward = directionVector(front);
            Vector3d coreRight = directionVector(right);
            Vector3d command = new Vector3d(controlsForward).mul(forward).add(new Vector3d(controlsRight).mul(strafe));
            forward = command.dot(coreForward);
            strafe = command.dot(coreRight);
        }

        // Real-drone mixer. Pitch and roll are produced by a THRUST DIFFERENTIAL across all propellers (front vs back
        // for pitch, left vs right for roll), never by tilting individual props. Each propeller applies its thrust
        // impulse at its own block position (propeller sable$physicsTick -> applyImpulseAtPoint), so a thrust
        // differential becomes a torque about the craft's centre of mass through the moment arm. We send each prop a
        // SIGNED control demand in [-1, 1]; the propeller turns it into a throttle-INDEPENDENT control couple (airmode)
        // that can drive one side up and the opposite side DOWN (reverse). That makes a pure couple with full authority
        // and ~zero net lift change, so the craft can pull back from any attitude even at low throttle.
        Vector3d forwardVector = directionVector(front);
        Vector3d rightVector = directionVector(right);
        // Publish the craft's local fwd/right axes so the physics tick can measure body rates/attitude from them.
        localForward.set(forwardVector);
        localRight.set(rightVector);

        // Stick sensitivity from the core's scroll menu: scales the commanded pitch/roll rates (100% = BASE rates).
        double sensitivity = getSensitivityPercent() / 100.0d;
        double maxPitchRate = BASE_PITCH_RATE * sensitivity;
        double maxRollRate = BASE_ROLL_RATE * sensitivity;

        double pitchEffort;
        double rollEffort;
        if (directControlMode) {
            // Open-loop (flip/acro): raw stick -> control effort (torque), no rate limit, no damping.
            pitchEffort = Mth.clamp(forward, -1.0d, 1.0d);
            rollEffort = Mth.clamp(strafe, -1.0d, 1.0d);
        } else if (stabilizationEnabled) {
            // ANGLE mode: stick -> target tilt angle; angle error -> desired rate -> rate loop. Centred stick targets
            // level, so self-leveling happens through the same prop differential as everything else. The stability
            // knob scales the whole chain: how eagerly it targets the angle, how fast it may rotate to get there, and
            // how hard the rate loop pushes — 100% is a visibly locked-in leveler, 0% a soft baseline.
            double levelPitchRateCap = maxPitchRate * stabilityMultiplier;
            double levelRollRateCap = maxRollRate * stabilityMultiplier;
            double desiredPitchRate = Mth.clamp(
                    (forward * MAX_TILT_ANGLE - bodyPitchAngle) * ANGLE_GAIN * stabilityMultiplier,
                    -levelPitchRateCap, levelPitchRateCap);
            double desiredRollRate = Mth.clamp(
                    (strafe * MAX_TILT_ANGLE - bodyRollAngle) * ANGLE_GAIN * stabilityMultiplier,
                    -levelRollRateCap, levelRollRateCap);
            pitchEffort = Mth.clamp((desiredPitchRate - bodyPitchRate) * PITCH_RATE_GAIN * stabilityMultiplier, -1.0d, 1.0d);
            rollEffort = Mth.clamp((desiredRollRate - bodyRollRate) * ROLL_RATE_GAIN * stabilityMultiplier, -1.0d, 1.0d);
        } else {
            // RATE mode (acro): stick -> desired body rate. Drive gain while commanding (reaches the max rate quickly),
            // but a much weaker damp gain once the stick is centered, so a roll/pitch COASTS to a stop (keeps momentum)
            // rather than braking instantly. bodyPitchRate/bodyRollRate from the physics tick.
            double pitchGain = Math.abs(forward) > COMMAND_EPSILON ? PITCH_RATE_GAIN : RATE_DAMP_GAIN;
            double rollGain = Math.abs(strafe) > COMMAND_EPSILON ? ROLL_RATE_GAIN : RATE_DAMP_GAIN;
            pitchEffort = Mth.clamp((forward * maxPitchRate - bodyPitchRate) * pitchGain, -1.0d, 1.0d);
            rollEffort = Mth.clamp((strafe * maxRollRate - bodyRollRate) * rollGain, -1.0d, 1.0d);
        }

        // Yaw rate loop: stick commands a yaw rate; with the stick centred and the craft near upright, the heading
        // hold supplies the desired rate instead (captured when the stick was last released). The resulting effort is
        // actuated by the PROPS (blade-RPM differential -> reaction-torque imbalance), so yaw dies with prop power.
        // Yaw scales with the SAME core sensitivity knob as pitch/roll, so all three axes share one correlation.
        double maxYawRate = MAX_YAW_RATE * sensitivity;
        double desiredYawRate;
        if (Math.abs(yaw) > COMMAND_EPSILON) {
            desiredYawRate = yaw * maxYawRate;
        } else if (headingErrorValid && Math.abs(headingError) > YAW_HEADING_DEADBAND) {
            desiredYawRate = Mth.clamp(headingError * YAW_HEADING_GAIN, -maxYawRate, maxYawRate);
        } else {
            desiredYawRate = 0.0d; // steep attitude, inside the deadband, or just engaged: only damp the yaw rate
        }
        double yawEffort = Mth.clamp((desiredYawRate - bodyYawRate) * YAW_RATE_GAIN, -1.0d, 1.0d);
        // Bearings actuate the raw desired yaw (they have their own yaw mechanism, not gated by prop spin balance).
        double bearingYawEffort = yawEffort;

        // Yaw authority requires BALANCED counter-spinning props, like a real quad: commanded yaw torque is a trade of
        // reaction between CW and CCW blades, so only PAIRS contribute — the unpaired remainder gets nothing. An
        // all-same-spin build therefore has ZERO yaw authority: its reaction imbalance free-runs and visibly spins the
        // craft (realistic — balance the spin-direction modes/gearing to fix it). Previously the rate loop silently
        // cancelled the imbalance with unphysical free counter-torque, which also ate the whole yaw budget.
        int spinRight = 0;
        int spinLeft = 0;
        for (DroneworksAndesitePropellerBlockEntity propeller : propellers) {
            int handedness = propeller.getBladeHandedness();
            if (handedness > 0) {
                spinRight++;
            } else if (handedness < 0) {
                spinLeft++;
            }
        }
        int spinningProps = spinRight + spinLeft;
        double yawAuthorityFraction = spinningProps > 0 ? 2.0d * Math.min(spinRight, spinLeft) / spinningProps : 0.0d;
        yawEffort *= yawAuthorityFraction;

        int propellerCount = propellers.size();

        // Moment-arm origin = the propellers' CENTROID (their lift centre), not the core position. Measuring arms from
        // the centroid makes the pitch/roll differential a pure couple (net thrust change ~0) no matter where the core
        // is placed, so the core no longer has to sit at the geometric centre — it's just a control block with a facing.
        double centroidX = 0.0d;
        double centroidZ = 0.0d;
        if (propellerCount > 0) {
            for (DroneworksAndesitePropellerBlockEntity propeller : propellers) {
                centroidX += propeller.getBlockPos().getX();
                centroidZ += propeller.getBlockPos().getZ();
            }
            centroidX /= propellerCount;
            centroidZ /= propellerCount;
        }

        double[] forwardArm = new double[propellerCount];
        double[] rightArm = new double[propellerCount];
        double maxForwardArm = 0.0d;
        double maxRightArm = 0.0d;
        for (int i = 0; i < propellerCount; i++) {
            BlockPos propellerPos = propellers.get(i).getBlockPos();
            double dx = propellerPos.getX() - centroidX;
            double dz = propellerPos.getZ() - centroidZ;
            forwardArm[i] = dx * forwardVector.x + dz * forwardVector.z;
            rightArm[i] = dx * rightVector.x + dz * rightVector.z;
            maxForwardArm = Math.max(maxForwardArm, Math.abs(forwardArm[i]));
            maxRightArm = Math.max(maxRightArm, Math.abs(rightArm[i]));
        }

        for (int i = 0; i < propellerCount; i++) {
            // Distribute the pitch/roll effort across props by their moment arm, normalised by the layout's span on each
            // axis so the outermost prop reaches full authority regardless of craft size. pitchEffort>0 pitches
            // nose-down: front props (forwardArm>0) get a negative demand (push down), rear props positive (push up).
            double pitchTerm = maxForwardArm > COMMAND_EPSILON ? pitchEffort * (forwardArm[i] / maxForwardArm) : 0.0d;
            double rollTerm = maxRightArm > COMMAND_EPSILON ? rollEffort * (rightArm[i] / maxRightArm) : 0.0d;
            double controlSignal = Mth.clamp(-(pitchTerm + rollTerm), -1.0d, 1.0d);
            propellers.get(i).setCoreControl(worldPosition, controlSignal, yawEffort, throttle, commandedRpm, stabilizationEnabled);
        }

        // Auto-connected tilting bearings: core throttle is a COLLECTIVE multiplier (helicopter-collective), AND the
        // pitch/roll effort is distributed across them by moment arm — a thrust differential, exactly like the props —
        // so the flight controls steer a bearing-lift craft too. (Attitude authority needs bearings spread out from
        // their centroid, just like props; a single central bearing can only give collective lift.) Their own redstone
        // tilt keeps steering the thrust vector. Yaw stays with the props' reaction-torque differential.
        int bearingCount = bearings.size();
        if (bearingCount > 0) {
            double bearingCentroidX = 0.0d;
            double bearingCentroidZ = 0.0d;
            for (TiltingPropellerBearingBlockEntity bearing : bearings) {
                bearingCentroidX += bearing.getBlockPos().getX();
                bearingCentroidZ += bearing.getBlockPos().getZ();
            }
            bearingCentroidX /= bearingCount;
            bearingCentroidZ /= bearingCount;

            double[] bearingForwardArm = new double[bearingCount];
            double[] bearingRightArm = new double[bearingCount];
            double bearingMaxForwardArm = 0.0d;
            double bearingMaxRightArm = 0.0d;
            for (int i = 0; i < bearingCount; i++) {
                BlockPos bearingPos = bearings.get(i).getBlockPos();
                double dx = bearingPos.getX() - bearingCentroidX;
                double dz = bearingPos.getZ() - bearingCentroidZ;
                bearingForwardArm[i] = dx * forwardVector.x + dz * forwardVector.z;
                bearingRightArm[i] = dx * rightVector.x + dz * rightVector.z;
                bearingMaxForwardArm = Math.max(bearingMaxForwardArm, Math.abs(bearingForwardArm[i]));
                bearingMaxRightArm = Math.max(bearingMaxRightArm, Math.abs(bearingRightArm[i]));
            }
            for (int i = 0; i < bearingCount; i++) {
                double pitchTerm = bearingMaxForwardArm > COMMAND_EPSILON
                        ? pitchEffort * (bearingForwardArm[i] / bearingMaxForwardArm) : 0.0d;
                double rollTerm = bearingMaxRightArm > COMMAND_EPSILON
                        ? rollEffort * (bearingRightArm[i] / bearingMaxRightArm) : 0.0d;
                double controlSignal = Mth.clamp(-(pitchTerm + rollTerm), -1.0d, 1.0d);
                bearings.get(i).setCoreControl(worldPosition, controlSignal, bearingYawEffort, throttle);
            }
        }

        // Actual thrust for the HUD/sound: average of what the props really applied last physics tick (0 when
        // stalled/overstressed, altitude-hold trim, airflow fade at speed). Quantised to whole percent for sync.
        double effectiveSum = 0.0d;
        for (DroneworksAndesitePropellerBlockEntity propeller : propellers) {
            effectiveSum += propeller.getAppliedThrustFraction();
        }
        int effectiveSignal = propellerCount > 0
                ? (int) Math.round(effectiveSum / propellerCount * 100.0d)
                : 0;
        if (effectiveSignal != effectiveThrustSignal) {
            effectiveThrustSignal = effectiveSignal;
            setChanged();
            sendData();
        }
    }

    @Override
    public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        // The core itself no longer writes any attitude control onto the body — all attitude authority is actuated by
        // the propellers (thrust differential for pitch/roll, reaction-torque differential for yaw). This tick only
        // applies aerodynamic body drag and MEASURES body rates + attitude for the control loops in applyControls.
        if (!controllingDrone || timeStep <= 0.0d) {
            return;
        }

        // Quadratic drag: dv = -v*|v|*DRAG*dt. Replaces the old hard speed clamp with a physical envelope (natural
        // terminal velocity for dives; powered top speed comes from the props' wash model).
        Vector3d linearVelocity = handle.getLinearVelocity(new Vector3d());
        double speed = linearVelocity.length();
        if (speed > 1.0e-6d) {
            Vector3d dragDelta = new Vector3d(linearVelocity).mul(-DRAG_COEFFICIENT * speed * timeStep);
            handle.addLinearAndAngularVelocity(dragDelta, new Vector3d());
        }

        Vector3d angularVelocity = handle.getAngularVelocity(new Vector3d());
        Vector3d bodyUp = subLevel.logicalPose().transformNormal(LOCAL_UP, new Vector3d());
        if (bodyUp.lengthSquared() < 1.0e-12d) {
            bodyUp.set(0.0d, 1.0d, 0.0d);
        } else {
            bodyUp.normalize();
        }

        if (localForward.lengthSquared() > 1.0e-9d && localRight.lengthSquared() > 1.0e-9d) {
            Vector3d bodyForward = subLevel.logicalPose().transformNormal(localForward, new Vector3d());
            Vector3d bodyRight = subLevel.logicalPose().transformNormal(localRight, new Vector3d());
            bodyPitchRate = -angularVelocity.dot(bodyRight);
            bodyRollRate = angularVelocity.dot(bodyForward);
            bodyYawRate = angularVelocity.dot(bodyUp);

            // Attitude angles for ANGLE mode: how far body-up has tipped toward the craft's horizontal forward/right.
            // atan2 against bodyUp.y keeps the full +-180 range, so an inverted craft reads ~180 degrees of error and
            // the angle loop drives a strong recovery instead of thinking it is level (asin would fold at 90).
            Vector3d forwardHorizontal = new Vector3d(bodyForward.x, 0.0d, bodyForward.z);
            Vector3d rightHorizontal = new Vector3d(bodyRight.x, 0.0d, bodyRight.z);
            if (forwardHorizontal.lengthSquared() > 1.0e-6d && rightHorizontal.lengthSquared() > 1.0e-6d) {
                forwardHorizontal.normalize();
                rightHorizontal.normalize();
                bodyPitchAngle = Math.atan2(bodyUp.dot(forwardHorizontal), bodyUp.y);
                bodyRollAngle = Math.atan2(bodyUp.dot(rightHorizontal), bodyUp.y);
            }

            // Heading hold: only PILOT yaw input drops the lock (a new heading is intentional). A steep attitude
            // merely SUSPENDS it — the error math reads phantom values past ~60 degrees of tilt, so we stop steering
            // and just damp the yaw rate, but the target itself SURVIVES the maneuver: once back near upright the
            // craft steers to its pre-maneuver heading, like a real flight controller holding its yaw setpoint
            // through a flip. The atan2 error is inherently wrap-safe (always the short way, never a full unwind).
            if (Math.abs(yawCommand) > COMMAND_EPSILON) {
                yawHeadingTarget = null;
                headingErrorValid = false;
            } else if (bodyUp.y < YAW_HEADING_HOLD_MIN_UP) {
                headingErrorValid = false; // suspended, not dropped: keep the target through the maneuver
            } else {
                Vector3d forwardPerp = new Vector3d(bodyForward)
                        .sub(new Vector3d(bodyUp).mul(bodyForward.dot(bodyUp)));
                if (forwardPerp.lengthSquared() > 1.0e-9d) {
                    forwardPerp.normalize();
                    if (yawHeadingTarget == null) {
                        yawHeadingTarget = new Vector3d(forwardPerp);
                    }
                    // The target was captured against an older bodyUp; re-project it off the current up axis before
                    // measuring. If the old heading is degenerate against the new attitude, re-capture instead of
                    // steering toward noise.
                    Vector3d targetPerp = new Vector3d(yawHeadingTarget)
                            .sub(new Vector3d(bodyUp).mul(yawHeadingTarget.dot(bodyUp)));
                    if (targetPerp.lengthSquared() > 1.0e-6d) {
                        targetPerp.normalize();
                        headingError = Math.atan2(
                                new Vector3d(forwardPerp).cross(targetPerp).dot(bodyUp),
                                forwardPerp.dot(targetPerp));
                        headingErrorValid = true;
                    } else {
                        yawHeadingTarget = new Vector3d(forwardPerp);
                        headingErrorValid = false;
                    }
                }
            }
        }
    }

    private int readSignal(Direction side) {
        BlockPos sourcePos = worldPosition.relative(side);
        Direction sourceFaceTowardCore = side.getOpposite();
        int signalTowardCore = Math.max(
                level.getSignal(sourcePos, sourceFaceTowardCore),
                level.getDirectSignal(sourcePos, sourceFaceTowardCore)
        );
        int signalFromCoreSide = Math.max(
                level.getSignal(sourcePos, side),
                level.getDirectSignal(sourcePos, side)
        );
        return Mth.clamp(Math.max(signalTowardCore, signalFromCoreSide), 0, SIGNAL_RANGE);
    }

    private static Vector3d directionVector(Direction direction) {
        return new Vector3d(direction.getStepX(), direction.getStepY(), direction.getStepZ());
    }

    /** Top-face (throttle) redstone signal, synced to the client for the flight HUD. */
    public int getTopRedstoneSignal() {
        return topRedstoneSignal;
    }

    /** Collective commanded blade RPM from the throttle redstone — client-computable from the synced top signal. */
    public double getCommandedRpm() {
        return topRedstoneSignal == 0 ? 0.0d : Math.min(topRedstoneSignal * RPM_PER_SIGNAL, MAX_RPM);
    }

    /** ACTUAL average thrust 0-100 percent (0 when props are stalled/overstressed), synced for the HUD and sound. */
    public int getEffectiveThrustSignal() {
        return effectiveThrustSignal;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putInt("TopRedstone", topRedstoneSignal);
        tag.putInt("EffectiveThrust", effectiveThrustSignal);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        topRedstoneSignal = tag.getInt("TopRedstone");
        effectiveThrustSignal = tag.getInt("EffectiveThrust");
    }
}
