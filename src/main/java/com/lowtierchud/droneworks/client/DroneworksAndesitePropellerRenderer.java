package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.content.DroneworksAndesitePropellerBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.eriksonn.aeronautics.content.blocks.propeller.small.BasePropellerBlock;
import net.createmod.catnip.math.AngleHelper;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Quaternionf;

public class DroneworksAndesitePropellerRenderer extends KineticBlockEntityRenderer<DroneworksAndesitePropellerBlockEntity> {
    public DroneworksAndesitePropellerRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected void renderSafe(DroneworksAndesitePropellerBlockEntity blockEntity,
                              float partialTicks,
                              PoseStack poseStack,
                              MultiBufferSource buffer,
                              int light,
                              int overlay) {
        super.renderSafe(blockEntity, partialTicks, poseStack, buffer, light, overlay);

        BlockState state = blockEntity.getBlockState();
        Direction direction = state.getValue(BlockStateProperties.FACING);
        VertexConsumer consumer = buffer.getBuffer(RenderType.solid());
        SuperByteBuffer propeller = CachedBuffers.partialFacing(getCurrentModel(blockEntity), state);
        float angle = getAngle(blockEntity, partialTicks, direction);

        kineticRotationTransform(propeller, blockEntity, direction.getAxis(), angle, light);
        if (direction.getAxis().isHorizontal()) {
            propeller.rotateCentered(AngleHelper.rad(AngleHelper.horizontalAngle(direction.getOpposite())), Direction.UP);
        }
        if (direction.getAxis().isVertical()) {
            propeller.rotateCentered(AngleHelper.rad(AngleHelper.verticalAngle(direction.getOpposite())), Direction.EAST);
        }

        propeller
                .translate(0.0f, 0.0f, -0.1875f)
                .rotateCentered(AngleHelper.rad(-90.0f - AngleHelper.verticalAngle(direction)), Direction.EAST);

        poseStack.pushPose();
        if (blockEntity.getVisualTiltAngle() > 1.0e-5d) {
            poseStack.translate(0.5d, 0.5d, 0.5d);
            poseStack.mulPose(new Quaternionf().rotationAxis(
                    AngleHelper.rad(blockEntity.getVisualTiltAngle()),
                    (float) blockEntity.getVisualTiltAxisX(),
                    (float) blockEntity.getVisualTiltAxisY(),
                    (float) blockEntity.getVisualTiltAxisZ()
            ));
            poseStack.translate(-0.5d, -0.5d, -0.5d);
        }
        propeller.renderInto(poseStack, consumer);
        poseStack.popPose();
    }

    private static PartialModel getCurrentModel(DroneworksAndesitePropellerBlockEntity blockEntity) {
        // The spin-direction mode also flips the BLADE MODEL (a mirrored variant exists) — like swapping a CW prop for
        // a CCW prop in real life, the blade pitch visibly reverses with the selected direction. Droneworks' own
        // partials (re-textured clones of the Aeronautics models) keep the drone prop independently skinnable.
        boolean reversed = blockEntity.getBlockState().getValue(BasePropellerBlock.REVERSED)
                ^ (blockEntity.getSpinSign() < 0);
        return reversed ? DroneworksPartialModels.PROPELLER_REVERSED : DroneworksPartialModels.PROPELLER;
    }

    private static float getAngle(DroneworksAndesitePropellerBlockEntity blockEntity, float partialTicks, Direction direction) {
        if (blockEntity.getLinkedCore() != null) {
            // Linked props: the transmission spins the blades at the commanded RPM, so the visual follows THRUST
            // (client-advanced from the core's synced effective-thrust percent), not the input shaft speed.
            return (float) Math.toRadians(blockEntity.getVisualBladeAngle(partialTicks))
                    + getRotationOffsetForPosition(blockEntity, blockEntity.getBlockPos(), direction.getAxis());
        }
        float angle = blockEntity.getPreviousAngle() * (1.0f - partialTicks) + blockEntity.getAngle() * partialTicks;
        angle = angle / 180.0f * (float) Math.PI;
        angle *= 2.0f;
        // The spin-direction mode mirrors the BLADE rotation (transmission output); lift is untouched by it.
        angle *= blockEntity.getSpinSign();
        return angle + getRotationOffsetForPosition(blockEntity, blockEntity.getBlockPos(), direction.getAxis());
    }
}
