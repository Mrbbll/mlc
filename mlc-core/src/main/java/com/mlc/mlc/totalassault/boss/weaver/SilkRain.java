package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.boss.BossTelegraph;
import com.mlc.mlc.totalassault.boss.BossVisual;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** 一次出战独有的落丝和束缚。只移动展示实体，玩家下坠使用速度。 */
final class SilkRain {
    static final int WAVES = 5, COUNT = 8, ROOT_TICKS = 200;
    private static final int INTERVAL = 20, WARNING = 12, FALL = 16;
    private static final double HALF = .75;
    private static final Vector DOWN = new Vector(0, -1, 0);
    private record Drop(Location top, Location bottom, BlockDisplay model, int born) {}
    private final List<Drop> drops = new ArrayList<>();
    private BlockDisplay cocoon;
    private int tick, caughtAt, releaseAt;

    static boolean waveAt(int offset) {
        return offset >= 0 && offset < WAVES * INTERVAL && offset % INTERVAL == 0;
    }

    boolean falling() { return cocoon != null && releaseAt == 0; }
    boolean rooted(int age) { return cocoon != null && age < releaseAt; }
    boolean bound(int age) { return falling() || rooted(age); }

    void wave(Player player, Location boss, double radius) {
        var random = ThreadLocalRandom.current();
        Location feet = player.getLocation();
        double rotation = random.nextDouble(Math.PI * 2);
        player.playSound(feet, "minecraft:entity.breeze.shoot", 1f, .65f);
        for (int i = 0; i < COUNT; i++) {
            // 一束靠近锁定点，其余分散在周围扇区，预警后不再追踪。
            double angle = rotation + (i + random.nextDouble()) * Math.PI * 2 / COUNT;
            double r = i == 0 ? random.nextDouble(.9) : random.nextDouble(1.7, radius);
            Location probe = feet.clone().add(r * Math.cos(angle), .5, r * Math.sin(angle));
            var world = probe.getWorld();
            var ground = world.rayTraceBlocks(probe, DOWN, 32, FluidCollisionMode.NEVER, true);
            if (ground == null) continue;
            Location bottom = ground.getHitPosition().toLocation(world);
            var ceiling = world.rayTraceBlocks(probe, new Vector(0, 1, 0), 8, FluidCollisionMode.NEVER, true);
            double height = ceiling == null ? 8 : ceiling.getHitPosition().getY() - probe.getY() - .8;
            if (height <= 0) continue;
            Location top = probe.clone().add(0, height, 0);
            BlockDisplay model = BossVisual.block(top, Material.COBWEB, 1.5f, .8f, 1.5f);
            drops.add(new Drop(top, bottom, model, tick));
            player.spawnParticle(Particle.TRAIL, boss.clone().add(0, 1, 0), 1, 0, 0, 0, 0,
                    new Particle.Trail(top, Color.fromRGB(185, 235, 255), 6));
            BossTelegraph.ring(player, bottom, HALF, BossTelegraph.WEB);
        }
    }

    static boolean touches(Location from, Location to, BoundingBox player) {
        return player.overlaps(new BoundingBox(to.getX() - HALF, to.getY(), to.getZ() - HALF,
                to.getX() + HALF, from.getY() + .8, to.getZ() + HALF));
    }

    void tick(Player player, int age) {
        tick = age;
        if (cocoon != null && releaseAt != 0 && age >= releaseAt) {
            player.playSound(player.getLocation(), "minecraft:block.cobweb.break", 1f, 1.25f);
            release();
        }
        for (var it = drops.iterator(); it.hasNext();) {
            Drop drop = it.next();
            int step = age - drop.born - WARNING;
            if (step <= 0) {
                if (step % 4 == 0) BossTelegraph.ring(player, drop.bottom, HALF, BossTelegraph.WEB);
                continue;
            }
            Location from = WeaverSkills.between(drop.top, drop.bottom, (step - 1.0) / FALL);
            Location to = WeaverSkills.between(drop.top, drop.bottom, step / (double) FALL);
            drop.model.teleport(to);
            if (step % 2 == 0) player.spawnParticle(Particle.SNOWFLAKE, to, 2, .3, .15, .3, 0);
            if (cocoon == null && touches(from, to, player.getBoundingBox())) {
                it.remove();
                cocoon = drop.model;
                caughtAt = age;
                BossVisual.shape(cocoon, 0, 0, 0, 1.35f, 1.2f, 1.35f, 2);
                player.playSound(player.getLocation(), "minecraft:block.cobweb.place", 1.3f, .65f);
            } else if (step >= FALL) {
                it.remove();
                drop.model.remove();
                player.spawnParticle(Particle.SNOWFLAKE, to, 7, .4, .1, .4, .03);
            }
        }
        if (cocoon == null) return;
        Location feet = player.getLocation();
        feet.setYaw(0);
        feet.setPitch(0);
        if (falling()) {
            cocoon.teleport(feet);
            if (player.collidesAt(feet.clone().subtract(0, .04, 0))) {
                releaseAt = age + ROOT_TICKS;
                player.playSound(feet, "minecraft:block.slime_block.fall", 1f, .6f);
            } else if (age - caughtAt >= 100) {
                // 虚空或长期无法落地时不永久锁住玩家。
                release();
                return;
            }
        }
        player.setFallDistance(0);
        if (falling()) player.setVelocity(new Vector(0, -.65, 0));
        else if (player.getVelocity().getY() > 0) player.setVelocity(new Vector());
        if (age % 5 == 0) player.spawnParticle(Particle.SNOWFLAKE, feet.clone().add(0, .4, 0), 5, .32, .25, .32, 0);
    }

    void clearDrops() {
        for (Drop drop : drops) drop.model.remove();
        drops.clear();
    }

    private void release() {
        if (cocoon != null) cocoon.remove();
        cocoon = null;
        releaseAt = 0;
    }

    void clear() {
        clearDrops();
        release();
    }
}
