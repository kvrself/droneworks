package com.lowtierchud.droneworks.registry;

import com.lowtierchud.droneworks.Droneworks;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class DroneworksSounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(Registries.SOUND_EVENT, Droneworks.MOD_ID);

    // Looping propeller sound; its volume/pitch are driven by thrust on the client (see PropellerSoundInstance).
    public static final DeferredHolder<SoundEvent, SoundEvent> PROPELLER = SOUND_EVENTS.register("propeller",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(Droneworks.MOD_ID, "propeller")));

    private DroneworksSounds() {
    }
}
