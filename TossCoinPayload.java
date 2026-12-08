package com.coinshot;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record TossCoinPayload() implements CustomPacketPayload {
    public static final Type<TossCoinPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(CoinShot.MOD_ID, "toss"));
    public static final StreamCodec<FriendlyByteBuf, TossCoinPayload> CODEC =
            StreamCodec.unit(new TossCoinPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
