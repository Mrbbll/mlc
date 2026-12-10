package com.mlc.mlcbot.data;

import com.mlc.mlcbot.data.NpcData.*;
import static com.mlc.mlcbot.data.NpcData.key;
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

public final class NpcStore implements NpcRepository {
    private final Path directory;

    public NpcStore(Path directory) {
        this.directory = directory;
    }

    public Map<String, Npc> load(Logger logger) {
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
                new Skin(data.getString("skin.texture"), data.getString("skin.signature")),
                Motion.valueOf(data.getString("motion", "STOPPED")), data.getBoolean("enabled", true));
    }

    public void save(Npc npc) throws IOException {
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

    public void delete(String name) throws IOException {
        Files.deleteIfExists(directory.resolve(filename(name)));
    }

    private static String filename(String name) {
        return "npc-" + key(name) + ".yml";
    }
}
