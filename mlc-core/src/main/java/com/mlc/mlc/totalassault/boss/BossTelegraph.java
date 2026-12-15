package com.mlc.mlc.totalassault.boss;

import com.mlc.mlc.totalassault.TaText;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/** 仅向本次挑战者显示。伤害边界固定，倒计时和其他装饰在边界内绘制。 */
public final class BossTelegraph {
    private BossTelegraph() {}

    public static final Particle.DustOptions DANGER = new Particle.DustOptions(Color.fromRGB(255, 68, 38), 1.2f);
    public static final Particle.DustOptions WEB = new Particle.DustOptions(Color.fromRGB(95, 215, 255), 1.15f);
    public static final Particle.DustOptions SPORES = new Particle.DustOptions(Color.fromRGB(193, 90, 255), 1.2f);

    public static void cast(Player player, String name, String skill) {
        player.sendActionBar(TaText.line("<#ffd166>" + name + " <#aab8b0>» <white><bold>" + skill));
    }

    public static void ring(Player player, Location center, double radius, Particle.DustOptions color) {
        arc(player, center, radius, 0, 2 * Math.PI, color);
    }

    public static void arc(Player player, Location center, double radius, double start, double span,
                           Particle.DustOptions color) {
        int steps = Math.clamp((int) Math.ceil(radius * span / .95), 6, 72);
        for (int i = 0; i < steps; i++) {
            double angle = start + span * i / steps;
            point(player, center, radius * Math.cos(angle), radius * Math.sin(angle), color);
        }
    }

    public static void line(Player player, Location from, Location to, Particle.DustOptions color) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / .95));
        for (int i = 0; i <= steps; i++) point(player, from, dx * i / steps, dz * i / steps, color);
    }

    private static void point(Player player, Location center, double x, double z, Particle.DustOptions color) {
        player.spawnParticle(Particle.DUST, center.getX() + x, center.getY() + .18, center.getZ() + z,
                1, 0, 0, 0, 0, color);
    }
}
