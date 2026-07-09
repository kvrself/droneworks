package com.lowtierchud.droneworks.content;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * A Create seat reused as the drone's pilot/commander seat. Behaviour (sitting, dismount, etc.) is inherited from
 * Create's SeatBlock; the distinct subclass exists so the client can recognise when the player is in a commander
 * seat and switch to the contraption-follow camera.
 */
public class CommanderSeatBlock extends SeatBlock {
    public CommanderSeatBlock(BlockBehaviour.Properties properties) {
        super(properties, DyeColor.GRAY);
    }
}
