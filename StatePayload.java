package com.pvpcycle;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record StatePayload(boolean pvp, int seconds, boolean announce, boolean paused) implements CustomPacketPayload {
    public static final Type<StatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("pvpcycle", "state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StatePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, StatePayload::pvp,
            ByteBufCodecs.VAR_INT, StatePayload::seconds,
            ByteBufCodecs.BOOL, StatePayload::announce,
            ByteBufCodecs.BOOL, StatePayload::paused,
            StatePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
