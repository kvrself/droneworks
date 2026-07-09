package com.lowtierchud.droneworks; // Puts this main mod class in the Droneworks Java namespace.

import com.lowtierchud.droneworks.registry.DroneworksBlockEntities; // Imports the list of custom block entities.
import com.lowtierchud.droneworks.registry.DroneworksBlocks; // Imports the list of custom blocks and block items.
import com.lowtierchud.droneworks.registry.DroneworksCreativeTabs; // Imports the list of custom creative tabs.
import com.lowtierchud.droneworks.registry.DroneworksSounds; // Imports the list of custom sound events.
import com.mojang.logging.LogUtils; // Imports Minecraft's standard logger helper.
import net.neoforged.bus.api.IEventBus; // Imports NeoForge's mod event bus type.
import net.neoforged.fml.ModContainer; // Imports the object NeoForge gives to this mod for mod-level setup.
import net.neoforged.fml.common.Mod; // Imports the annotation that marks this class as the mod entrypoint.
import net.neoforged.fml.config.ModConfig; // Imports the config type enum used when registering configs.
import org.slf4j.Logger; // Imports the logger interface used for console messages.

@Mod(Droneworks.MOD_ID) // Tells NeoForge to load this class for the mod id stored below.
public final class Droneworks { // Defines the main class NeoForge constructs when the mod loads.
    public static final String MOD_ID = "droneworks"; // Stores the mod id used in registries and resource paths.
    private static final Logger LOGGER = LogUtils.getLogger(); // Creates a logger for startup/debug messages.

    public Droneworks(IEventBus modEventBus, ModContainer modContainer) { // Runs once while NeoForge is loading the mod.
        LOGGER.info("Loading Droneworks, an Aeronautics addon."); // Prints a startup message to the game log.

        DroneworksBlocks.BLOCKS.register(modEventBus); // Registers all custom block definitions with NeoForge.
        DroneworksBlocks.ITEMS.register(modEventBus); // Registers all custom item definitions with NeoForge.
        DroneworksBlockEntities.BLOCK_ENTITIES.register(modEventBus); // Registers block entities that store per-block data.
        DroneworksCreativeTabs.CREATIVE_TABS.register(modEventBus); // Registers the custom Droneworks creative inventory tab.
        DroneworksSounds.SOUND_EVENTS.register(modEventBus); // Registers the propeller sound event.

        modContainer.registerConfig(ModConfig.Type.COMMON, DroneworksConfig.SPEC); // Registers the flight tuning config (input dead zones).

        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
            com.lowtierchud.droneworks.client.DroneworksPartialModels.init(); // Creates the propeller blade partial models before baking (client only; the guard keeps the class off the server).
        }

        modEventBus.addListener(this::onCommonSetup); // Hooks the common setup method into NeoForge's load sequence.
    } // Ends the mod constructor.

    private void onCommonSetup(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) { // Handles shared client/server setup.
        LOGGER.debug("Droneworks common setup complete."); // Prints a debug message once common setup finishes.
    } // Ends the common setup handler.

} // Ends the main mod class.
