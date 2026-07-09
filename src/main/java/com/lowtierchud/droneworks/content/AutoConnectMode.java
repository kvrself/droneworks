package com.lowtierchud.droneworks.content;

import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.INamedIconOptions;
import com.simibubi.create.foundation.gui.AllIcons;

/**
 * Shared Create scroll option: whether this thrust block automatically links to the Drone Core on its sub-level.
 * First constant (CONNECT) is the default (Create scroll options default to value 0 / the first entry), so
 * auto-connect defaults to YES; IGNORE keeps the block standalone (redstone-controlled) even with a core present.
 */
public enum AutoConnectMode implements INamedIconOptions {
    CONNECT(AllIcons.I_CONFIRM, "droneworks.auto_connect.connect"),
    IGNORE(AllIcons.I_DISABLE, "droneworks.auto_connect.ignore");

    private final AllIcons icon;
    private final String translationKey;

    AutoConnectMode(AllIcons icon, String translationKey) {
        this.icon = icon;
        this.translationKey = translationKey;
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
