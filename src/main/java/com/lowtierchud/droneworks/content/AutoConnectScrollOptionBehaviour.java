package com.lowtierchud.droneworks.content;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BehaviourType;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The auto-connect scroll menu as its OWN behaviour type. SmartBlockEntity keys behaviours by
 * {@link BehaviourType}, and all plain scroll behaviours share {@code ScrollValueBehaviour.TYPE} — adding this as a
 * second plain ScrollOptionBehaviour silently REPLACED the block's first scroll menu in the map (the spin-direction
 * option vanished, user-reported). A distinct type keeps both in the map, and a distinct NBT key ("AutoConnect")
 * keeps it from fighting the other menu over the shared "ScrollValue" tag. Interaction routing is unaffected: Create
 * finds value boxes by iterating all behaviours and hit-testing their slots.
 */
public class AutoConnectScrollOptionBehaviour extends ScrollOptionBehaviour<AutoConnectMode> {
    public static final BehaviourType<AutoConnectScrollOptionBehaviour> TYPE = new BehaviourType<>("droneworks_auto_connect");
    private static final String NBT_KEY = "AutoConnect";

    public AutoConnectScrollOptionBehaviour(SmartBlockEntity blockEntity, ValueBoxTransform slot) {
        super(AutoConnectMode.class, Component.translatable("droneworks.auto_connect"), blockEntity, slot);
    }

    @Override
    public BehaviourType<?> getType() {
        return TYPE;
    }

    /**
     * MUST differ from the other scroll menu's id: Create's ValueSettingsPacket routes to the behaviour whose
     * {@code netId()} matches, and the default is 0 for everyone — with two menus both at 0, every edit landed on the
     * first one (clicking Drone Network changed the spin direction, user-reported).
     */
    @Override
    public int netId() {
        return 1;
    }

    @Override
    public void write(CompoundTag nbt, HolderLookup.Provider registries, boolean clientPacket) {
        nbt.putInt(NBT_KEY, value);
    }

    @Override
    public void read(CompoundTag nbt, HolderLookup.Provider registries, boolean clientPacket) {
        value = nbt.contains(NBT_KEY) ? nbt.getInt(NBT_KEY) : 0;
    }
}
