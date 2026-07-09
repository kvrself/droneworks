package com.lowtierchud.droneworks.remote;

import com.lowtierchud.droneworks.Droneworks;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server → client status of the drone remote view: whether it is active, the linked block (a PLOT position — a
 * Commander Seat for the 3rd-person follow view, or a Drone Camera for the fixed first-person feed), the craft's
 * current WORLD centre, the range limit, and {@code firstPerson} = which view mode this link is.
 */
public record RemoteViewStatusPayload(boolean active, BlockPos seatPos, double x, double y, double z, double range,
                                      boolean firstPerson) implements CustomPacketPayload {
    public static final Type<RemoteViewStatusPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Droneworks.MOD_ID, "remote_view_status"));

    // Hand-rolled codec (StreamCodec.composite maxes out at 6 components; we have 7).
    public static final StreamCodec<ByteBuf, RemoteViewStatusPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                ByteBufCodecs.BOOL.encode(buf, payload.active());
                BlockPos.STREAM_CODEC.encode(buf, payload.seatPos());
                ByteBufCodecs.DOUBLE.encode(buf, payload.x());
                ByteBufCodecs.DOUBLE.encode(buf, payload.y());
                ByteBufCodecs.DOUBLE.encode(buf, payload.z());
                ByteBufCodecs.DOUBLE.encode(buf, payload.range());
                ByteBufCodecs.BOOL.encode(buf, payload.firstPerson());
            },
            buf -> new RemoteViewStatusPayload(
                    ByteBufCodecs.BOOL.decode(buf),
                    BlockPos.STREAM_CODEC.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.DOUBLE.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
