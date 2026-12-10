package com.mlc.mlcbot.data;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/** Persistent NPC definitions and validation, independent of the storage format. */
public final class NpcData {
    private NpcData() { }
    public record Skin(String texture, String signature) {
        public static final Skin DEFAULT = new Skin(null, null);
    }

    public enum Motion { STOPPED, ONCE, LOOP }

    public record Point(UUID world, double x, double y, double z, float yaw, float pitch) {
        public static Point of(Location at) {
            return new Point(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch());
        }

        public Location in(World loadedWorld) {
            return new Location(loadedWorld, x, y, z, yaw, pitch);
        }

        Map<String, Object> serialize() {
            return Map.of("x", x, "y", y, "z", z, "yaw", yaw, "pitch", pitch);
        }

        static Point read(UUID world, Map<?, ?> data) {
            if (data == null) throw new IllegalArgumentException("缺少 NPC 坐标。");
            Point point = new Point(world, number(data, "x"), number(data, "y"), number(data, "z"),
                    (float) number(data, "yaw"), (float) number(data, "pitch"));
            point.in(null).checkFinite();
            return point;
        }

        private static double number(Map<?, ?> data, String field) {
            if (data.get(field) instanceof Number value) return value.doubleValue();
            throw new IllegalArgumentException("NPC 坐标缺少数字字段 " + field);
        }
    }

    public record Npc(String name, UUID owner, Point spawn, List<Point> waypoints, Skin skin,
               Motion motion, boolean enabled) {
        public Npc {
            key(name);
            waypoints = List.copyOf(waypoints);
            if (waypoints.stream().anyMatch(point -> !spawn.world().equals(point.world()))) {
                throw new IllegalArgumentException("途经点必须与 NPC 出生点在同一世界。");
            }
        }

        public Npc withRoute(List<Point> points, Motion movement) {
            return new Npc(name, owner, spawn, points, skin, movement, enabled);
        }

        public Npc withSkin(Skin newSkin) {
            return new Npc(name, owner, spawn, waypoints, newSkin, motion, enabled);
        }

        public Npc withEnabled(boolean active) {
            return new Npc(name, owner, spawn, waypoints, skin, motion, active);
        }

        public Location spawnLocation() {
            World world = Bukkit.getWorld(spawn.world());
            return world == null ? null : spawn.in(world);
        }
    }

    public static String key(String name) {
        if (!name.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("NPC 名称须为 1–16 位英文字母、数字或下划线。");
        }
        return name.toLowerCase(Locale.ROOT);
    }

}
