package com.lowtierchud.droneworks.content;

import com.lowtierchud.droneworks.DroneworksConfig;
import com.lowtierchud.droneworks.registry.DroneworksBlockEntities;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;

public class DroneControlsBlockEntity extends SmartBlockEntity {
    private static final int SIGNAL_RANGE = 15;
    private ScrollValueBehaviour stabilityOption;

    public DroneControlsBlockEntity(BlockPos pos, BlockState state) {
        super(DroneworksBlockEntities.DRONE_CONTROLS.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        // Scroll menu: ANGLE-mode (self-leveling) strength, 0% (soft baseline) .. 100% (2x — locked-in leveler).
        stabilityOption = new ScrollValueBehaviour(
                Component.translatable("droneworks.controls.stability"), this, new CenteredSideValueBoxTransform())
                .between(0, 100)
                .withFormatter(value -> value + "%");
        behaviours.add(stabilityOption);
    }

    /** ANGLE-mode strength, 0-100 (0 = baseline stabilization, 100 = 2x gains and leveling-rate cap). */
    public int getStabilityPercent() {
        return stabilityOption != null ? stabilityOption.getValue() : 0;
    }

    /**
     * Pilot command sampled directly from the surrounding redstone, expressed in the controller's facing frame.
     * pitch/roll/yaw are signed fractions in [-1, 1].
     *
     * <p>Face layout (matches the block texture; block-relative, so "front" is the FACING side):
     * front = roll right, back = roll left; right = pitch forward, left = pitch back;
     * top = yaw right, bottom = yaw left.
     */
    public record ControlInput(double pitch, double roll, double yaw, Direction facing) {
    }

    public ControlInput sample() {
        if (level == null) {
            return new ControlInput(0.0d, 0.0d, 0.0d, getBlockState().getValue(DroneControlsBlock.FACING));
        }

        Direction facing = getBlockState().getValue(DroneControlsBlock.FACING);
        Direction back = facing.getOpposite();
        Direction right = facing.getClockWise();
        Direction left = facing.getCounterClockWise();

        int pitchDeadzone = DroneworksConfig.PITCH_DEADZONE.get();
        int rollDeadzone = DroneworksConfig.ROLL_DEADZONE.get();
        int yawDeadzone = DroneworksConfig.YAW_DEADZONE.get();

        // Sign conventions downstream: pitch > 0 = nose-down/forward, roll > 0 = roll right (both flight-verified).
        // Yaw > 0 drives a CCW (left) turn through the reaction chain, so top = yaw RIGHT reads as DOWN - UP; if yaw
        // comes out mirrored in game, swap the UP/DOWN terms.
        double roll = axisInput(readSignal(facing), rollDeadzone) - axisInput(readSignal(back), rollDeadzone);
        double pitch = axisInput(readSignal(right), pitchDeadzone) - axisInput(readSignal(left), pitchDeadzone);
        double yaw = axisInput(readSignal(Direction.DOWN), yawDeadzone) - axisInput(readSignal(Direction.UP), yawDeadzone);
        return new ControlInput(pitch, roll, yaw, facing);
    }

    // Dead zone as a rescaled range, not a hard cut: below the dead zone -> 0; AT the dead zone the output is the
    // smallest step (the same lowest angle redstone-1 gave with no dead zone), then it ramps linearly to full (1.0)
    // at signal 15. So the dead zone becomes the "new zero" while the top of the range is preserved.
    private static double axisInput(int signal, int deadzone) {
        if (signal <= 0 || signal < deadzone) {
            return 0.0d;
        }
        if (deadzone >= SIGNAL_RANGE) {
            return 1.0d; // only a full signal passes
        }
        double minOutput = 1.0d / SIGNAL_RANGE;
        return minOutput + (signal - deadzone) / (double) (SIGNAL_RANGE - deadzone) * (1.0d - minOutput);
    }

    // Mirror of the Drone Core's strict per-face read: no broad neighbor fallback, so one face's signal
    // never bleeds into another control axis.
    private int readSignal(Direction side) {
        BlockPos sourcePos = worldPosition.relative(side);
        Direction sourceFaceTowardControls = side.getOpposite();
        int signalTowardControls = Math.max(
                level.getSignal(sourcePos, sourceFaceTowardControls),
                level.getDirectSignal(sourcePos, sourceFaceTowardControls)
        );
        int signalFromControlsSide = Math.max(
                level.getSignal(sourcePos, side),
                level.getDirectSignal(sourcePos, side)
        );
        return Mth.clamp(Math.max(signalTowardControls, signalFromControlsSide), 0, SIGNAL_RANGE);
    }
}
