package com.lowtierchud.droneworks.registry; // Puts block-entity registration code in the Droneworks registry namespace.

import com.lowtierchud.droneworks.Droneworks; // Imports the mod id constant.
import com.lowtierchud.droneworks.content.DroneControlsBlockEntity; // Imports the block entity that reads pilot pitch/roll/yaw input.
import com.lowtierchud.droneworks.content.DroneCoreBlockEntity; // Imports the block entity that owns and mixes the drone's propellers.
import com.lowtierchud.droneworks.content.DroneworksAndesitePropellerBlockEntity; // Imports the custom propeller block entity class.
import net.minecraft.core.registries.Registries; // Imports vanilla registry identifiers.
import net.minecraft.world.level.block.entity.BlockEntityType; // Imports the type object Minecraft uses for block entities.
import net.neoforged.neoforge.registries.DeferredHolder; // Imports NeoForge's safe holder for registered objects.
import net.neoforged.neoforge.registries.DeferredRegister; // Imports NeoForge's deferred registry helper.

public final class DroneworksBlockEntities { // Defines all block entity registrations for the mod.
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = // Creates the block entity registry list.
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Droneworks.MOD_ID); // Targets Minecraft's block entity registry under this mod id.

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DroneworksAndesitePropellerBlockEntity>> DRONE_PROPELLER = // Stores the registered type for Drone Propeller data.
            BLOCK_ENTITIES.register("drone_propeller", () -> BlockEntityType.Builder.of( // Registers droneworks:drone_propeller as a block entity type.
                    DroneworksAndesitePropellerBlockEntity::new, // Tells Minecraft how to create the block entity instance.
                    DroneworksBlocks.DRONE_PROPELLER.get() // Tells Minecraft which block is allowed to use this block entity.
            ).build(null)); // Builds the block entity type; null is standard when no data fixer is supplied.

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DroneCoreBlockEntity>> DRONE_CORE = // Stores the registered type for Drone Core data.
            BLOCK_ENTITIES.register("drone_core", () -> BlockEntityType.Builder.of( // Registers droneworks:drone_core as a block entity type.
                    DroneCoreBlockEntity::new, // Tells Minecraft how to create the block entity instance.
                    DroneworksBlocks.DRONE_CORE.get() // Tells Minecraft which block is allowed to use this block entity.
            ).build(null)); // Builds the block entity type; null is standard when no data fixer is supplied.

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DroneControlsBlockEntity>> DRONE_CONTROLS = // Stores the registered type for Drone Controls data.
            BLOCK_ENTITIES.register("drone_controls", () -> BlockEntityType.Builder.of( // Registers droneworks:drone_controls as a block entity type.
                    DroneControlsBlockEntity::new, // Tells Minecraft how to create the block entity instance.
                    DroneworksBlocks.DRONE_CONTROLS.get() // Tells Minecraft which block is allowed to use this block entity.
            ).build(null)); // Builds the block entity type; null is standard when no data fixer is supplied.

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.lowtierchud.droneworks.content.TiltingPropellerBearingBlockEntity>> TILTING_PROPELLER_BEARING = // Stores the registered type for the vectoring bearing.
            BLOCK_ENTITIES.register("tilting_propeller_bearing", () -> BlockEntityType.Builder.of( // Registers droneworks:tilting_propeller_bearing as a block entity type.
                    com.lowtierchud.droneworks.content.TiltingPropellerBearingBlockEntity::new, // Tells Minecraft how to create the block entity instance.
                    DroneworksBlocks.TILTING_PROPELLER_BEARING.get() // Tells Minecraft which block is allowed to use this block entity.
            ).build(null)); // Builds the block entity type; null is standard when no data fixer is supplied.

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.lowtierchud.droneworks.content.FlapBearingBlockEntity>> FLAP_BEARING =
            BLOCK_ENTITIES.register("flap_bearing", () -> BlockEntityType.Builder.of(
                    com.lowtierchud.droneworks.content.FlapBearingBlockEntity::new,
                    DroneworksBlocks.FLAP_BEARING.get()
            ).build(null));
    private DroneworksBlockEntities() {// Prevents anyone from creating this registry utility class.
    } // Ends the private constructor.
} // Ends the block entity registry class.
