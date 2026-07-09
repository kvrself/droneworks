package com.lowtierchud.droneworks.registry; // Puts block registration code in the Droneworks registry namespace.

import com.lowtierchud.droneworks.Droneworks; // Imports the mod id constant.
import com.lowtierchud.droneworks.content.CommanderSeatBlock; // Imports the pilot seat that drives the follow camera.
import com.lowtierchud.droneworks.content.DroneControlsBlock; // Imports the pilot-input block that sends pitch/roll/yaw to a core.
import com.lowtierchud.droneworks.content.DroneCoreBlock; // Imports the block that reads redstone flight controls.
import com.lowtierchud.droneworks.content.DroneworksAndesitePropellerBlock; // Imports the custom propeller wrapper block.
import net.minecraft.world.item.BlockItem; // Imports the item type that lets a block exist in inventories.
import net.minecraft.world.item.Item; // Imports base item properties.
import net.minecraft.world.level.block.Block; // Imports the base block type.
import net.minecraft.world.level.block.SoundType; // Imports vanilla block sound presets.
import net.minecraft.world.level.block.state.BlockBehaviour; // Imports block property builder types.
import net.minecraft.world.level.material.MapColor; // Imports map color choices for blocks.
import net.neoforged.neoforge.registries.DeferredBlock; // Imports NeoForge's safe holder for registered blocks.
import net.neoforged.neoforge.registries.DeferredItem; // Imports NeoForge's safe holder for registered items.
import net.neoforged.neoforge.registries.DeferredRegister; // Imports NeoForge's deferred registry helper.

