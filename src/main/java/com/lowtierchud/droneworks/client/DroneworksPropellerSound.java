package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.Droneworks;
import com.lowtierchud.droneworks.content.DroneworksAndesitePropellerBlockEntity;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Gives every drone near the player a positional propeller sound (see {@link PropellerSoundInstance}) — one looping
 * world sound per drone sub-level that has a spinning Drone Propeller, so all nearby players hear it, not just a seated
 * pilot. Tilting bearings never trigger it. Each drone gets one sound the moment a blade starts spinning; the instance
 * stops itself when the blades stop or the craft leaves.
 */
@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneworksPropellerSound {
    private static final double AUDIBLE_RANGE = 48.0d; // only bother with drones this close to the listener
    private static final int SCAN_INTERVAL = 8;        // ticks between "start a sound for a new drone" sweeps
    private static final Map<ClientSubLevel, PropellerSoundInstance> SOUNDS = new HashMap<>();
    private static int scanCounter;

    private DroneworksPropellerSound() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            SOUNDS.clear();
            return;
        }
        SOUNDS.entrySet().removeIf(entry -> entry.getValue().isStopped());
        if (--scanCounter > 0) {
            return;
        }
        scanCounter = SCAN_INTERVAL;

        ClientSubLevelContainer container = SubLevelContainer.getContainer(minecraft.level);
        if (container == null) {
            return;
        }
        Vec3 listener = player.position();
        double rangeSq = AUDIBLE_RANGE * AUDIBLE_RANGE;
        for (SubLevel sub : container.getAllSubLevels()) {
            if (!(sub instanceof ClientSubLevel drone) || SOUNDS.containsKey(drone)) {
                continue;
            }
            var center = drone.boundingBox().center();
            double dx = center.x() - listener.x;
            double dy = center.y() - listener.y;
            double dz = center.z() - listener.z;
            if (dx * dx + dy * dy + dz * dz > rangeSq) {
                continue;
            }
            if (!hasSpinningPropeller(drone)) {
                continue; // only start once blades are actually turning (prevents start/stop churn)
            }
            PropellerSoundInstance instance = new PropellerSoundInstance(drone);
            SOUNDS.put(drone, instance);
            minecraft.getSoundManager().play(instance);
        }
    }

    private static boolean hasSpinningPropeller(ClientSubLevel drone) {
        for (DroneworksAndesitePropellerBlockEntity propeller : DroneworksClientCores.findDronePropellers(drone)) {
            if (Math.abs(propeller.getSpeed()) > 1.0e-3f) {
                return true;
            }
        }
        return false;
    }
}
