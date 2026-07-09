package com.lowtierchud.droneworks.mixin;

import com.lowtierchud.droneworks.remote.DroneRemoteSessions;
import com.lowtierchud.droneworks.remote.RemoteTrackedEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Makes vanilla's entity tracking view an entity's visibility FROM THE DRONE for an operator in the remote view.
 * {@code TrackedEntity.updatePlayer} decides whether a player should see an entity by the distance between the player
 * and the entity; we redirect the player's position to the drone's world position while the operator is piloting
 * remotely, so mobs/items/players near the drone get vanilla's normal spawn + movement + despawn packets. The duck
 * method lets {@code DroneRemoteSessions} re-run this check each tick (vanilla only re-runs it when the viewer moves).
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackedEntityMixin implements RemoteTrackedEntity {

    @Shadow
    public abstract void updatePlayer(ServerPlayer player);

    @Redirect(
            method = "updatePlayer",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;position()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 droneworks$viewFromDrone(ServerPlayer player) {
        Vec3 remote = DroneRemoteSessions.remoteViewCenter(player);
        return remote != null ? remote : player.position();
    }

    @Override
    public void droneworks$forceUpdatePlayer(ServerPlayer player) {
        updatePlayer(player);
    }
}
