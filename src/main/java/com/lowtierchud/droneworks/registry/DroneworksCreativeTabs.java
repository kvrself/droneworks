package com.lowtierchud.droneworks.registry; // Puts creative-tab registration code in the Droneworks registry namespace.

import com.lowtierchud.droneworks.Droneworks; // Imports the mod id constant.
import net.minecraft.core.registries.Registries; // Imports vanilla registry identifiers.
import net.minecraft.network.chat.Component; // Imports translatable text components for the tab title.
import net.minecraft.world.item.CreativeModeTab; // Imports the creative inventory tab type.
import net.minecraft.world.item.ItemStack; // Imports item stacks used for tab icons.
import net.neoforged.neoforge.registries.DeferredHolder; // Imports NeoForge's safe holder for registered objects.
import net.neoforged.neoforge.registries.DeferredRegister; // Imports NeoForge's deferred registry helper.

public final class DroneworksCreativeTabs { // Defines all creative mode tabs for this mod.
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS = // Creates a deferred register for creative tabs.
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Droneworks.MOD_ID); // Targets Minecraft's creative tab registry under this mod id.

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> DRONEWORKS = CREATIVE_TABS.register( // Registers the custom Droneworks tab.
            "droneworks", // Gives the tab the registry name droneworks:droneworks.
            () -> CreativeModeTab.builder() // Starts building the tab definition.
                    .title(Component.translatable("itemGroup.droneworks")) // Uses a language key for the tab's visible name.
                    .icon(() -> new ItemStack(DroneworksBlocks.DRONE_REMOTE_CONTROL.get())) // Uses the Drone Remote Control item as the tab icon.
                    .displayItems((parameters, output) -> { // Adds every Droneworks item to the tab contents.
                        output.accept(DroneworksBlocks.DRONE_CORE_ITEM.get()); // Adds the Drone Core block item.
                        output.accept(DroneworksBlocks.DRONE_CONTROLS_ITEM.get()); // Adds the Drone Controls block item.
                        output.accept(DroneworksBlocks.DRONE_PROPELLER_ITEM.get()); // Adds the Drone Propeller block item.
                        output.accept(DroneworksBlocks.TILTING_PROPELLER_BEARING_ITEM.get());
                        output.accept(DroneworksBlocks.FLAP_BEARING_ITEM.get());// Adds the Tilting Propeller Bearing block item.
                        output.accept(DroneworksBlocks.COMMANDER_SEAT_ITEM.get()); // Adds the Commander Seat block item.
                        output.accept(DroneworksBlocks.DRONE_CAMERA_ITEM.get()); // Adds the Drone Camera block item.
                        output.accept(DroneworksBlocks.DRONE_BLADE_ITEM.get()); // Adds the Drone Blade block item.
                        output.accept(DroneworksBlocks.DRONE_HUB_ITEM.get()); // Adds the Drone Hub block item.
                        output.accept(DroneworksBlocks.DRONE_REMOTE_CONTROL.get()); // Adds the Drone Remote Control item.
                    }) // Finishes the tab item list callback.
                    .build() // Builds the creative tab object.
    ); // Ends custom tab registration.

    private DroneworksCreativeTabs() { // Prevents anyone from creating this registry utility class.
    } // Ends the private constructor.
} // Ends the creative tab registry class.
