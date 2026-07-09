package com.lowtierchud.droneworks.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

public final class DroneworksKeyMappings {
    public static final String CATEGORY = "key.categories.droneworks";

    // Held (not toggled) to free-look while seated in a commander seat; released returns to the locked follow camera.
    public static final KeyMapping COMMANDER_FREELOOK = new KeyMapping(
            "key.droneworks.commander_freelook",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C,
            CATEGORY
    );

    private DroneworksKeyMappings() {
    }
}
