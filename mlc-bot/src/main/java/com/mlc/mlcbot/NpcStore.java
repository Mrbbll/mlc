package com.mlc.mlcbot;

import com.mlc.mlcbot.nms.BotSkin;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

final class NpcStore {
    enum Motion { STOPPED, ONCE, LOOP }

    record Point(UUID world, double x, double y, double z, float yaw, float pitch) {
        static Point of(Location at) {
            return new Point(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch());
        }

        Location in(World loadedWorld) {
            return new Location(loadedWorld, x, y, z, yaw, pitch);
        }

        private Map<String, Object> serialize() {
            return Map.of("x", x, "y", y, "z", z, "yaw", yaw, "pitch", pitch);
        }

        private static Point read(UUID world, Map<?, ?> data) {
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

    record Npc(String name, UUID owner, Point spawn, List<Point> waypoints, BotSkin skin,
               Motion motion, boolean enabled) {
        Npc {
            key(name);
            waypoints = List.copyOf(waypoints);
            if (waypoints.stream().anyMatch(point -> !spawn.world().equals(point.world()))) {
                throw new IllegalArgumentException("途经点必须与 NPC 出生点在同一世界。");
            }
        }

        Npc withRoute(List<Point> points, Motion movement) {
            return new Npc(name, owner, spawn, points, skin, movement, enabled);
        }

        Npc withSkin(BotSkin newSkin) {
            return new Npc(name, owner, spawn, waypoints, newSkin, motion, enabled);
        }

        Npc withEnabled(boolean active) {
            return new Npc(name, owner, spawn, waypoints, skin, motion, active);
        }

        List<Location> route(World world) {
            return motion == Motion.STOPPED ? List.of() : waypoints.stream().map(point -> point.in(world)).toList();
        }

        Location spawnLocation() {
            World world = Bukkit.getWorld(spawn.world());
            return world == null ? null : spawn.in(world);
        }
    }

    private final Path directory;

    NpcStore(Path directory) {
        this.directory = directory;
    }

    static String key(String name) {
        if (!name.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("NPC 名称须为 1–16 位英文字母、数字或下划线。");
        }
        return name.toLowerCase(Locale.ROOT);
    }

    Map<String, Npc> load(Logger logger) {
        Map<String, Npc> npcs = new LinkedHashMap<>();
        if (!Files.isDirectory(directory)) return npcs;
        try (var files = Files.newDirectoryStream(directory, "npc-*.yml")) {
            for (Path file : files) {
                try {
                    Npc npc = read(file);
                    if (!file.getFileName().toString().equals(filename(npc.name()))) {
                        throw new IllegalArgumentException("文件名与 NPC 名称不匹配。");
                    }
                    npcs.put(key(npc.name()), npc);
                } catch (IOException | InvalidConfigurationException | RuntimeException failure) {
                    logger.log(Level.WARNING, "无法读取 NPC 文件 " + file.getFileName(), failure);
                }
            }
        } catch (IOException failure) {
            logger.log(Level.WARNING, "无法读取 NPC 目录 " + directory, failure);
        }
        return npcs;
    }

    private static Npc read(Path file) throws IOException, InvalidConfigurationException {
        YamlConfiguration data = new YamlConfiguration();
        data.load(file.toFile());
        String name = data.getString("name", "");
        UUID owner = UUID.fromString(data.getString("owner", ""));
        UUID world = UUID.fromString(data.getString("world", ""));
        var spawn = data.getConfigurationSection("spawn");
        Point at = Point.read(world, spawn == null ? null : spawn.getValues(false));
        List<Point> waypoints = data.getMapList("waypoints").stream().map(point -> Point.read(world, point)).toList();
        return new Npc(name, owner, at, waypoints,
                new BotSkin(data.getString("skin.texture"), data.getString("skin.signature")),
                Motion.valueOf(data.getString("motion", "STOPPED")), data.getBoolean("enabled", true));
    }

    void save(Npc npc) throws IOException {
        Files.createDirectories(directory);
        Path target = directory.resolve(filename(npc.name()));
        YamlConfiguration data = new YamlConfiguration();
        data.set("name", npc.name());
        data.set("owner", npc.owner().toString());
        data.set("world", npc.spawn().world().toString());
        data.createSection("spawn", npc.spawn().serialize());
        data.set("waypoints", npc.waypoints().stream().map(Point::serialize).toList());
        data.set("skin.texture", npc.skin().texture());
        data.set("skin.signature", npc.skin().signature());
        data.set("motion", npc.motion().name());
        data.set("enabled", npc.enabled());
        Path temp = Files.createTempFile(directory, "npc-", ".tmp");
        try {
            data.save(temp.toFile());
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void delete(String name) throws IOException {
        Files.deleteIfExists(directory.resolve(filename(name)));
    }

    private static String filename(String name) {
        return "npc-" + key(name) + ".yml";
    }
}
