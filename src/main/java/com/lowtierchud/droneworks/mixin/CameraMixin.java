package com.lowtierchud.droneworks.mixin;

import com.lowtierchud.droneworks.client.DroneworksRemoteView;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drone Remote Control view: overrides the camera position/rotation while a session is active — our own copy of
 * Sable's sub-level camera (base at the craft's render pose, scroll-adjusted distance, heading-locked yaw).
 * Injected at TAIL so it wins over the vanilla/Sable setup done from the player's own state; the player entity,
 * camera entity and camera type are all left completely untouched.
 */
// Priority above the default 1000 so our setup TAIL inject applies LAST and runs closest to RETURN. Camera Overhaul
// (mirsario.cameraoverhaul) also injects at Camera.setup RETURN and finishes with the 2-arg setRotation(yaw, pitch),
// which NeoForge routes to setRotation(yaw, pitch, 0F) — zeroing roll. Running after it lets our 3-arg call win, so the
// first-person FPV feed keeps the craft's roll instead of being levelled every frame.
@Mixin(value = Camera.class, priority = 1500)
public abstract class CameraMixin {
    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot, float roll);

    @Inject(method = "setup", at = @At("TAIL"))
    private void droneworks$remoteView(BlockGetter area, Entity entity, boolean detached, boolean thirdPersonReverse,
                                       float partialTick, CallbackInfo ci) {
        DroneworksRemoteView.CameraPose pose = DroneworksRemoteView.computeCameraPose(partialTick);
        if (pose == null) {
            return;
        }
        setRotation(pose.yaw(), pose.pitch(), pose.roll()); // roll = 0 for the seat view, craft roll for the camera
        setPosition(pose.x(), pose.y(), pose.z());
    }

    /**
     * While the remote view is on, the camera reports itself as DETACHED: that's the flag the level renderer uses to
     * decide whether to draw the local player's own body — without it the operator was invisible standing at the
     * activation spot ("I don't see myself"). Also keeps other third-person behaviours (no view bobbing) consistent.
     */
    @Inject(method = "isDetached", at = @At("HEAD"), cancellable = true)
    private void droneworks$remoteViewDetached(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (DroneworksRemoteView.isActive()
                && net.minecraft.client.Minecraft.getInstance().player != null
                && net.minecraft.client.Minecraft.getInstance().player.getVehicle() == null) {
            cir.setReturnValue(true);
        }
    }
}
