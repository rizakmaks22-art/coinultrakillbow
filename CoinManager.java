package com.coinshot;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public final class CoinManager {
    static final int MAX_COINS = 3;
    static final int COIN_LIFETIME = 60;      // 3 секунды
    static final int COOLDOWN = 2400;         // 2 минуты
    static final double BASE_DAMAGE = 6.0;
    static final double DAMAGE_PER_COIN = 4.0;

    static class Coin {
        ItemEntity entity;
        Vec3 pos;
        long expire;
        boolean alive = true;
        boolean claimed = false;
    }

    static class State {
        List<Coin> coins = new ArrayList<>();
        long cooldownUntil = 0;
        boolean cooldownStarted = false;
    }

    static class Chase {
        Projectile arrow;
        ServerPlayer owner;
        List<Coin> queue = new ArrayList<>();
        int passed = 0;
        LivingEntity target;
        long born;
    }

    private static final Map<UUID, State> states = new HashMap<>();
    private static final List<Chase> chases = new ArrayList<>();
    private static final List<Projectile> pending = new ArrayList<>();

    private CoinManager() {}

    // ---------- бросок монеты ----------
    public static void tryToss(ServerPlayer player) {
        if (!player.getMainHandItem().is(Items.BOW)) return;
        if (!hasCoin(player)) return;

        MinecraftServer server = player.level().getServer();
        long now = server.getTickCount();
        State st = states.computeIfAbsent(player.getUUID(), k -> new State());

        st.coins.removeIf(c -> !c.alive);

        if (now < st.cooldownUntil) {
            long sec = (st.cooldownUntil - now + 19) / 20;
            player.displayClientMessage(Component.literal("Монета на перезарядке: " + sec + " c"), true);
            return;
        }
        if (st.coins.size() >= MAX_COINS) return;
        if (st.coins.isEmpty()) st.cooldownStarted = false;

        ServerLevel level = (ServerLevel) player.level();
        Vec3 look = player.getLookAngle();
        Vec3 pos = player.getEyePosition().add(look.scale(3.0)).add(0, 0.3, 0);

        ItemEntity e = new ItemEntity(level, pos.x, pos.y, pos.z, new ItemStack(CoinShot.COIN));
        e.setNoGravity(true);
        e.setDeltaMovement(Vec3.ZERO);
        e.setNeverPickUp();
        e.setUnlimitedLifetime();
        e.setGlowingTag(true);
        level.addFreshEntity(e);

        Coin coin = new Coin();
        coin.entity = e;
        coin.pos = pos;
        coin.expire = now + COIN_LIFETIME;
        st.coins.add(coin);

        float pitch = 1.2f + 0.2f * st.coins.size();
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, pitch);
    }

    private static boolean hasCoin(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(CoinShot.COIN)) return true;
        }
        return false;
    }

    // ---------- стрела появилась ----------
    public static void onEntityLoad(Entity entity) {
        if (entity.getType() == EntityType.ARROW && entity instanceof Projectile p) {
            pending.add(p);
        }
    }

    // ---------- тик сервера ----------
    public static void tick(MinecraftServer server) {
        long now = server.getTickCount();

        // 1. новые стрелы -> погоня
        for (Projectile arrow : pending) {
            if (arrow.isRemoved()) continue;
            if (!(arrow.getOwner() instanceof ServerPlayer sp)) continue;
            State st = states.get(sp.getUUID());
            if (st == null) continue;
            List<Coin> free = new ArrayList<>();
            for (Coin c : st.coins) if (c.alive && !c.claimed) free.add(c);
            if (free.isEmpty()) continue;
            Chase ch = new Chase();
            ch.arrow = arrow;
            ch.owner = sp;
            ch.born = now;
            for (Coin c : free) { c.claimed = true; ch.queue.add(c); }
            arrow.setNoGravity(true);
            chases.add(ch);
        }
        pending.clear();

        // 2. монеты: заморозка и исчезновение
        for (State st : states.values()) {
            Iterator<Coin> it = st.coins.iterator();
            while (it.hasNext()) {
                Coin c = it.next();
                if (!c.alive || c.entity.isRemoved()) {
                    c.alive = false;
                    it.remove();
                    continue;
                }
                if (now >= c.expire && !c.claimed) {
                    c.entity.discard();
                    c.alive = false;
                    it.remove();
                    if (!st.cooldownStarted) {
                        st.cooldownStarted = true;
                        st.cooldownUntil = now + COOLDOWN;
                    }
                    continue;
                }
                c.entity.setDeltaMovement(Vec3.ZERO);
            }
        }

        // 3. погоня стрел
        Iterator<Chase> cit = chases.iterator();
        while (cit.hasNext()) {
            Chase c = cit.next();
            Projectile a = c.arrow;
            if (a.isRemoved() || now - c.born > 200) {
                for (Coin coin : c.queue) coin.claimed = false;
                cit.remove();
                continue;
            }
            if (!(a.level() instanceof ServerLevel level)) { cit.remove(); continue; }

            while (!c.queue.isEmpty() && !c.queue.get(0).alive) c.queue.remove(0);

            Coin next = null;
            Vec3 target;
            if (!c.queue.isEmpty()) {
                next = c.queue.get(0);
                target = next.pos;
            } else {
                if (c.target == null || !c.target.isAlive()) c.target = findEnemy(level, a);
                if (c.target == null) {
                    a.setNoGravity(false);
                    cit.remove();
                    continue;
                }
                target = c.target.position().add(0, c.target.getBbHeight() * 0.5, 0);
            }

            Vec3 diff = target.subtract(a.position());
            double speed = Math.max(1.8, a.getDeltaMovement().length());
            double dist = diff.length();

            if (next != null) {
                if (dist <= Math.max(1.5, speed)) {
                    a.setPos(target.x, target.y, target.z);
                    next.alive = false;
                    next.entity.discard();
                    c.queue.remove(0);
                    c.passed++;
                    State st = states.get(c.owner.getUUID());
                    if (st != null && !st.cooldownStarted) {
                        st.cooldownStarted = true;
                        st.cooldownUntil = now + COOLDOWN;
                    }
                    level.sendParticles(ParticleTypes.CRIT, target.x, target.y, target.z, 12, 0.2, 0.2, 0.2, 0.1);
                    level.playSound(null, target.x, target.y, target.z,
                            SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.0f + 0.25f * c.passed);
                    continue;
                }
            } else {
                if (dist <= Math.max(1.5, speed) || c.target.getBoundingBox().inflate(0.5).contains(a.position())) {
                    float dmg = (float) (BASE_DAMAGE + DAMAGE_PER_COIN * c.passed);
                    c.target.hurtServer(level, level.damageSources().playerAttack(c.owner), dmg);
                    level.sendParticles(ParticleTypes.CRIT, target.x, target.y, target.z, 20, 0.3, 0.3, 0.3, 0.2);
                    level.playSound(null, target.x, target.y, target.z,
                            SoundEvents.ARROW_HIT_PLAYER, SoundSource.PLAYERS, 1.0f, 1.0f);
                    a.discard();
                    cit.remove();
                    continue;
                }
            }

            a.setDeltaMovement(diff.normalize().scale(speed));
        }
    }

    private static LivingEntity findEnemy(ServerLevel level, Projectile arrow) {
        List<LivingEntity> list = level.getEntitiesOfClass(
                LivingEntity.class,
                arrow.getBoundingBox().inflate(40),
                e -> e instanceof Enemy && e.isAlive());
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (LivingEntity e : list) {
            double d = e.distanceToSqr(arrow);
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }
}
