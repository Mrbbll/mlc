package com.mlc.mlc.totalassault.boss.saint;

import com.mlc.mlc.totalassault.boss.BossArea;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.boss.BossTelegraph;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.Objects;
import java.util.logging.Level;

/** 一只可攻击的分身。由圣徒的战斗任务驱动，施法目标、生命和冷却互不共享。 */
final class SaintMirror {
    private static final int WARNING = 24;
    private static final double BOLT_RADIUS = 2.5;
    private static final double FAN_RADIUS = 10;
    private static final double HALF_ANGLE = Math.PI / 4;
    private final Mannequin boss, entity;
    private final Player player;
    private final Saint.Model model;
    private final SaintDifficulty.MirrorSkill settings;
    private final Location arena;
    private final int side;
    private final BossArea warning = new BossArea();
    private int cooldown, windup, age;
    private boolean bolt, walking;
    private Location target;
    private double angle;
    private int shownHealth = -1;

    SaintMirror(Mannequin boss, Player player, Location arena, SaintDifficulty.MirrorSkill settings, int side, Location at) {
        this.boss = boss;
        this.player = player;
        this.settings = settings;
        this.arena = arena;
        this.side = side;
        bolt = side < 0;
        cooldown = side < 0 ? 30 : 70;
        if (!safe(at, arena)) at = spawnPoint(boss.getLocation(), player, arena, side);
        entity = at.getWorld().spawn(at, Mannequin.class, mob -> {
            Objects.requireNonNull(mob.getAttribute(Attribute.MAX_HEALTH)).setBaseValue(settings.health());
            mob.setHealth(settings.health());
            mob.setImmovable(true);
            mob.setGravity(false);
            mob.setInvulnerable(false);
            mob.setPersistent(false);
            mob.setCustomNameVisible(true);
        });
        try {
            updateName();
            model = new Saint.Model(entity, true);
        } catch (RuntimeException | LinkageError failure) {
            entity.remove();
            throw failure;
        }
    }

    private void updateName() {
        int health = (int) Math.ceil(entity.getHealth());
        if (health == shownHealth) return;
        shownHealth = health;
        entity.customName(TaText.line("<#74e3ff>" + Saint.DISPLAY_NAME + "镜像 " + (side < 0 ? "Ⅰ" : "Ⅱ") + " <white>" + health + " ♥"));
    }

    static Location spawnPoint(Location origin, Player player, Location arena, int side) {
        Vector offset = forward(origin, player.getLocation()).rotateAroundY(side * Math.PI / 2);
        for (Location base : new Location[]{origin, arena}) {
            for (int distance = 4; distance >= 1; distance--) {
                Location at = base.clone().add(offset.clone().multiply(distance));
                for (int dy = 0; dy >= -4; dy--) {
                    Location ground = at.clone().add(0, dy, 0);
                    if (safe(ground, arena)) return ground;
                }
            }
        }
        return arena.clone();
    }

    private static boolean safe(Location at, Location arena) {
        if (arena.distanceSquared(at) > 32 * 32) return false;
        var block = at.getBlock();
        return block.isPassable() && !block.isLiquid() && block.getRelative(BlockFace.UP).isPassable()
                && block.getRelative(BlockFace.DOWN).getType().isSolid();
    }

    private static Vector forward(Location from, Location to) {
        Vector delta = to.toVector().subtract(from.toVector()).setY(0);
        return delta.lengthSquared() < .001 ? new Vector(0, 0, 1) : delta.normalize();
    }

