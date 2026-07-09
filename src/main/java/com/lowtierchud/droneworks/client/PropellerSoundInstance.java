package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.content.DroneCoreBlockEntity;
import com.lowtierchud.droneworks.content.DroneworksAndesitePropellerBlockEntity;
import com.lowtierchud.droneworks.registry.DroneworksSounds;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

/**
 * Positional propeller sound for ONE drone (Sable sub-level): a looping, WORLD-POSITIONED sound emitted at the craft
 * so every nearby player hears it (and it attenuates with distance) — it is no longer a seated/remote-only, listener-
 * relative sound. It represents the Drone Propellers only (tilting bearings are silent) and plays whenever a blade is
 * spinning, even with no thrust: volume/pitch ride a baseline hum up toward a full whine as the shaft speeds up and
 * the props push harder. Started/stopped by {@link DroneworksPropellerSound}.
 */
public final class PropellerSoundInstance extends AbstractTickableSoundInstance {
    private static final float IDLE_VOLUME = 0.25f; // baseline hum while spinning (positional, so it fades with range)
    private static final float MAX_VOLUME = 1.0f;
    private static final float MIN_PITCH = 0.6f;    // pitch of a barely-turning prop
    private static final float MAX_PITCH = 1.5f;    // pitch at full spin/thrust
    private static final float SMOOTHING = 0.15f;   // ease toward target volume/pitch
    private static final double MAX_RPM = 256.0d;   // shaft speed that maps to full intensity
    private static final int RESCAN_TICKS = 10;     // how often to refresh the propeller list
    private static final int SILENCE_GRACE = 8;     // ticks of no spin before the sound ends (avoids flicker)

    private final ClientSubLevel subLevel;
    private List<DroneworksAndesitePropellerBlockEntity> propellers;
    private int rescanCounter;
    private int silenceCounter;

    public PropellerSoundInstance(ClientSubLevel subLevel) {
        super(DroneworksSounds.PROPELLER.get(), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.subLevel = subLevel;
        this.looping = true;
        this.delay = 0;
        this.relative = false; // POSITIONAL — emitted at the craft, heard by everyone nearby, attenuated by distance
        this.volume = IDLE_VOLUME;
        this.pitch = MIN_PITCH;
        this.propellers = DroneworksClientCores.findDronePropellers(subLevel);
        updatePosition();
    }

    @Override
    public void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || subLevel.isRemoved()
                || SubLevelContainer.getContainer(minecraft.level) == null) {
            stop();
            return;
        }
        if (--rescanCounter <= 0) {
            rescanCounter = RESCAN_TICKS;
            propellers = DroneworksClientCores.findDronePropellers(subLevel);
        }
        if (propellers.isEmpty()) {
            stop();
            return;
        }
        updatePosition();

        double maxSpeed = 0.0d;
        for (DroneworksAndesitePropellerBlockEntity propeller : propellers) {
            maxSpeed = Math.max(maxSpeed, Math.abs(propeller.getSpeed()));
        }
        if (maxSpeed <= 1.0e-3d) {
            // Blades stopped: fade out and end after a short grace so a momentary stall doesn't cut the sound.
            this.volume += (0.0f - this.volume) * SMOOTHING;
            this.pitch += (MIN_PITCH - this.pitch) * SMOOTHING;
            if (++silenceCounter > SILENCE_GRACE) {
                stop();
            }
            return;
        }
        silenceCounter = 0;

        // Intensity: a base from shaft spin (so "spinning without thrust" is audible) that rises with the props'
        // actual applied thrust (from the owner core, synced) — a spool-up whine as the drone pushes harder.
        double shaft = Mth.clamp(maxSpeed / MAX_RPM, 0.0d, 1.0d);
        DroneCoreBlockEntity core = DroneworksClientCores.findOwnerCore(subLevel);
        double thrust = core != null ? Mth.clamp(core.getEffectiveThrustSignal() / 100.0d, 0.0d, 1.0d) : 0.0d;
        float intensity = (float) Mth.clamp(Math.max(shaft, thrust), 0.0d, 1.0d);

        this.volume += (Mth.lerp(intensity, IDLE_VOLUME, MAX_VOLUME) - this.volume) * SMOOTHING;
        this.pitch += (Mth.lerp(intensity, MIN_PITCH, MAX_PITCH) - this.pitch) * SMOOTHING;
    }

    private void updatePosition() {
        var center = subLevel.boundingBox().center();
        this.x = center.x();
        this.y = center.y();
        this.z = center.z();
    }
}
