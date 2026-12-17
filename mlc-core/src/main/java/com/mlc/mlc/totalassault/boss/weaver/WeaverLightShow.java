package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.boss.BossVisual;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/** 入场演出、对白和战斗特效。 */
final class WeaverLightShow {
    private static final Color SILVER = Color.fromRGB(225, 248, 255);
    private static final Color CYAN = Color.fromRGB(116, 195, 213);
    private static final Color AMBER = Color.fromRGB(245, 158, 58);
    private static final Color MOSS = Color.fromRGB(138, 211, 86);
    private static final double TAU = 2 * Math.PI;

    private WeaverLightShow() {}

    private static void trail(Player viewer, Location start, Location end, Color tint, int ticks) {
        viewer.spawnParticle(Particle.TRAIL, start, 1, 0, 0, 0, 0, new Particle.Trail(end, tint, ticks));
    }

    static void tether(Player viewer, Location start, Location end, int tick) {
        Vector axis = end.toVector().subtract(start.toVector());
        double distance = axis.length();
        if (distance < .01) return;
        axis.normalize();
        Vector side = new Vector(-axis.getZ(), 0, axis.getX());
        if (side.lengthSquared() < .001) side = new Vector(1, 0, 0);
        side.normalize();
        Vector up = axis.clone().crossProduct(side);
        int count = Math.clamp((int) Math.ceil(distance * 1.6), 8, 32);
        for (int strand = 0; strand < 3; strand++) {
            Location previous = start;
            for (int i = 1; i <= count; i++) {
                double u = (double) i / count;
                double angle = TAU * (strand / 3.0 + u * 3) + tick * .36;
                double r = .17 * Math.sin(Math.PI * u);
                Location point = WeaverSkills.between(start, end, u)
                        .add(side.clone().multiply(r * Math.cos(angle))).add(up.clone().multiply(r * Math.sin(angle)));
                trail(viewer, point, previous, strand == 0 ? CYAN : SILVER, 2);
                previous = point;
            }
        }
    }

    static void slipstream(Player viewer, Location from, Location to, boolean dive) {
        Vector delta = to.toVector().subtract(from.toVector());
        Vector side = new Vector(-delta.getZ(), 0, delta.getX());
        if (side.lengthSquared() < .001) return;
        side.normalize();
        for (int sign = -1; sign <= 1; sign += 2) {
            for (int i = 0; i < 3; i++) {
                Vector offset = side.clone().multiply(sign * (1.05 + i * .22)).setY(.65 + .28 * i);
                Location head = to.clone().add(offset);
                Location tail = from.clone().add(offset).subtract(delta.clone().multiply(.65));
                trail(viewer, head, tail, i == 1 ? (dive ? CYAN : AMBER) : SILVER, 4);
            }
            viewer.spawnParticle(Particle.SMALL_GUST, from.clone().add(side.clone().multiply(sign)).add(0, .6, 0),
                    1, .12, .1, .12, 0);
        }
    }

    static void impact(Player viewer, Location center) {
        for (int i = 0; i < 20; i++) {
            double a = i * TAU / 20;
            Location edge = center.clone().add(1.8 * Math.cos(a), .25, 1.8 * Math.sin(a));
            trail(viewer, center.clone().add(0, .25, 0), edge, SILVER, 4);
            if (i % 2 == 0) viewer.spawnParticle(Particle.SMALL_GUST, edge, 1, 0, 0, 0, 0);
        }
        viewer.playSound(center, "minecraft:entity.breeze.wind_burst", .85f, .75f);
    }

    static void rune(Player viewer, Block base, int tick) {
        if (base.getType() != Material.MOSSY_STONE_BRICKS) return;
        Location c = base.getLocation().add(.5, .5, .5);
        // 对面同步闪动，每次只点亮一对柱面。
        int layer = tick / 12 % 3;
        if (base.getRelative(0, layer, 0).getType() != Material.MOSSY_STONE_BRICKS) return;
        c.add(0, layer, 0);
        for (int sign = -1; sign <= 1; sign += 2) {
            boolean x = (tick / 12) % 2 == 0;
            Location face = c.clone().add(x ? .53 * sign : 0, 0, x ? 0 : .53 * sign);
            Vector across = x ? new Vector(0, 0, .22) : new Vector(.22, 0, 0);
            for (int arm = -1; arm <= 1; arm += 2) {
                Location tip = face.clone().add(across.clone().multiply(arm));
                trail(viewer, face.clone().add(0, .33, 0), tip, AMBER, 6);
                trail(viewer, tip, face.clone().add(0, -.33, 0), MOSS, 6);
            }
        }
    }

    static void bud(Location at, List<BlockDisplay> parts) {
        parts.add(BossVisual.block(at, Material.MOSS_BLOCK, .2f, .08f, .2f));
        for (int i = 0; i < 6; i++) {
            parts.add(BossVisual.block(at, i % 2 == 0 ? Material.PINK_CONCRETE : Material.MAGENTA_CONCRETE,
                    .08f, .1f, .08f));
        }
        parts.add(BossVisual.block(at, Material.SHROOMLIGHT, .08f, .1f, .08f));
    }

    static void grow(List<BlockDisplay> parts, int age) {
        if (parts.size() != 8) return;
        if (age == 1) {
            BossVisual.shape(parts.getFirst(), 0, 0, 0, .24f, 1.32f, .24f, 7);
            for (int i = 1; i < 8; i++) BossVisual.shape(parts.get(i), 0, 1.24f, 0, .32f, .55f, .32f, 7);
        } else if (age == 8) {
            for (int i = 0; i < 6; i++) {
                double a = i * TAU / 6;
                BossVisual.shape(parts.get(i + 1), (float) Math.cos(a) * .48f, 1.22f + .1f * (i % 2),
                        (float) Math.sin(a) * .48f, .49f, .22f, .49f, 8);
            }
            BossVisual.shape(parts.getLast(), 0, 1.38f, 0, .48f, .4f, .48f, 8);
        }
    }

    static void debris(Player player, Location at, Material material, int count) {
        player.spawnParticle(Particle.BLOCK, at.clone().add(0, .22, 0), count, .55, .15, .55, .08,
                material.createBlockData());
    }

    static void intro(Player viewer, Location center, RuinsWeaver.Model body, int t) {
        if (t == 1) viewer.playSound(center, "minecraft:block.beacon.activate", 1.3f, .55f);
        if (t <= 58 && t % 3 == 0) {
            Location flower = body.bonePoint("bloom", center.clone().add(0, 2, 0));
            for (int i = 0; i < 4; i++) {
                double angle = t * .09 + i * Math.PI / 2;
                Location edge = center.clone().add(3 * Math.cos(angle), .12, 3 * Math.sin(angle));
                viewer.spawnParticle(Particle.TRAIL, edge, 1, 0, 0, 0, 0,
                        new Particle.Trail(flower, Color.fromRGB(170, 225, 99), 9));
            }
        }
        if (t == 73) {
            viewer.playSound(center, "minecraft:entity.ravager.roar", 1.2f, .7f);
            WeaverLightShow.impact(viewer, center);
            viewer.spawnParticle(Particle.SPORE_BLOSSOM_AIR, center.add(0, 1.5, 0), 32, 1.6, .65, 1.6, .02);
        }
    }
}