public final class DroneworksBlocks { // Defines all block and block-item registrations for the mod.
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Droneworks.MOD_ID); // Creates the block registry list for this mod id.
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Droneworks.MOD_ID); // Creates the item registry list for this mod id.

    public static final DeferredBlock<Block> DRONE_PROPELLER = BLOCKS.register( // Registers the in-world Drone Propeller block.
            "drone_propeller", // Gives the block the registry name droneworks:drone_propeller.
            () -> new DroneworksAndesitePropellerBlock(BlockBehaviour.Properties.of() // Creates the block only when NeoForge asks for it.
                    .mapColor(MapColor.METAL) // Makes maps treat this block as metal-colored.
                    .strength(3.0f, 6.0f) // Sets mining hardness and blast resistance.
                    .requiresCorrectToolForDrops() // Requires a correct tool for the block to drop itself.
                    .sound(SoundType.METAL) // Makes the block use metal placement/breaking sounds.
                    .noOcclusion()) // Matches Aeronautics' partial propeller geometry.
    ); // Ends the block registration.

    public static final DeferredBlock<Block> DRONE_CORE = BLOCKS.register( // Registers the controller block for a drone craft.
            "drone_core", // Gives the block the registry name droneworks:drone_core.
            () -> new DroneCoreBlock(BlockBehaviour.Properties.of() // Creates the controller block only when NeoForge asks for it.
                    .mapColor(MapColor.METAL) // Makes maps treat the controller as metal-colored.
                    .strength(3.0f, 6.0f) // Sets mining hardness and blast resistance.
                    .requiresCorrectToolForDrops() // Requires a correct tool for the block to drop itself.
                    .sound(SoundType.METAL) // Makes the block use metal placement/breaking sounds.
                    .isRedstoneConductor((state, level, pos) -> false)) // Prevents weak redstone power from passing through the core.
    ); // Ends the core block registration.

    public static final DeferredBlock<Block> DRONE_CONTROLS = BLOCKS.register( // Registers the pilot-input controller block.
            "drone_controls", // Gives the block the registry name droneworks:drone_controls.
            () -> new DroneControlsBlock(BlockBehaviour.Properties.of() // Creates the controller block only when NeoForge asks for it.
                    .mapColor(MapColor.METAL) // Makes maps treat the controller as metal-colored.
                    .strength(3.0f, 6.0f) // Sets mining hardness and blast resistance.
                    .requiresCorrectToolForDrops() // Requires a correct tool for the block to drop itself.
                    .sound(SoundType.METAL) // Makes the block use metal placement/breaking sounds.
                    .isRedstoneConductor((state, level, pos) -> false)) // Keeps each face's redstone read independent.
    ); // Ends the controller block registration.

    public static final DeferredBlock<Block> TILTING_PROPELLER_BEARING = BLOCKS.register( // Registers the thrust-vectoring propeller bearing.
            "tilting_propeller_bearing", // Gives the block the registry name droneworks:tilting_propeller_bearing.
            () -> new com.lowtierchud.droneworks.content.TiltingPropellerBearingBlock(BlockBehaviour.Properties.of() // Subclasses the Aeronautics propeller bearing.
                    .mapColor(MapColor.METAL) // Makes maps treat this block as metal-colored.
                    .strength(3.0f, 6.0f) // Sets mining hardness and blast resistance.
                    .requiresCorrectToolForDrops() // Requires a correct tool for the block to drop itself.
                    .sound(SoundType.METAL) // Makes the block use metal placement/breaking sounds.
                    .noOcclusion()) // Matches the bearing's partial geometry.
    ); // Ends the bearing block registration.

    public static final DeferredBlock<Block> FLAP_BEARING = BLOCKS.register( // Registers the all-in-one flap bearing block.
            "flap_bearing", // Gives the block the registry name droneworks:flap_bearing.
            () -> new com.lowtierchud.droneworks.content.FlapBearingBlock(BlockBehaviour.Properties.of() // Combines clutch+gearshift+torsion spring+bearing.
                    .mapColor(MapColor.METAL) // Makes maps treat this block as metal-colored.
                    .strength(3.0f, 6.0f) // Sets mining hardness and blast resistance.
                    .requiresCorrectToolForDrops() // Requires a correct tool for the block to drop itself.
                    .sound(SoundType.METAL) // Makes the block use metal placement/breaking sounds.
                    .noOcclusion()) // Bearing geometry is partial.
    ); // Ends the flap bearing block registration.

    public static final DeferredBlock<Block> COMMANDER_SEAT = BLOCKS.register( // Registers the pilot/commander seat block.
            "commander_seat", // Gives the block the registry name droneworks:commander_seat.
            () -> new CommanderSeatBlock(BlockBehaviour.Properties.of() // Reuses Create's seat behaviour via our subclass.
                    .mapColor(MapColor.COLOR_GRAY) // Makes maps treat the seat as gray.
                    .strength(0.5f) // Soft like wool/seats.
                    .sound(SoundType.WOOL) // Cloth seat sound.
                    .noOcclusion()) // Seat geometry is partial.
    ); // Ends the commander seat block registration.

    public static final DeferredBlock<Block> DRONE_CAMERA = BLOCKS.register( // Registers the side-mounted drone camera block.
            "drone_camera", // Gives the block the registry name droneworks:drone_camera.
            () -> new com.lowtierchud.droneworks.content.DroneCameraBlock(BlockBehaviour.Properties.of() // Small FPV camera.
                    .mapColor(MapColor.METAL) // Makes maps treat this block as metal-colored.
                    .strength(1.5f, 3.0f) // Sets mining hardness and blast resistance.
                    .requiresCorrectToolForDrops() // Requires a correct tool for the block to drop itself.
                    .sound(SoundType.METAL) // Makes the block use metal placement/breaking sounds.
                    .noOcclusion()) // Small partial geometry.
    ); // Ends the drone camera block registration.

    public static final DeferredBlock<Block> DRONE_BLADE = BLOCKS.register( // Registers the propeller-blade block (Create sail replica).
            "drone_blade", // Gives the block the registry name droneworks:drone_blade.
            () -> new com.lowtierchud.droneworks.content.DroneBladeBlock(BlockBehaviour.Properties.of() // Behaves like a windmill sail.
                    .mapColor(MapColor.COLOR_BLACK) // Makes maps treat this block as black.
                    .strength(0.5f) // Same soft strength as Create's sail.
                    .sound(SoundType.SCAFFOLDING) // Light frame-like sound, matching the sail.
                    .noOcclusion()) // Slim blade geometry is partial.
    ); // Ends the drone blade block registration.

    public static final DeferredBlock<Block> DRONE_HUB = BLOCKS.register( // Registers the decorative rotor-hub block.
            "drone_hub", // Gives the block the registry name droneworks:drone_hub.
            () -> new com.lowtierchud.droneworks.content.DroneHubBlock(BlockBehaviour.Properties.of() // Custom 3D decorative shape.
                    .mapColor(MapColor.COLOR_BLACK) // Makes maps treat this block as black.
                    .strength(1.5f, 3.0f) // Sets mining hardness and blast resistance.
                    .sound(SoundType.METAL) // Metal placement/breaking sounds.
                    .noOcclusion()) // Non-full custom geometry.
    ); // Ends the drone hub block registration.

    public static final DeferredItem<BlockItem> DRONE_PROPELLER_ITEM = ITEMS.register( // Registers the inventory item for the Drone Propeller block.
            "drone_propeller", // Gives the item the same registry name as the block.
            () -> new BlockItem(DRONE_PROPELLER.get(), new Item.Properties()) // Creates an item that places the registered propeller block.
    ); // Ends the propeller item registration.

    public static final DeferredItem<BlockItem> DRONE_CORE_ITEM = ITEMS.register( // Registers the inventory item for the Drone Core block.
            "drone_core", // Gives the item the same registry name as the block.
            () -> new BlockItem(DRONE_CORE.get(), new Item.Properties()) // Creates an item that places the registered core block.
    ); // Ends the core item registration.

    public static final DeferredItem<BlockItem> DRONE_CONTROLS_ITEM = ITEMS.register( // Registers the inventory item for the Drone Controls block.
            "drone_controls", // Gives the item the same registry name as the block.
            () -> new BlockItem(DRONE_CONTROLS.get(), new Item.Properties()) // Creates an item that places the registered controller block.
    ); // Ends the controller item registration.

    public static final DeferredItem<BlockItem> TILTING_PROPELLER_BEARING_ITEM = ITEMS.register( // Registers the inventory item for the Tilting Propeller Bearing.
            "tilting_propeller_bearing", // Gives the item the same registry name as the block.
            () -> new BlockItem(TILTING_PROPELLER_BEARING.get(), new Item.Properties()) // Creates an item that places the registered bearing block.
    ); // Ends the bearing item registration.

    public static final DeferredItem<BlockItem> FLAP_BEARING_ITEM = ITEMS.register( // Registers the inventory item for the Flap Bearing block.
            "flap_bearing", // Gives the item the same registry name as the block.
            () -> new BlockItem(FLAP_BEARING.get(), new Item.Properties()) // Creates an item that places the registered flap bearing block.
    ); // Ends the flap bearing item registration.

    public static final DeferredItem<BlockItem> COMMANDER_SEAT_ITEM = ITEMS.register( // Registers the inventory item for the Commander Seat block.
            "commander_seat", // Gives the item the same registry name as the block.
            () -> new BlockItem(COMMANDER_SEAT.get(), new Item.Properties()) // Creates an item that places the registered seat block.
    ); // Ends the commander seat item registration.

    public static final DeferredItem<BlockItem> DRONE_CAMERA_ITEM = ITEMS.register( // Registers the inventory item for the Drone Camera block.
            "drone_camera", // Gives the item the same registry name as the block.
            () -> new BlockItem(DRONE_CAMERA.get(), new Item.Properties()) // Creates an item that places the registered camera block.
    ); // Ends the drone camera item registration.

    public static final DeferredItem<BlockItem> DRONE_BLADE_ITEM = ITEMS.register( // Registers the inventory item for the Drone Blade block.
            "drone_blade", // Gives the item the same registry name as the block.
            () -> new BlockItem(DRONE_BLADE.get(), new Item.Properties()) // Creates an item that places the registered blade block.
    ); // Ends the drone blade item registration.

    public static final DeferredItem<BlockItem> DRONE_HUB_ITEM = ITEMS.register( // Registers the inventory item for the Drone Hub block.
            "drone_hub", // Gives the item the same registry name as the block.
            () -> new BlockItem(DRONE_HUB.get(), new Item.Properties()) // Creates an item that places the registered hub block.
    ); // Ends the drone hub item registration.

    public static final DeferredItem<Item> DRONE_REMOTE_CONTROL = ITEMS.register( // Registers the drone remote view item.
            "drone_remote_control", // Gives the item the registry name droneworks:drone_remote_control.
            () -> new com.lowtierchud.droneworks.content.DroneRemoteControlItem(new Item.Properties().stacksTo(1)) // Single remote per stack.
    ); // Ends the remote control item registration.

    private DroneworksBlocks() { // Prevents anyone from creating this registry utility class.
    } // Ends the private constructor.
} // Ends the block registry class.
