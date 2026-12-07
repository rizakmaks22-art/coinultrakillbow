package coinbowv2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.item.Items;

public class CoinBowClient implements ClientModInitializer {
    private static boolean wasDown = false;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.screen != null) {
                wasDown = false;
                return;
            }
            boolean down = client.options.keyAttack.isDown();
            // Реагируем только на момент нажатия ЛКМ, а не на удержание
            if (down && !wasDown && client.player.isHolding(Items.BOW)) {
                ClientPlayNetworking.send(new TossCoinPayload());
            }
            wasDown = down;
        });
    }
}
