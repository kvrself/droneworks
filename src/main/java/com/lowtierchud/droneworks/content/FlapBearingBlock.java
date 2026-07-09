package com.lowtierchud.droneworks.content; // Places the flap bearing block in the Droneworks content package.

import com.lowtierchud.droneworks.registry.DroneworksBlockEntities; // Supplies the matching block entity type.
import com.simibubi.create.content.contraptions.bearing.BearingBlock; // Parent bearing block: FACING, shaft-on-back, wrench-disassemble.
import com.simibubi.create.foundation.block.IBE; // Ties the block to its block entity.
import net.minecraft.core.BlockPos; // World coordinate type.
import net.minecraft.core.Direction; // Facing direction type.
import net.minecraft.world.InteractionHand; // Which hand interacted.
import net.minecraft.world.ItemInteractionResult; // Result type for item-on-block clicks.
import net.minecraft.world.entity.player.Player; // The interacting player.
import net.minecraft.world.item.ItemStack; // The held item.
import net.minecraft.world.item.context.BlockPlaceContext; // Placement context.
import net.minecraft.world.level.Level; // The world.
import net.minecraft.world.level.block.entity.BlockEntityType; // BE type handle.
import net.minecraft.world.level.block.state.BlockState; // Block state accessor.
import net.minecraft.world.phys.BlockHitResult; // Where the click landed.

/**
 * The Flap Bearing block: a horizontally-placed bearing whose front assembles sails into a flap
 * contraption. All the flap logic lives in {@link FlapBearingBlockEntity}. Empty-hand right-click
 * toggles assembly, matching Create's mechanical bearing.
 */
public class FlapBearingBlock extends BearingBlock implements IBE<FlapBearingBlockEntity> { // Bearing block bound to our BE.

    public FlapBearingBlock(Properties properties) { // Standard block constructor.
        super(properties); // Hands off to the bearing base.
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) { // Forces the block to always lie horizontally.
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()); // Front faces the player who placed it.
    }

    @Override
    protected ItemInteractionResult useItemOn( // Handles right-clicking the block with an item (or empty hand).
            ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (!player.mayBuild() || player.isShiftKeyDown()) // No editing / sneaking passes through.
            return ItemInteractionResult.FAIL; // Do nothing.
        if (stack.isEmpty()) { // Empty hand toggles the flap contraption.
            if (level.isClientSide) // Client just reports success.
                return ItemInteractionResult.SUCCESS; // Let the swing animation play.
            withBlockEntityDo(level, pos, be -> { // On the server, act on our BE.
                if (be.isRunning()) // If flaps are assembled...
                    be.disassemble(); // ...fold them back to blocks.
                else // Otherwise...
                    be.assembleNextTick = true; // ...queue an assembly (needs kinetic power to take effect).
            });
            return ItemInteractionResult.SUCCESS; // Handled.
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION; // Let held items behave normally.
    }

    @Override
    public Class<FlapBearingBlockEntity> getBlockEntityClass() { // Reports our BE class.
        return FlapBearingBlockEntity.class; // The flap bearing BE.
    }

    @Override
    public BlockEntityType<? extends FlapBearingBlockEntity> getBlockEntityType() { // Reports our BE type.
        return DroneworksBlockEntities.FLAP_BEARING.get(); // Registered flap bearing type.
    }
}
