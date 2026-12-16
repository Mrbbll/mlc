package com.mlc.mlc.totalassault.boss.saint;

import com.mlc.mlc.totalassault.boss.BossArea;
import com.mlc.mlc.totalassault.boss.BossVisual;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/** 只向挑战者发射短时轨迹，所有坐标和伤害共用同一个施法时钟。 */
final class SaintLightShow {
    private static final Color LILAC = Color.fromRGB(185, 143, 255);
    private static final Color GOLD = Color.fromRGB(255, 193, 62);
    private static final Color IVORY = Color.fromRGB(255, 248, 210);
    static final int CROSS_LENGTH = 15;
    static final int CROSS_HALF_WIDTH = 2;
    static final int CROSS_IMPACT = 30;
    private static final double HALF_BAND = 1.25;
    private static final int ACTIVE_TICKS = 24;
    private static final int PERIOD = ACTIVE_TICKS + 3;
    static final int DURATION = 3 * PERIOD - 1;
    private final Player player;
    private final BossArea sigil = new BossArea();

    void clearSigil() { sigil.clear(); }

    SaintLightShow(Player player) {
        this.player = player;
    }

    private void trail(Location from, Location to, Color color, int ticks) {
        player.spawnParticle(Particle.TRAIL, from, 1, 0, 0, 0, 0, new Particle.Trail(to, color, ticks));
    }

    private static final Color VOID = Color.fromRGB(49, 13, 82);
    private static final Color VIOLET = Color.fromRGB(144, 48, 222);
    private static final double TAU = 2 * Math.PI;
    private final List<BlockDisplay> bars = new ArrayList<>();

    void gravity(Location c, int tick, int impact) {
        if (tick >= impact) return;
        boolean collapse = tick >= impact - 8;
        for (int arm = 0; arm < 5; arm++) {
            double angle = arm * TAU / 5 + tick * .15;
            for (int j = 0; j < 5; j++) {
                double r = (5 - j) * (collapse ? .65 : 1.25);
                double a = angle + j * .52;
                Location from = radial(c, r, a, .25 + .16 * j);
                Location to = collapse ? c.clone().add(0, 1, 0)
                        : radial(c, r - 1.25, a + .52, .41 + .16 * j);
                trail(from, to, (j + arm) % 2 == 0 ? VOID : VIOLET, Math.min(4, impact - tick));
            }
        }
        if (collapse) player.spawnParticle(Particle.REVERSE_PORTAL, c.clone().add(0, 1, 0), 12, .45, .5, .45, .07);
    }

    void afterimage(Location c) {
        for (int i = 0; i < 24; i++) {
            double angle = i * TAU / 24;
            double y = .2 + i % 6 * .4;
            trail(radial(c, .3, angle, y), radial(c, 1.6, angle, y + .4), LILAC, 6);
        }
        player.spawnParticle(Particle.WITCH, c.clone().add(0, 1.2, 0), 26, .28, .75, .28, .08);
    }

    void blinkImpact(Location c) {
        for (int i = 0; i < 32; i++) {
            double a = TAU * i / 32;
            trail(radial(c, .25, a, .14), radial(c, 3, a, .14), IVORY, 5);
            if (i % 2 == 0) player.spawnParticle(Particle.SMALL_GUST, radial(c, 1.5, a, .2),
                    0, Math.cos(a), 0, Math.sin(a), .24);
        }
    }

    void prayer(Location c, double remaining, int tick) {
        double radius = 1.05 + 1.35 * Math.clamp(remaining, 0, 1);
        for (int band = -1; band <= 1; band++) {
            for (int i = 0; i < 16; i++) {
                double a = i * TAU / 16 + tick * .07;
                double b = a + TAU / 16;
                trail(radial(c, radius, a, 1.5 + band * Math.sin(a) * 1.1),
                        radial(c, radius, b, 1.5 + band * Math.sin(b) * 1.1), band == 0 ? IVORY : GOLD, 3);
            }
        }
    }

    void shatter(Location c, Color color) {
        player.playSound(c, "minecraft:block.glass.break", 1, 1.25f);
        player.spawnParticle(Particle.CRIT, c.clone().add(0, 1.4, 0), 20, .65, .75, .65, .15);
        for (int i = 0; i < 24; i++) {
            double a = TAU * i / 24;
            trail(radial(c, .8, a, 1.4), radial(c, 2 + i % 3 * .5, a, .15 + i % 7 * .5), color, 6);
        }
    }

    void breakShield(Location c) { shatter(c, GOLD); }

