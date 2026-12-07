package coinbowv2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;

public class CoinBowMod implements ModInitializer {
    public static final String MOD_ID = "coinbow_v2";

    @Override
    public void onInitialize() {
        // Клиент -> сервер: "брось монету"
        PayloadTypeRegistry.serverboundPlay().register(TossCoinPayload.TYPE, TossCoinPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TossCoinPayload.TYPE,
                (payload, context) -> CoinManager.tossCoin(context.player()));

        // Каждый тик сервера: двигаем монеты и стрелы
        ServerTickEvents.END_SERVER_TICK.register(CoinManager::tick);

        // Ловим только что выпущенные стрелы
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity.getType() == EntityType.ARROW && entity instanceof AbstractArrow arrow) {
                CoinManager.onArrowLoad(arrow);
            }
        });
    }
}
