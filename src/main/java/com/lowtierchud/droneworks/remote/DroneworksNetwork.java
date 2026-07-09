package com.lowtierchud.droneworks.remote;

import com.lowtierchud.droneworks.Droneworks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class DroneworksNetwork {
    private DroneworksNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(RemoteViewStatusPayload.TYPE, RemoteViewStatusPayload.STREAM_CODEC,
                DroneworksNetwork::handleStatus);
    }

    private static void handleStatus(RemoteViewStatusPayload payload, IPayloadContext context) {
        // Guarded so the client class is never touched on a dedicated server (the handler is only INVOKED on the
        // client, but the method reference itself is registered on both sides).
        if (FMLEnvironment.dist == Dist.CLIENT) {
            context.enqueueWork(() -> com.lowtierchud.droneworks.client.DroneworksRemoteView.handleStatus(payload));
        }
    }
}
