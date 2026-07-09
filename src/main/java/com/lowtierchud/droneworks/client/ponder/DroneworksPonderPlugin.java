package com.lowtierchud.droneworks.client.ponder; // Client-only Ponder wiring for Droneworks.

import com.simibubi.create.foundation.ponder.CreatePonderPlugin; // Create's PonderPlugin base (adds shared text / level fixups).
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper; // Receives our scene registrations.
import net.minecraft.resources.ResourceLocation; // The key type the helper hands us.

/**
 * Registers Droneworks' Ponder scenes. Extending {@link CreatePonderPlugin} (rather than implementing
 * {@code PonderPlugin} directly) matches the Aeronautics/Simulated addons and pulls in Create's shared
 * ponder text. Instantiated and handed to {@code PonderIndex.addPlugin(...)} from client setup.
 */
public class DroneworksPonderPlugin extends CreatePonderPlugin { // Our plugin entry point.

    @Override
    public String getModId() { // Namespaces the scenes/structures under droneworks.
        return "droneworks"; // Must match the mod id.
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) { // Where scenes bind to blocks.
        DroneworksPonderScenes.register(helper); // Delegate to the scene registrar.
    }
}
