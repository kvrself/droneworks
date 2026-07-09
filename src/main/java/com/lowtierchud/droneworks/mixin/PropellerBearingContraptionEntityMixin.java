package com.lowtierchud.droneworks.mixin;

import com.lowtierchud.droneworks.content.TiltingPropellerBearingBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.eriksonn.aeronautics.content.blocks.propeller.bearing.contraption.PropellerBearingContraptionEntity;
import net.minecraft.core.Direction;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RENDER-ONLY spin reversal for the Tilting Propeller Bearing's spin-direction option: counter-rotates the rendered
 * contraption by twice its spin angle, so the rotor appears to turn the opposite way while the server-side angle,
 * angle sync and slowdown controller all keep their stock direction. (Flipping {@code getAngularSpeed()} instead
 * fought the authoritative sync and made the rotor stutter to a stop every second.)
 *
 * <p>Injected at TAIL so the counter-rotation composes INSIDE the entity's own transform (tilt-quat then spin):
 * total spin becomes tilt then -angle, with no wobble of the tilt axis. Pivot mirrors the entity's own spin pivot
 * (block centre shifted 0.75 toward the bearing). The TILT itself is not handled here anymore — the block entity
 * drives the contraption's public tiltQuat directly.
 */
@Mixin(PropellerBearingContraptionEntity.class)
public abstract class PropellerBearingContraptionEntityMixin {
    @Inject(method = "applyLocalTransforms", at = @At("TAIL"))
    private void droneworks$reverseVisualSpin(PoseStack poseStack, float partialTicks, CallbackInfo ci) {
        PropellerBearingContraptionEntity self = (PropellerBearingContraptionEntity) (Object) this;
        if (!(self.getBearingEntity() instanceof TiltingPropellerBearingBlockEntity bearing)
                || bearing.getSpinSign() >= 0) {
            return;
        }
        float angleDegrees = self.getAngle(partialTicks);
        Direction facing = bearing.getBlockDirection();
        Direction.Axis axis = facing.getAxis();
        double pivotX = 0.5d - 0.75d * facing.getStepX();
        double pivotY = 0.5d - 0.75d * facing.getStepY();
        double pivotZ = 0.5d - 0.75d * facing.getStepZ();
        poseStack.translate(pivotX, pivotY, pivotZ);
        poseStack.mulPose(new Quaternionf().rotationAxis(
                (float) Math.toRadians(-2.0f * angleDegrees),
                axis == Direction.Axis.X ? 1.0f : 0.0f,
                axis == Direction.Axis.Y ? 1.0f : 0.0f,
                axis == Direction.Axis.Z ? 1.0f : 0.0f));
        poseStack.translate(-pivotX, -pivotY, -pivotZ);
    }
}
