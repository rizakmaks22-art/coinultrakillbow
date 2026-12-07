package coinbowv2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public final class CoinManager {
    // ===== НАСТРОЙКИ (можно менять) =====
    /** Предмет-монета. Должен лежать в инвентаре, но не тратится. */
    public static final Item COIN_ITEM = Items.GOLD_NUGGET;
    /** Максимум монет в воздухе. */
    public static final int MAX_COINS = 3;
    /** Кулдаун в тиках (20 тиков = 1 секунда): 2 минуты. */
    public static final int COOLDOWN_TICKS = 20 * 120;
    /** Сколько тиков монета летит после броска, потом замирает. */
    public static final int TOSS_TICKS = 6;
    /** Сколько тиков монета висит в воздухе (3 секунды, считая от броска). */
    public static final int HANG_TICKS = 20 * 3;
    /** Сколько тиков монета падает перед исчезновением. */
    public static final int FALL_TICKS = 12;
    /** Скорость стрелы при полёте по монетам и к врагу. */
    public static final double ARROW_SPEED = 3.0;
    /** Радиус, при котором стрела "попала" по монете. */
    public static final double HIT_RADIUS = 1.0;
    /** Прибавка к базовому урону стрелы за каждую монету. */
    public static final double DAMAGE_PER_COIN = 1.0;
    /** Максимум тиков на весь маршрут стрелы. */
    public static final int MAX_ROUTE_TICKS = 100;
    /** Радиус поиска врага после последней монеты. */
    public static final double ENEMY_SEARCH_RADIUS = 32.0;

    private static final Map<UUID, PlayerState> STATES = new HashMap<>();
    private static final List<Route> ROUTES = new ArrayList<>();
    private static final List<AbstractArrow> PENDING = new ArrayList<>();

    private CoinManager() {
    }

    // ===== Данные =====
    private static final class Coin {
        final ItemEntity entity;
        final int spawnTick;
        final Vec3 velocity;
        boolean falling = false;

        Coin(ItemEntity entity, int spawnTick, Vec3 velocity) {
            this.entity = entity;
            this.spawnTick = spawnTick;
            this.velocity = velocity;
        }
    }

    private static final class PlayerState {
        final List<Coin> coins = new ArrayList<>();
        int cooldownUntil = 0;
        boolean expired = false;
    }

    private static final class Route {
        final AbstractArrow arrow;
        final UUID owner;
        final List<ItemEntity> coins = new ArrayList<>();
        int index = 0;
        int hits = 0;
        int age = 0;
        LivingEntity enemy = null;

        Route(AbstractArrow arrow, UUID owner) {
            this.arrow = arrow;
            this.owner = owner;
        }
    }

    private static PlayerState getState(UUID id) {
        return STATES.computeIfAbsent(id, k -> new PlayerState());
    }

    // ===== Бросок монеты =====
    public static void tossCoin(ServerPlayer player) {
        if (!player.isHolding(Items.BOW)) {
            return;
        }
        if (!hasCoin(player)) {
            return;
        }
        ServerLevel level = (ServerLevel) player.level();
        int now = level.getServer().getTickCount();
        PlayerState st = getState(player.getUUID());

        if (now < st.cooldownUntil) {
            int seconds = (st.cooldownUntil - now + 19) / 20;
            player.sendSystemMessage(Component.literal("Монета перезаряжается: " + seconds + " с"), true);
            return;
        }
        if (st.coins.size() >= MAX_COINS) {
            return;
        }

        Vec3 look = player.getLookAngle();
        Vec3 start = player.getEyePosition().add(look.scale(0.6));
        ItemEntity entity = new ItemEntity(level, start.x, start.y, start.z, new ItemStack(COIN_ITEM));
        entity.setNoGravity(true);
        entity.setNeverPickUp();
        entity.setUnlimitedLifetime();
        Vec3 velocity = look.scale(0.5).add(0.0, 0.1, 0.0);
        entity.setDeltaMovement(velocity);
        level.addFreshEntity(entity);

        st.coins.add(new Coin(entity, now, velocity));
        level.playSound(null, start.x, start.y, start.z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.8f);
    }

    private static boolean hasCoin(ServerPlayer player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(COIN_ITEM)) {
                return true;
            }
        }
        return false;
    }

    // ===== Стрелы =====
    public static void onArrowLoad(AbstractArrow arrow) {
        PENDING.add(arrow);
    }

    private static void processPendingArrows() {
        for (AbstractArrow arrow : PENDING) {
            if (arrow.isRemoved() || arrow.tickCount > 3) {
                continue;
            }
            if (!(arrow.getOwner() instanceof ServerPlayer player)) {
                continue;
            }
            PlayerState st = STATES.get(player.getUUID());
            if (st == null || st.coins.isEmpty()) {
                continue;
            }
            Route route = new Route(arrow, player.getUUID());
            for (Coin c : st.coins) {
                c.entity.setDeltaMovement(Vec3.ZERO);
                route.coins.add(c.entity); // порядок = порядок броска
            }
            st.coins.clear();
            arrow.setNoGravity(true);
            ROUTES.add(route);
        }
        PENDING.clear();
    }

    private static void tickRoutes(int now) {
        Iterator<Route> it = ROUTES.iterator();
        while (it.hasNext()) {
            Route r = it.next();
            if (stepRoute(r, now)) {
                finishRoute(r, now);
                it.remove();
            }
        }
    }

    /** @return true, если маршрут закончен. */
    private static boolean stepRoute(Route r, int now) {
        AbstractArrow arrow = r.arrow;
        if (arrow.isRemoved()) {
            return true;
        }
        if (++r.age > MAX_ROUTE_TICKS) {
            return true;
        }
        ServerLevel level = (ServerLevel) arrow.level();
        Vec3 pos = arrow.position();

        // Засчитываем все монеты, до которых стрела уже долетела
        while (r.index < r.coins.size()) {
            ItemEntity coin = r.coins.get(r.index);
            if (coin.isRemoved()) {
                r.index++;
                continue;
            }
            Vec3 target = coin.position().add(0.0, 0.2, 0.0);
            if (pos.distanceTo(target) <= HIT_RADIUS) {
                hitCoin(r, coin, level, now);
                r.index++;
                continue;
            }
            break;
        }

        // Летим к следующей монете
        if (r.index < r.coins.size()) {
            Vec3 target = r.coins.get(r.index).position().add(0.0, 0.2, 0.0);
            Vec3 delta = target.subtract(pos);
            double dist = delta.length();
            if (dist > 1.0E-4) {
                arrow.setDeltaMovement(delta.normalize().scale(Math.min(ARROW_SPEED, dist)));
            }
            return false;
        }

        // Монеты закончились: летим во врага (только если хотя бы одна монета была)
        if (r.hits == 0) {
            return true;
        }
        if (r.enemy == null || !r.enemy.isAlive()) {
            r.enemy = findEnemy(level, arrow);
        }
        if (r.enemy == null) {
            return true;
        }
        Vec3 target = r.enemy.position().add(0.0, r.enemy.getBbHeight() * 0.6, 0.0);
        Vec3 delta = target.subtract(pos);
        if (delta.lengthSqr() < 1.0E-6) {
            return true;
        }
        arrow.setDeltaMovement(delta.normalize().scale(ARROW_SPEED));
        return false;
    }

    private static void hitCoin(Route r, ItemEntity coin, ServerLevel level, int now) {
        r.hits++;
        r.arrow.setBaseDamage(r.arrow.getBaseDamage() + DAMAGE_PER_COIN);
        Vec3 p = coin.position();
        level.sendParticles(ParticleTypes.CRIT, p.x, p.y + 0.2, p.z, 12, 0.15, 0.15, 0.15, 0.2);
        float pitch = 1.0f + 0.25f * r.hits;
        level.playSound(null, p.x, p.y, p.z,
                SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0f, pitch);
        coin.discard();
        if (r.hits == 1) {
            // Кулдаун начинается, когда стрела попала по первой монете
            getState(r.owner).cooldownUntil = now + COOLDOWN_TICKS;
        }
    }

    private static void finishRoute(Route r, int now) {
        if (!r.arrow.isRemoved()) {
            r.arrow.setNoGravity(false);
        }
        for (ItemEntity c : r.coins) {
            if (!c.isRemoved()) {
                c.discard();
            }
        }
        if (r.hits == 0) {
            getState(r.owner).cooldownUntil = now + COOLDOWN_TICKS;
        }
    }

    private static LivingEntity findEnemy(ServerLevel level, AbstractArrow arrow) {
        Entity owner = arrow.getOwner();
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        List<LivingEntity> list = level.getEntitiesOfClass(LivingEntity.class,
                arrow.getBoundingBox().inflate(ENEMY_SEARCH_RADIUS),
                e -> e.isAlive() && e instanceof Enemy && e != owner);
        for (LivingEntity e : list) {
            double d = e.distanceToSqr(arrow);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    // ===== Монеты в воздухе =====
    private static void tickCoins(MinecraftServer server, int now) {
        Iterator<Map.Entry<UUID, PlayerState>> it = STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PlayerState> entry = it.next();
            PlayerState st = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());

            if (player == null) {
                for (Coin c : st.coins) {
                    c.entity.discard();
                }
                it.remove();
                continue;
            }

            Iterator<Coin> ci = st.coins.iterator();
            while (ci.hasNext()) {
                Coin c = ci.next();
                ItemEntity e = c.entity;
                if (e.isRemoved()) {
                    ci.remove();
                    st.expired = true;
                    continue;
                }
                ServerLevel level = (ServerLevel) e.level();
                int age = now - c.spawnTick;

                if (age >= HANG_TICKS + FALL_TICKS) {
                    Vec3 p = e.position();
                    level.sendParticles(ParticleTypes.POOF, p.x, p.y + 0.1, p.z, 4, 0.1, 0.1, 0.1, 0.01);
                    e.discard();
                    ci.remove();
                    st.expired = true;
                    continue;
                }
                if (age >= HANG_TICKS) {
                    if (!c.falling) {
                        c.falling = true;
                        e.setNoGravity(false);
                    }
                } else if (age < TOSS_TICKS) {
                    e.setDeltaMovement(c.velocity.scale(1.0 - (double) age / TOSS_TICKS));
                } else {
                    e.setDeltaMovement(Vec3.ZERO);
                    if (now % 2 == 0) {
                        Vec3 p = e.position();
                        level.sendParticles(ParticleTypes.END_ROD, p.x, p.y + 0.25, p.z, 1, 0.0, 0.0, 0.0, 0.0);
                    }
                }
            }

            // Монеты пропали без выстрела -> тоже кулдаун
            if (st.expired && st.coins.isEmpty()) {
                st.cooldownUntil = now + COOLDOWN_TICKS;
                st.expired = false;
            }
            if (st.coins.isEmpty() && st.cooldownUntil <= now) {
                it.remove();
            }
        }
    }

    // ===== Общий тик =====
    public static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        processPendingArrows();
        tickRoutes(now);
        tickCoins(server, now);
    }
}
