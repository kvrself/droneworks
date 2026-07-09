package com.lowtierchud.droneworks.content;

import com.lowtierchud.droneworks.remote.DroneRemoteSessions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Drone Remote Control: right-click a Commander Seat to LINK the item to that seat's craft, then right-click in the
 * air to TOGGLE the remote view — the commander camera + HUD follow the craft while the operator's body stays put
 * (pilot with a wireless controller in hand; the drone itself is steered by its redstone). Range limit and chunk
 * loading are handled by {@link DroneRemoteSessions}.
 */
public class DroneRemoteControlItem extends Item {
    private static final String TAG_SEAT = "DroneworksSeat";
    private static final String TAG_DIMENSION = "DroneworksSeatDim";

    public DroneRemoteControlItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!(level.getBlockState(pos).getBlock() instanceof CommanderSeatBlock)
                && !(level.getBlockState(pos).getBlock() instanceof DroneCameraBlock)) {
            return InteractionResult.PASS; // fall through to use() so clicking the ground also toggles the view
        }
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        CompoundTag tag = context.getItemInHand().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putLong(TAG_SEAT, pos.asLong());
        tag.putString(TAG_DIMENSION, level.dimension().location().toString());
        context.getItemInHand().set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        if (context.getPlayer() != null) {
            String key = level.getBlockState(pos).getBlock() instanceof DroneCameraBlock
                    ? "droneworks.remote.linked_camera"
                    : "droneworks.remote.linked";
            context.getPlayer().displayClientMessage(Component.translatable(key), true);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            DroneRemoteSessions.toggle(serverPlayer, getLinkedSeat(stack), getLinkedDimension(stack));
        }
        return InteractionResultHolder.success(stack);
    }

    public static BlockPos getLinkedSeat(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(TAG_SEAT) ? BlockPos.of(tag.getLong(TAG_SEAT)) : null;
    }

    public static ResourceLocation getLinkedDimension(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.contains(TAG_DIMENSION) ? ResourceLocation.tryParse(tag.getString(TAG_DIMENSION)) : null;
    }
}
