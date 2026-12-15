package com.mlc.mlc.totalassault.boss.weaver;

import org.bukkit.Location;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.random.RandomGenerator;

/** 仅在选招间隙移动，不持有施法时钟。每段移动只选一次方向。 */
final class WeaverMovement {
    enum Mode { CHASE, ROAM, ORBIT, RETREAT, PAUSE }

    private final WeaverArena arena;
    private final Mannequin boss;
    private final RandomGenerator random;
    private Mode mode;
    private Location goal;
    private int remaining, direction;

    WeaverMovement(WeaverArena arena, Mannequin boss, RandomGenerator random) {
        this.arena = arena;
        this.boss = boss;
        this.random = random;
    }

    void reset() {
        arena.forget(boss);
        mode = null;
        goal = null;
        remaining = 0;
    }

    static Mode choose(double distance, boolean sight, boolean rage, double roll) {
        if (!sight || distance > 6) return Mode.CHASE;
        if (roll < (rage ? .07 : .20)) return Mode.PAUSE;
        if (distance < 2.3 && roll < .50) return Mode.RETREAT;
        if (distance > 3 && roll < .55) return Mode.CHASE;
        return roll < .78 ? Mode.ORBIT : Mode.ROAM;
    }

    boolean step(Player player, boolean rage, int age) {
        Location from = boss.getLocation(), target = player.getLocation();
        double distance = from.distance(target);
        boolean sight = boss.hasLineOfSight(player);
        boolean pursue = !sight || distance > 6 || Math.abs(from.getY() - target.getY()) > 1.5;
        double speed = rage ? .21 : .125;
        if (remaining <= 0 || (pursue && mode != Mode.CHASE)
                || (mode == Mode.CHASE && sight && distance <= 2.3)) {
            reset();
            mode = pursue ? Mode.CHASE : choose(distance, sight, rage, random.nextDouble());
            direction = random.nextBoolean() ? 1 : -1;
            remaining = switch (mode) {
                case PAUSE -> rage ? random.nextInt(4, 11) : random.nextInt(10, 31);
                case CHASE -> 24;
                case ORBIT, RETREAT, ROAM -> {
                    if (mode == Mode.ROAM) {
                        goal = wanderGoal(from, target);
                        if (goal == null) mode = Mode.ORBIT;
                    }
                    double length = goal == null ? random.nextDouble(2, 5) : from.distance(goal);
                    yield (int) Math.ceil(length / speed);
                }
            };
        }
        remaining--;
        if (mode == Mode.PAUSE) return false;
        if (mode == Mode.CHASE) return arena.step(boss, target, speed, age);

        Vector forward = target.toVector().subtract(from.toVector()).setY(0);
        if (distance < .001) forward = from.getDirection().setY(0);
        if (forward.lengthSquared() < .0001) forward = new Vector(0, 0, 1);
        forward.normalize();
        Location next;
        if (mode == Mode.ROAM) {
            next = goal;
        } else if (mode == Mode.RETREAT) {
            next = from.clone().subtract(forward.multiply(speed));
        } else {
            // 随玩家移动重算切线，贴身时稍微拉开，避免穿过玩家。
            Vector tangent = new Vector(-forward.getZ(), 0, forward.getX()).multiply(direction);
            double correction = Math.clamp((distance - 2.6) * .35, -.85, .7);
            next = from.clone().add(tangent.add(forward.multiply(correction)).normalize().multiply(speed));
        }
        if (arena.localStep(boss, next, speed)) return true;
        reset();
        return false;
    }

    private Location wanderGoal(Location from, Location target) {
        for (int i = 0; i < 5; i++) {
            double angle = random.nextDouble(2 * Math.PI);
            double length = random.nextDouble(2, 5);
            Location at = from.clone().add(length * Math.cos(angle), 0, length * Math.sin(angle));
            if (at.distanceSquared(target) > 36 || at.distanceSquared(target) < 4) continue;
            if (WeaverSkills.segmentDistance(from, at, target) < Math.min(1.5, from.distance(target))) continue;
            if (arena.path(from, at, length).distanceSquared(at) < .001) return at;
        }
        return null;
    }
}
