package com.mlc.mlc.totalassault.data;

import com.mlc.mlc.mlcmain.lobby.LobbyWorld;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** 总力战配置和内置资源文件的读取实现。 */
public final class Filereader {
    // 活动配置、数据库和建表脚本均位于总力战专用目录。
    private static final String DATA_DIRECTORY = "totalassault";
    private static final String ACTIVITY_RESOURCE = "totalassault/activity.yml";
    private static final String LEGACY_ACTIVITY_RESOURCE = "totalassault/test-activity.yml";
    private static final String SCHEMA_RESOURCE = "/totalassault/schema.sql";
    private static final String DATABASE_FILE = "totalassault.db";

    // 活动开始时间按北京时间解析，兼容单/双位月、日、小时（如 2026-12-1 或 2026-12-01）。
    private static final ZoneId ACTIVITY_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ACTIVITY_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss");

    private Filereader() {}

    /** 活动配置：活动 ID、显示名称、Boss ID、开始时间、有序难度 ID 及活动级额外物品黑名单。 */
    public record ActivityConfig(String id, String name, String bossId, Instant start, List<String> difficulties,
                                 Set<String> bannedModels, Set<Material> bannedMaterials) {
        public ActivityConfig {
            difficulties = List.copyOf(difficulties);
            bannedModels = bannedModels == null ? Set.of() : Set.copyOf(bannedModels);
            bannedMaterials = bannedMaterials == null ? Set.of() : Set.copyOf(bannedMaterials);
        }
    }

    private static File resolveActivityFile(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), ACTIVITY_RESOURCE);
        if (!file.exists()) {
            File legacy = new File(plugin.getDataFolder(), LEGACY_ACTIVITY_RESOURCE);
            if (legacy.isFile()) {
                try {
                    if (file.getParentFile() != null) file.getParentFile().mkdirs();
                    Files.copy(legacy.toPath(), file.toPath());
                    plugin.getLogger().info("[总力战] 已将旧配置 test-activity.yml 自动迁移至 activity.yml。");
                    return file;
                } catch (IOException exception) {
                    plugin.getLogger().warning("[总力战] 迁移 test-activity.yml 失败，回退为生成默认 activity.yml：" + exception.getMessage());
                }
            }
            plugin.saveResource(ACTIVITY_RESOURCE, false);
        }
        return file;
    }

    static ActivityConfig readActivity(JavaPlugin plugin) {
        File file = resolveActivityFile(plugin);
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        String id = Objects.requireNonNull(config.getString("activity.id"), "缺少活动 ID");
        String name = Objects.requireNonNull(config.getString("activity.name"), "缺少活动名称");
        String boss = Objects.requireNonNull(config.getString("activity.boss-id"), "缺少 Boss ID");
        String start = Objects.requireNonNull(config.getString("activity.start"), "缺少活动开始时间");
        Instant startTime = LocalDateTime.parse(start.trim(), ACTIVITY_TIME_FORMAT)
                .atZone(ACTIVITY_ZONE).toInstant();
        List<String> order = Arrays.stream(difficulties.values())
                .map(difficulties::getId)
                .toList();
        Set<String> bannedModels = new LinkedHashSet<>();
        for (String raw : config.getStringList("boss.banned-models")) {
            if (raw != null && !raw.isBlank()) bannedModels.add(raw.trim());
        }
        Set<Material> bannedMaterials = new LinkedHashSet<>();
        for (String raw : config.getStringList("boss.banned-materials")) {
            if (raw == null || raw.isBlank()) continue;
            Material material = Material.matchMaterial(raw.trim().toUpperCase(Locale.ROOT));
            if (material != null) bannedMaterials.add(material);
            else plugin.getLogger().warning("[总力战] activity.yml 中存在无效的禁用材质：" + raw);
        }
        return new ActivityConfig(id, name, boss, startTime, order, bannedModels, bannedMaterials);
    }

    public record ArenaConfig(
            String schematic,
            Point pasteOrigin,
            Point playerSpawn,
            Point bossSpawn
    ) {

        /**
         * 挑战世界内的坐标。
         */
        public record Point(
                double x,
                double y,
                double z,
                float yaw,
                float pitch
        ) {
            /**
             * 根据实际的挑战世界生成位置。
             */
            public Location location(World world) {
                if (world == null) {
                    throw new IllegalArgumentException("挑战世界不能为空");
                }

                return new Location(world, x, y, z, yaw, pitch);
            }
        }

        /**
         * 从现有总力战活动配置中读取场地信息。
         *
         * 请先调用 Datamanager.readActivityConfig(plugin)，
         * 确保默认活动配置已经释放到插件数据目录。
         */
        public static ArenaConfig load(JavaPlugin plugin) {
            File file = resolveActivityFile(plugin);

            if (!file.isFile()) {
                throw new IllegalStateException(
                        "总力战配置文件不存在：" + file.getAbsolutePath()
                );
            }

            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);

            return new ArenaConfig(
                    requiredString(config, "arena.schematic"),
                    readPoint(config, "arena.paste-origin"),
                    readPoint(config, "arena.player-spawn"),
                    readPoint(config, "arena.boss-spawn")
            );
        }

        /**
         * 读取准备大厅和公共出口共用的出生点。
         *
         * 大厅必须已经由项目的大厅初始化流程创建。
         */
        public static Location lobbySpawn() {
            World lobby = LobbyWorld.lobbyworld;

            if (lobby == null) {
                throw new IllegalStateException(
                        "大厅世界尚未初始化：mlc:lobbyworld"
                );
            }

            return lobby.getSpawnLocation();
        }

        private static Point readPoint(
                YamlConfiguration config,
                String path
        ) {
            return new Point(
                    requiredDouble(config, path + ".x"),
                    requiredDouble(config, path + ".y"),
                    requiredDouble(config, path + ".z"),
                    (float) config.getDouble(path + ".yaw", 0),
                    (float) config.getDouble(path + ".pitch", 0)
            );
        }

        private static String requiredString(
                YamlConfiguration config,
                String path
        ) {
            String value = config.getString(path);

            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(
                        "缺少总力战配置：" + path
                );
            }

            return value;
        }

        private static double requiredDouble(
                YamlConfiguration config,
                String path
        ) {
            if (!config.isDouble(path) && !config.isInt(path)) {
                throw new IllegalArgumentException(
                        "缺少数字配置：" + path
                );
            }

            double value = config.getDouble(path);

            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException(
                        "配置必须是有效数字：" + path
                );
            }

            return value;
        }

    }

    /** 获取数据库路径，不在此处创建文件。 */
    static Path databasePath(JavaPlugin plugin) {
        return plugin.getDataFolder().toPath().resolve(DATA_DIRECTORY).resolve(DATABASE_FILE);
    }

    static void prepareDatabaseDirectory(Path file) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
    }

    static String readDatabaseSchema() throws IOException {
        try (InputStream in = Filereader.class.getResourceAsStream(SCHEMA_RESOURCE)) {
            if (in == null) throw new IOException("缺少总力战数据库结构资源: " + SCHEMA_RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
