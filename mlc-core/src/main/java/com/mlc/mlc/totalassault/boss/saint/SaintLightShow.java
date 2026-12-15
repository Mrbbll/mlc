package com.mlc.mlc.totalassault.boss.saint;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/** 只向挑战者发射短时轨迹，所有坐标和伤害共用同一个施法时钟。 */
final class SaintLightShow {
    private static final Color LILAC = Color.fromRGB(185, 143, 255);
    private static final Color GOLD = Color.fromRGB(255, 193, 62);
    private static final double HALF_BAND = 1.25;
    private static final int ACTIVE_TICKS = 24;
    private static final int PERIOD = ACTIVE_TICKS + 3;
    static final int DURATION = 3 * PERIOD - 1;
    private final Player player;

    SaintLightShow(Player player) {
        this.player = player;
    }

    private void trail(Location from, Location to, Color color, int ticks) {
        player.spawnParticle(Particle.TRAIL, from, 1, 0, 0, 0, 0, new Particle.Trail(to, color, ticks));
    }

    static int ringRadius(int tick) {
        return tick >= 0 && tick < DURATION && tick % PERIOD < ACTIVE_TICKS ? (tick / PERIOD + 1) * 4 : 0;
    }

    boolean ring(int tick, Location center, Location here) {
        int radius = ringRadius(tick);
        if (radius == 0) return false;
        int age = tick % PERIOD;
        // 两侧星点沿边界反向转动，最后三刻向环心线收束，随后留三刻空档。
        if (age % 4 == 0) {
            int count = 3 * (radius * 3 + 4);
            double step = 2 * Math.PI / count;
            boolean flare = age == ACTIVE_TICKS - 4;
            for (int i = 0; i < count; i++) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    double angle = (i + sign * age / 4.0) * step;
                    double edge = radius + sign * HALF_BAND;
                    Location start = radial(center, edge, angle, .2);
                    Location end = flare ? radial(center, radius, angle, .8)
                            : radial(center, edge, angle + sign * step, .2);
                    trail(start, end, flare ? GOLD : LILAC, flare ? 3 : 4);
                }
            }
            if (flare) player.playSound(center, "minecraft:block.amethyst_cluster.hit", 1, 1 + radius / 20f);
        }
        if (age != ACTIVE_TICKS - 1) return false;
        player.playSound(center, "minecraft:block.amethyst_cluster.break", 1, .9f);
        return Math.abs(Math.hypot(here.getX() - center.getX(), here.getZ() - center.getZ()) - radius) <= HALF_BAND;
    }

    private static Location radial(Location center, double radius, double angle, double height) {
        return center.clone().add(radius * Math.cos(angle), height, radius * Math.sin(angle));
    }
}
