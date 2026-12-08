package com.coinshot;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

public class CoinShot implements ModInitializer {
    public static final String MOD_ID = "coinshot";

    public static final ResourceKey<Item> COIN_KEY =
            ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, "coin"));
    public static final Item COIN =
            Registry.register(BuiltInRegistries.ITEM, COIN_KEY, new Item(new Item.Properties().setId(COIN_KEY)));

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(TossCoinPayload.TYPE, TossCoinPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(TossCoinPayload.TYPE,
                (payload, context) -> CoinManager.tryToss(context.player()));

        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> CoinManager.onEntityLoad(entity));

        ServerTickEvents.END_SERVER_TICK.register(CoinManager::tick);
    }
}
