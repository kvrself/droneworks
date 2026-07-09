package com.lowtierchud.droneworks.content;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Purely decorative rotor-hub block. Custom 3D shape (see the matching model JSON), identical from all four sides:
 *  - a thin CROSS (plus) slab at the block's vertical centre (y 7-9, same 2px thickness/level as a Drone Blade),
 *    its arms 4px wide and reaching all four edges;
 *  - a 4px (¼ block) CENTER SHAFT dropping from the cross to the base;
 *  - a full 16x16 SQUARE BASE at the bottom.
 * The top half of the block is empty. Pitch black. No behaviour, no facing (4-fold symmetric).
 */
public class DroneHubBlock extends Block {
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(0.0d, 0.0d, 0.0d, 16.0d, 2.0d, 16.0d),   // square base
            Block.box(6.0d, 2.0d, 6.0d, 10.0d, 7.0d, 10.0d),   // center shaft (¼ block)
            Block.box(0.0d, 7.0d, 6.0d, 16.0d, 9.0d, 10.0d),   // cross arm along X (at blade level)
            Block.box(6.0d, 7.0d, 0.0d, 10.0d, 9.0d, 16.0d));  // cross arm along Z (at blade level)

    public DroneHubBlock(Properties properties) {
        super(properties);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