    void prison(Location c, double radius) {
        for (int i = 0; i < 10; i++) {
            bars.add(BossVisual.block(radial(c, radius, i * TAU / 10, 0),
                    Material.PEARLESCENT_FROGLIGHT, .115f, 4f, .115f));
        }
    }

    void chains(Location c, double radius, int tick) {
        for (int i = 0; i < 10; i++) {
            for (int band = 0; band < 2; band++) {
                double y = .85 + band * 1.65;
                Location a = radial(c, radius, i * TAU / 10, y);
                Location b = radial(c, radius, (i + 1) * TAU / 10, y);
                trail(band == 0 ? a : b, band == 0 ? b : a, (i + tick / 3) % 2 == 0 ? GOLD : IVORY, 4);
            }
        }
    }

    void clearPrison() {
        bars.forEach(BlockDisplay::remove);
        bars.clear();
    }

    void dome(Location c, int tick) {
        for (int i = 0; i < 12; i++) {
            double angle = TAU * i / 12 + tick * .012;
            for (int j = 0; j < 4; j++) {
                double a = j * Math.PI / 8, b = a + Math.PI / 8;
                trail(radial(c, 2 * Math.cos(a), angle, .1 + 2.8 * Math.sin(a)),
                        radial(c, 2 * Math.cos(b), angle, .1 + 2.8 * Math.sin(b)), GOLD, 4);
            }
        }
    }

    void awaken(Location c, int tick) {
        double r = Math.min(1.35, .12 + tick * .06);
        for (int i = 0; i < 18; i++) {
            double a = TAU * i / 18 + tick * .08;
            trail(radial(c, r, a, 3.35), radial(c, r, a + TAU / 18, 3.35), GOLD, 3);
        }
        for (int i = 0; i < 4; i++) {
            double a = tick * .19 + i * TAU / 4;
            Location end = radial(c, 1.4, a + .6, 3.6);
            for (int j = -1; j <= 1; j++)
                trail(radial(c, 2.2, a + .08 * j, .25 + .2 * Math.abs(j)), end, j == 0 ? IVORY : GOLD, 12);
        }
    }

    void mirror(Location c, int age) {
        if (age == 12) { shatter(c, LILAC); return; }
        double facing = Math.atan2(player.getLocation().getZ() - c.getZ(), player.getLocation().getX() - c.getX());
        double axis = facing + Math.PI / 2;
        for (int i = 0; i < 32; i++) {
            double a = i * TAU / 32, b = a + TAU / 32;
            trail(radial(c, 1.12 * Math.cos(a), axis, 1.6 + 1.6 * Math.sin(a)),
                    radial(c, 1.12 * Math.cos(b), axis, 1.6 + 1.6 * Math.sin(b)), i % 2 == 0 ? LILAC : IVORY, 3);
        }
    }

    private static Location arm(Location center, int side, double along, double across, double height) {
        return switch (side) {
            case 0 -> center.clone().add(along, height, across);
            case 1 -> center.clone().add(-across, height, along);
            case 2 -> center.clone().add(-along, height, -across);
            default -> center.clone().add(across, height, -along);
        };
    }

    private void cue(String sound, float volume, float pitch) {
        player.playSound(player.getLocation(), sound, SoundCategory.HOSTILE, volume, pitch);
    }

    void crossWarning(int tick, Location center) {
        boolean textured = sigil.show(center, "saint/cross_burst/sigil", 2 * CROSS_LENGTH, 0);
        int life = Math.min(3, CROSS_IMPACT - tick);
        double front = CROSS_LENGTH * (1 - tick / (double) CROSS_IMPACT);
        double next = CROSS_LENGTH * (1 - (tick + life) / (double) CROSS_IMPACT);
        for (int side = 0; side < 4; side++) {
            if (!textured) {
                // 两侧金线贴地流向内角，端点封口，四个斜角留空。
                for (int sign = -1; sign <= 1; sign += 2) {
                    int edge = sign * CROSS_HALF_WIDTH;
                    for (int r = CROSS_LENGTH; r > CROSS_HALF_WIDTH; r--) {
                        trail(arm(center, side, r, edge, .18), arm(center, side, r - 1, edge, .18), GOLD, life);
                    }
                }
                for (int w = -CROSS_HALF_WIDTH; w < CROSS_HALF_WIDTH; w++) {
                    trail(arm(center, side, CROSS_LENGTH, w, .18),
                            arm(center, side, CROSS_LENGTH, w + 1, .18), IVORY, life);
                }
            }
            // 白色箭头在引爆瞬间抵达中心。
            for (int i = -3; i <= 3; i++) {
                double back = Math.abs(i) * .35;
                trail(arm(center, side, Math.min(CROSS_LENGTH, front + back), i * .5, .45),
                        arm(center, side, Math.min(CROSS_LENGTH, next + back), i * .5, .45), IVORY, life);
            }
        }
    }

