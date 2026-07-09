package com.lowtierchud.droneworks.client; // Puts client event hooks in the Droneworks client namespace.

import com.lowtierchud.droneworks.Droneworks; // Imports the mod id constant.
import com.lowtierchud.droneworks.registry.DroneworksBlockEntities;
import net.neoforged.api.distmarker.Dist; // Imports the client/server side marker.
import net.neoforged.bus.api.SubscribeEvent; // Imports the annotation for event-handler methods.
import net.neoforged.fml.common.EventBusSubscriber; // Imports the annotation that auto-registers this event class.
import net.neoforged.neoforge.client.event.EntityRenderersEvent; // Imports the client event used to register renderers.
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent; // Imports the event used to register key bindings.

@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT) // Loads this event class only on the client mod event bus.
public final class DroneworksClientEvents { // Defines client-only setup hooks.
    private DroneworksClientEvents() { // Prevents anyone from creating this utility event class.
    } // Ends the private constructor.

    @SubscribeEvent // Tells NeoForge to call this method for the renderer registration event.
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) { // Receives the event where block entity renderers are registered.
        event.registerBlockEntityRenderer(DroneworksBlockEntities.DRONE_PROPELLER.get(), DroneworksAndesitePropellerRenderer::new);
        // The tilting bearing reuses Aeronautics' bearing renderer (only the thrust vector differs, not the visuals);
        // the raw cast bridges the generic type to our subclass entity, which the renderer handles fine at runtime.
        event.registerBlockEntityRenderer(DroneworksBlockEntities.TILTING_PROPELLER_BEARING.get(),
                context -> castBearingRenderer(new dev.eriksonn.aeronautics.content.blocks.propeller.bearing.propeller_bearing.PropellerBearingRenderer(context)));
    } // Ends renderer registration.

    @SuppressWarnings({"unchecked", "rawtypes"}) // Safe: the renderer only requires a PropellerBearingBlockEntity, which our subclass is.
    private static net.minecraft.client.renderer.blockentity.BlockEntityRenderer<com.lowtierchud.droneworks.content.TiltingPropellerBearingBlockEntity> castBearingRenderer(
            net.minecraft.client.renderer.blockentity.BlockEntityRenderer<?> renderer) {
        return (net.minecraft.client.renderer.blockentity.BlockEntityRenderer) renderer;
    }

    @SubscribeEvent // Registers the Flywheel visual for the tilting bearing once registries are complete.
    public static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        // With the Flywheel backend active, Create's kinetic renderers skip vanilla rendering and expect an instancing
        // VISUAL to draw the moving parts. Without this, the bearing rendered with no rotating head. Reuses
        // Aeronautics' PropellerBearingVisual, which happily accepts our subclass entity.
        dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer
                .builder(DroneworksBlockEntities.TILTING_PROPELLER_BEARING.get())
                .factory(dev.eriksonn.aeronautics.content.blocks.propeller.bearing.propeller_bearing.PropellerBearingVisual::new)
                .apply();
        // Register our Ponder scenes (client-only). enqueueWork keeps it on the main thread during setup.
        event.enqueueWork(() -> net.createmod.ponder.foundation.PonderIndex.addPlugin(
                new com.lowtierchud.droneworks.client.ponder.DroneworksPonderPlugin()));
    }

    @SubscribeEvent // Tells NeoForge to call this method for the key mapping registration event.
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) { // Receives the key mapping registration event.
        event.register(DroneworksKeyMappings.COMMANDER_FREELOOK); // Registers the commander free-look key (default C).
    } // Ends key mapping registration.
} // Ends the client event class.
