package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.Droneworks;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import net.minecraft.resources.ResourceLocation;

/**
 * Droneworks' own copies of the propeller blade partial models. They are clones of Aeronautics' andesite propeller
 * models re-pointed at {@code droneworks:block/propeller}, so the drone propeller can be reskinned by editing
 * {@code textures/block/propeller.png} without touching regular Aeronautics propellers.
 *
 * <p>{@link #init()} must run during CLIENT mod construction (mirrors Aeronautics' {@code AeroPartialModels.init()})
 * so the partials are created before model baking registers them.
 */
public final class DroneworksPartialModels {
    public static final PartialModel PROPELLER = block("drone_propeller/propeller");
    public static final PartialModel PROPELLER_REVERSED = block("drone_propeller/propeller_reversed");

    private DroneworksPartialModels() {
    }

    private static PartialModel block(String path) {
        return PartialModel.of(ResourceLocation.fromNamespaceAndPath(Droneworks.MOD_ID, "block/" + path));
    }

    /** Forces the static initializers to run (creating the partials) at the right time on the client. */
    public static void init() {
    }
}
