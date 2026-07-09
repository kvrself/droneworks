package com.lowtierchud.droneworks.client.ponder; // Client-only Ponder wiring for Droneworks.

import com.lowtierchud.droneworks.client.ponder.scenes.FlapBearingScenes; // The flap bearing storyboard(s).
import com.lowtierchud.droneworks.registry.DroneworksBlocks; // Block holders to bind scenes to.
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper; // Scene registration API.
import net.minecraft.core.registries.BuiltInRegistries; // Used to key the helper by block id.
import net.minecraft.resources.ResourceLocation; // Default key type.
import net.minecraft.world.level.block.Block; // Re-keyed component type.

/**
 * Binds each block to its Ponder storyboard(s). The helper arrives keyed by {@link ResourceLocation};
 * since Droneworks registers with {@code DeferredRegister} (not Registrate) we re-key it by {@link Block}
 * so we can pass block instances straight to {@code forComponents}.
 *
 * The string passed to {@code addStoryBoard} is both the scene id and the structure path:
 * {@code "flap_bearing/intro"} -> {@code assets/droneworks/ponder/flap_bearing/intro.nbt}.
 */
public final class DroneworksPonderScenes { // Scene registrar.

    private DroneworksPonderScenes() { // Utility class, no instances.
    }

    public static void register(PonderSceneRegistrationHelper<ResourceLocation> registry) { // Called by the plugin.
        PonderSceneRegistrationHelper<Block> helper =
                registry.withKeyFunction(block -> BuiltInRegistries.BLOCK.getKey(block)); // Key scenes by block id.

        helper.forComponents(DroneworksBlocks.FLAP_BEARING.get()) // The flap bearing's Ponder entry.
                .addStoryBoard("flap_bearing/intro", FlapBearingScenes::intro); // Plays assets/droneworks/ponder/flap_bearing/intro.nbt.
    }
}
