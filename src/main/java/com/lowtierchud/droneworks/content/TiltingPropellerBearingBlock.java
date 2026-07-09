package com.lowtierchud.droneworks.content;

import com.lowtierchud.droneworks.registry.DroneworksBlockEntities;
import dev.eriksonn.aeronautics.content.blocks.propeller.bearing.propeller_bearing.PropellerBearingBlock;
import dev.eriksonn.aeronautics.content.blocks.propeller.bearing.propeller_bearing.PropellerBearingBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Aeronautics propeller bearing variant whose thrust vector is steered by analog redstone on its sides
 * (see {@link TiltingPropellerBearingBlockEntity}). Everything else — assembly, sails, kinetics, goggles,
 * the forward/reverse scroll option — is inherited.
 */
public class TiltingPropellerBearingBlock extends PropellerBearingBlock {
    public TiltingPropellerBearingBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    // getBlockEntityClass stays the parent's (PropellerBearingBlockEntity.class): IBE only uses it for instanceof
    // checks, which our subclass entity passes; the generic signature can't be narrowed anyway.
    @Override
    public BlockEntityType<? extends PropellerBearingBlockEntity> getBlockEntityType() {
        return DroneworksBlockEntities.TILTING_PROPELLER_BEARING.get();
    }
}
