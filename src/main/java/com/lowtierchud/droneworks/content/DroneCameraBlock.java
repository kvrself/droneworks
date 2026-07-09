package com.lowtierchud.droneworks.content;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.core.BlockPos;

/**
 * Drone Camera: a small (8x8 px) block mounted on the SIDE of another block (horizontal facing only — never top or
 * bottom). {@code FACING} is the way the lens points, set at placement to the clicked face so it looks out toward the
 * player who mounted it. A Drone Remote Controller can link to it (like a Commander Seat) to get a fixed, rigidly-
 * oriented FIRST-PERSON feed from where the camera sits. The block itself holds no data — the remote session resolves
 * its world position + orientation from the sub-level pose.
 */
public final class DroneCameraBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    // 8x8 cross-section, protruding ~5px out from the wall it is mounted against (the -FACING side).
    private static final VoxelShape NORTH = Block.box(4.0d, 4.0d, 11.0d, 12.0d, 12.0d, 16.0d);
    private static final VoxelShape SOUTH = Block.box(4.0d, 4.0d, 0.0d, 12.0d, 12.0d, 5.0d);
    private static final VoxelShape WEST = Block.box(11.0d, 4.0d, 4.0d, 16.0d, 12.0d, 12.0d);
    private static final VoxelShape EAST = Block.box(0.0d, 4.0d, 4.0d, 5.0d, 12.0d, 12.0d);

    public DroneCameraBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        if (face.getAxis().isVertical()) {
            return null; // side-mount only — not on top or bottom faces
        }
        // The lens points out of the clicked face (toward the player mounting it).
        return defaultBlockState().setValue(FACING, face);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            default -> NORTH;
        };
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }
}