    boolean tick() {
        if (!entity.isValid() || entity.isDead()) return false;
        updateName();
        if (++age < 16) return true;
        if (windup > 0) {
            if (--windup == 0) resolve();
            else if (windup % 3 == 0) preview();
            return true;
        }
        Location from = entity.getLocation(), here = player.getLocation();
        Vector facing = forward(from, here);
        float yaw = (float) Math.toDegrees(Math.atan2(-facing.getX(), facing.getZ()));
        entity.setRotation(yaw, 0);
        from.setYaw(yaw);
        double range = Math.hypot(here.getX() - from.getX(), here.getZ() - from.getZ());
        if (cooldown > 0) cooldown--;
        if (cooldown == 0 && entity.hasLineOfSight(player) && (bolt || range <= FAN_RADIUS)) {
            walking = false;
            target = bolt ? here : from;
            angle = Math.atan2(facing.getZ(), facing.getX());
            windup = WARNING;
            model.play(bolt ? "lightning" : "shockwave");
            BossTelegraph.cast(player, side < 0 ? "镜像 Ⅰ" : "镜像 Ⅱ", bolt ? "落雷" : "扇形冲击");
            preview();
            return true;
        }

        // 远处接近，近处拉开，两只分身沿相反方向绕行。
        double turn = range > 7 ? .22 : range < 3 ? 2.5 : Math.PI / 2;
        boolean moved = false;
        for (double rotation : new double[]{side * turn, -side * turn, side * Math.PI / 2}) {
            Location next = from.clone().add(facing.clone().rotateAroundY(rotation).multiply(.14));
            if (safe(next, arena) && entity.teleport(next)) {
                moved = true;
                break;
            }
        }
        if (moved && !walking) model.play("walk");
        if (!moved) model.idle();
        walking = moved;
        return true;
    }

    private void preview() {
        if (bolt) {
            if (!warning.circle(target, BOLT_RADIUS, BossArea.Circle.DANGER))
                BossTelegraph.ring(player, target, BOLT_RADIUS, BossTelegraph.DANGER);
            player.spawnParticle(Particle.ELECTRIC_SPARK, target.clone().add(0, 1, 0), 5, .15, .6, .15, .01);
        } else {
            if (warning.fan(target, FAN_RADIUS, angle, 90)) return;
            BossTelegraph.arc(player, target, FAN_RADIUS, angle - HALF_ANGLE, 2 * HALF_ANGLE, BossTelegraph.DANGER);
            for (double a : new double[]{angle - HALF_ANGLE, angle + HALF_ANGLE}) {
                Location end = target.clone().add(Math.cos(a) * FAN_RADIUS, 0, Math.sin(a) * FAN_RADIUS);
                BossTelegraph.line(player, target, end, BossTelegraph.DANGER);
            }
        }
    }

    static boolean inArea(boolean bolt, double dx, double dy, double dz, double angle) {
        double distance = Math.hypot(dx, dz);
        if (bolt) return distance <= BOLT_RADIUS;
        return Math.abs(dy) <= 3 && distance <= FAN_RADIUS
                && dx * Math.cos(angle) + dz * Math.sin(angle) >= distance * Math.cos(HALF_ANGLE) - 1e-8;
    }

    private void resolve() {
        warning.clear();
        Location delta = player.getLocation().subtract(target);
        boolean hit = inArea(bolt, delta.getX(), delta.getY(), delta.getZ(), angle) && entity.hasLineOfSight(player);
        if (bolt) {
            target.getWorld().strikeLightningEffect(target);
        } else {
            for (int i = -4; i <= 4; i++) {
                double a = angle + i * HALF_ANGLE / 4;
                player.spawnParticle(Particle.SMALL_GUST, target.clone().add(5 * Math.cos(a), .6, 5 * Math.sin(a)),
                        1, 0, 0, 0, 0);
            }
            player.playSound(target, "minecraft:entity.breeze.shoot", 1, 1.1f);
        }
        model.idle();
        bolt = !bolt;
        cooldown = settings.cooldownTicks();
        // 用本体结算总力战攻击属性。此调用可能立即结束战斗并释放两只分身。
        if (hit) player.damage(settings.damage(), boss);
    }

    java.util.UUID entityId() {
        return entity.getUniqueId();
    }

    void close() {
        warning.clear();
        try {
            model.close();
        } catch (RuntimeException | LinkageError failure) {
            boss.getServer().getLogger().log(Level.WARNING, "释放圣徒镜像模型失败", failure);
        } finally {
            entity.remove();
        }
    }
}
