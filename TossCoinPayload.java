package coinbowv2;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Пакет "бросить монету" (клиент -> сервер). Данных внутри нет. */
public record TossCoinPayload() implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(CoinBowMod.MOD_ID, "toss_coin");
    public static final CustomPacketPayload.Type<TossCoinPayload> TYPE = new CustomPacketPayload.Type<>(ID);
    public static final StreamCodec<RegistryFriendlyByteBuf, TossCoinPayload> CODEC =
            StreamCodec.unit(new TossCoinPayload());

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
