package com.lowtierchud.droneworks.content;

import com.lowtierchud.droneworks.registry.DroneworksBlocks;
import com.simibubi.create.content.contraptions.bearing.SailBlock;
import java.util.List;
import java.util.function.Predicate;
import net.createmod.catnip.placement.IPlacementHelper;
import net.createmod.catnip.placement.PlacementHelpers;
import net.createmod.catnip.placement.PlacementOffset;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Propeller-blade block = Create's windmill {@link SailBlock} (frame variant) forced to lie FLAT (a sail facing UP is
 * already parallel to the ground, keeping Create's native shape/collision/connection — the thing that actually attaches
 * to a bearing). FACING is therefore functional-only (always vertical). To still look directional, a SEPARATE cosmetic
 * {@link #ROTATION} spins just the model/texture around the vertical axis — it never touches the sail's connection.
 */
public class DroneBladeBlock extends SailBlock {
    /** Purely-visual spin of the model (0..3 = 0/90/180/270 degrees). Does not affect FACING or connectivity. */
    public static final IntegerProperty ROTATION = IntegerProperty.create("blade_rotation", 0, 3);
    private static final int PLACEMENT_HELPER_ID = PlacementHelpers.register(new BladePlacementHelper());

    public DroneBladeBlock(Properties properties) {
        super(properties, true, null); // frame == true, color == null: same as Create's plain sail frame
        registerDefaultState(defaultBlockState().setValue(DirectionalBlock.FACING, Direction.UP).setValue(ROTATION, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder); // adds FACING
        builder.add(ROTATION);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // FACING vertical = the blade lies flat and uses the native (connecting) sail shape. ROTATION just aims the
        // model toward the way the player was facing, so it looks directional without breaking connection.
        Direction facing = context.getClickedFace() == Direction.DOWN ? Direction.DOWN : Direction.UP;
        int rotation = context.getHorizontalDirection().get2DDataValue();
        return defaultBlockState().setValue(DirectionalBlock.FACING, facing).setValue(ROTATION, rotation);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        // Same as SailBlock: right-clicking a blade with the blade item extends the sail sheet along the ghost preview.
        IPlacementHelper helper = PlacementHelpers.get(PLACEMENT_HELPER_ID);
        if (!player.isShiftKeyDown() && player.mayBuild() && helper.matchesItem(stack)) {
            helper.getOffset(player, level, state, pos, hit).placeInWorld(level, (BlockItem) stack.getItem(), player, hand, hit);
            return ItemInteractionResult.SUCCESS;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION; // inert otherwise (no dye / canvas conversion)
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(DroneworksBlocks.DRONE_BLADE_ITEM.get());
    }

    /** Our copy of {@code SailBlock.PlacementHelper}: triggers off the Drone Blade item; extends in the sail plane. */
    private static class BladePlacementHelper implements IPlacementHelper {
        @Override
        public Predicate<ItemStack> getItemPredicate() {
            return stack -> stack.getItem() == DroneworksBlocks.DRONE_BLADE_ITEM.get();
        }

        @Override
        public Predicate<BlockState> getStatePredicate() {
            return state -> state.getBlock() instanceof DroneBladeBlock;
        }

        @Override
        public PlacementOffset getOffset(Player player, Level world, BlockState state, BlockPos pos, BlockHitResult ray) {
            // Extend in the plane perpendicular to FACING (identical to the sail); with a vertical facing that plane is
            // horizontal, so the sheet grows parallel to the ground. Copy both FACING and the cosmetic ROTATION.
            List<Direction> directions = IPlacementHelper.orderedByDistanceExceptAxis(
                    pos, ray.getLocation(), state.getValue(DirectionalBlock.FACING).getAxis(),
                    dir -> world.getBlockState(pos.relative(dir)).canBeReplaced());
            return directions.isEmpty()
                    ? PlacementOffset.fail()
                    : PlacementOffset.success(pos.relative(directions.get(0)),
                            s -> s.setValue(DirectionalBlock.FACING, state.getValue(DirectionalBlock.FACING))
                                    .setValue(ROTATION, state.getValue(ROTATION)));
        }
    }
}