    void crossBurst(Location center) {
        cue("minecraft:block.bell.resonate", 1, .85f);
        cue("minecraft:entity.lightning_bolt.impact", 1, .78f);
        cue("minecraft:entity.generic.explode", .65f, .92f);
        for (int side = 0; side < 4; side++) {
            for (int r = 1; r <= CROSS_LENGTH; r++) {
                double height = r % 5 == 0 ? 6.5 : 3.0;
                Location foot = arm(center, side, r, 0, .15);
                trail(foot, foot.clone().add(0, height, 0), IVORY, 9);
                if (r % 5 == 0) {
                    player.spawnParticle(Particle.GUST, foot.clone().add(0, .5, 0), 1, 0, 0, 0, 0);
                    player.spawnParticle(Particle.FIREWORK, foot, 0, 0, 1, 0, .55);
                }
                for (int sign = -1; sign <= 1; sign += 2) {
                    trail(foot, arm(center, side, r, sign * CROSS_HALF_WIDTH, 1.45), GOLD, 6);
                }
            }
        }
        player.spawnParticle(Particle.END_ROD, center.clone().add(0, .6, 0), 16, .22, .45, .22, .12);
        for (int i = 0; i < 8; i++) {
            trail(radial(center, .65, i * Math.PI / 4, .15), center.clone().add(0, 8, 0), GOLD, 10);
        }
    }

    static int ringRadius(int tick) {
        return tick >= 0 && tick < DURATION && tick % PERIOD < ACTIVE_TICKS ? (tick / PERIOD + 1) * 4 : 0;
    }

    boolean ring(int tick, Location center, Location here) {
        int radius = ringRadius(tick);
        if (radius == 0) return false;
        int age = tick % PERIOD;
        if (age == 0) cue("minecraft:block.amethyst_block.chime", .9f, .7f + radius * .05f);
        boolean textured = sigil.show(center, "saint/star_ring/orbit_" + radius, 2 * (radius + HALF_BAND), 0);
        if (age == 1) sigil.rotate(radius == 8 ? -.95f : .95f, ACTIVE_TICKS - 5);
        if (age == ACTIVE_TICKS - 4) sigil.replace("saint/star_ring/flare_" + radius);
        // 两侧星点沿边界反向转动，最后三刻向环心线收束，随后留三刻空档。
        if (age % 4 == 0) {
            int count = textured ? radius + 8 : 2 * (radius * 3 + 4);
            double step = 2 * Math.PI / count;
            boolean flare = age == ACTIVE_TICKS - 4;
            for (int i = 0; i < count; i++) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    double angle = (i + sign * age / 4.0) * step;
                    double edge = radius + sign * HALF_BAND;
                    Location start = radial(center, edge, angle, .2);
                    Location end = flare ? radial(center, radius, angle, 1.6)
                            : radial(center, edge, angle + sign * step, .2);
                    trail(start, end, flare ? GOLD : LILAC, flare ? 3 : 4);
                }
            }
            if (flare) cue("minecraft:block.amethyst_cluster.hit", 1, 1 + radius / 20f);
        }
        if (age != ACTIVE_TICKS - 1) return false;
        sigil.clear();
        cue("minecraft:block.amethyst_cluster.break", 1, .85f);
        cue("minecraft:entity.generic.explode", .85f, 1.15f - radius * .04f);
        // 引爆光束在环间的三刻空档内收尾，保持下一环的轮廓清晰。
        int rays = radius * 3;
        for (int i = 0; i < rays; i++) {
            double a = TAU * i / rays;
            Location base = radial(center, radius, a, .18);
            trail(base, radial(center, radius, a, i % 2 == 0 ? 4.2 : 2.5), IVORY, 3);
            for (int sign = -1; sign <= 1; sign += 2) {
                trail(base, radial(center, radius + sign * HALF_BAND, a, 1.4), GOLD, 3);
            }
        }
        return Math.abs(Math.hypot(here.getX() - center.getX(), here.getZ() - center.getZ()) - radius) <= HALF_BAND;
    }

    private static Location radial(Location center, double radius, double angle, double height) {
        return center.clone().add(radius * Math.cos(angle), height, radius * Math.sin(angle));
    }
}
