package com.lowtierchud.droneworks; // Mod root namespace.

import net.neoforged.neoforge.common.ModConfigSpec; // NeoForge's TOML-backed config spec builder.

/**
 * Flight tuning config. For now it only holds per-axis redstone dead zones for the Drone Controls inputs:
 * a face whose signal is below the axis dead zone contributes nothing to that axis command.
 */
public final class DroneworksConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.IntValue PITCH_DEADZONE;
    public static final ModConfigSpec.IntValue ROLL_DEADZONE;
    public static final ModConfigSpec.IntValue YAW_DEADZONE;
    public static final ModConfigSpec.DoubleValue REMOTE_RANGE;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Drone Controls input dead zones (redstone signal strength, 0-15).").push("controls");
        PITCH_DEADZONE = builder
                .comment("Pitch (front/back) faces: signals below this are ignored.")
                .defineInRange("pitchDeadzone", 4, 0, 15);
        ROLL_DEADZONE = builder
                .comment("Roll (left/right) faces: signals below this are ignored.")
                .defineInRange("rollDeadzone", 4, 0, 15);
        YAW_DEADZONE = builder
                .comment("Yaw (top/bottom) faces: signals below this are ignored.")
                .defineInRange("yawDeadzone", 4, 0, 15);
        builder.pop();

        builder.comment("Drone Remote Control settings.").push("remote");
        REMOTE_RANGE = builder
                .comment("Maximum distance (blocks) between the operator and the drone before the remote view "
                        + "disconnects. The FPV feed's analog interference ramps up as the drone nears this limit. "
                        + "0 = no restriction (and no interference ramp).")
                .defineInRange("range", 1500.0d, 0.0d, 1.0e7d);
        builder.pop();

        SPEC = builder.build();
    }

    private DroneworksConfig() {
    }
}
