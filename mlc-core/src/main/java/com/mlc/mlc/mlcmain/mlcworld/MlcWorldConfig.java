package com.mlc.mlc.mlcmain.mlcworld;

import org.bukkit.World;
import org.bukkit.WorldType;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * 读取并校验 {@code mlcworld.yml} 配置。
 */
public record MlcWorldConfig(
        String worldName,
        World.Environment environment,
        WorldType worldType,
        boolean generateStructures,
        Long seed,
        boolean syncLobby,
        ZoneId timezone,
        LocalDate epochDate,
        int daysPerSeason,
        long syncIntervalTicks,
        boolean weatherEnabled,
        String locationName,
        double latitude,
        double longitude,
        long weatherRefreshMinutes,
        int requestTimeoutSeconds,
        String endpointTemplate,
        FarmConfig farm
) {
    public record StaminaConfig(boolean enabled, int maximum, int delaySeconds, int perSecond,
                                int till, int plant, int water, int harvest, int sprinkler, int cast) {
        static StaminaConfig read(FileConfiguration config) {
            String path = "farm.stamina.";
            int max = Math.clamp(config.getInt(path + "maximum", 10), 1, 100000);
            return new StaminaConfig(config.getBoolean(path + "enabled", true), max,
                    Math.clamp(config.getInt(path + "delay-seconds", 1), 0, 3600),
                    Math.clamp(config.getInt(path + "per-second", 1), 1, max),
                    Math.clamp(config.getInt(path + "till", 2), 0, max),
                    Math.clamp(config.getInt(path + "plant", 1), 0, max),
                    Math.clamp(config.getInt(path + "water", 2), 0, max),
                    Math.clamp(config.getInt(path + "harvest", 1), 0, max),
                    Math.clamp(config.getInt(path + "sprinkler", 2), 0, max),
                    Math.clamp(config.getInt(path + "cast", 2), 0, max));
        }
    }

    public record FarmConfig(
            boolean enabled,
            boolean requireOpForMenu,
            StaminaConfig stamina,
            int plotSize,
            int plotSpacing,
            int baseY,
            String templateSchematic,
            int pasteOffsetX,
            int pasteOffsetY,
            int pasteOffsetZ,
            double spawnOffsetX,
            double spawnOffsetY,
            double spawnOffsetZ,
            boolean adventureMode,
            boolean defaultAllowVisit,
            boolean protectBorders
    ) {
        public static final int DEFAULT_PLOT_SIZE = 128;
        public static final int DEFAULT_PLOT_SPACING = 512;
        public static final int DEFAULT_BASE_Y = -60;
        public static final String DEFAULT_TEMPLATE = "mlcworld/farm_template.schem";
    }

    public static final String FILE_NAME = "mlcworld.yml";
    public static final String DEFAULT_WORLD_NAME = "mlcworld";
    public static final ZoneId DEFAULT_TIMEZONE = ZoneId.of("Asia/Shanghai");
    public static final LocalDate DEFAULT_EPOCH_DATE = LocalDate.of(2026, 1, 1);
    public static final int DEFAULT_DAYS_PER_SEASON = 30;
    public static final long DEFAULT_SYNC_INTERVAL_TICKS = 40L;
    public static final double DEFAULT_LATITUDE = 39.9042;
    public static final double DEFAULT_LONGITUDE = 116.4074;
    public static final long DEFAULT_WEATHER_REFRESH_MINUTES = 15L;
    public static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 10;

    public static MlcWorldConfig load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.exists()) {
            plugin.saveResource(FILE_NAME, false);
        }
        FileConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        Logger logger = plugin.getLogger();

        String worldName = cfg.getString("world.name", DEFAULT_WORLD_NAME).trim();
        if (worldName.isEmpty()) {
            worldName = DEFAULT_WORLD_NAME;
        }

        World.Environment environment = parseEnum(
                World.Environment.class,
                cfg.getString("world.environment", "NORMAL"),
                World.Environment.NORMAL,
                "world.environment",
                logger
        );

        WorldType worldType = parseEnum(
                WorldType.class,
                cfg.getString("world.type", "FLAT"),
                WorldType.FLAT,
                "world.type",
                logger
        );

        boolean generateStructures = cfg.getBoolean("world.generate-structures", false);
        Long seed = parseSeed(cfg.getString("world.seed", ""), logger);
        boolean syncLobby = cfg.getBoolean("world.sync-lobby", true);

        ZoneId timezone = parseZone(cfg.getString("calendar.timezone", DEFAULT_TIMEZONE.getId()), logger);
        LocalDate epochDate = parseDate(cfg.getString("calendar.epoch-date", DEFAULT_EPOCH_DATE.toString()), logger);
        int daysPerSeason = Math.max(1, cfg.getInt("calendar.days-per-season", DEFAULT_DAYS_PER_SEASON));
        long syncIntervalTicks = Math.max(1L, cfg.getLong("calendar.sync-interval-ticks", DEFAULT_SYNC_INTERVAL_TICKS));

        boolean weatherEnabled = cfg.getBoolean("weather.enabled", true);
        String locationName = cfg.getString("weather.location-name", "北京").trim();
        if (locationName.isEmpty()) {
            locationName = "默认地点";
        }
        double latitude = clamp(cfg.getDouble("weather.latitude", DEFAULT_LATITUDE), -90.0, 90.0);
        double longitude = clamp(cfg.getDouble("weather.longitude", DEFAULT_LONGITUDE), -180.0, 180.0);
        long weatherRefreshMinutes = Math.max(1L, cfg.getLong("weather.refresh-interval-minutes", DEFAULT_WEATHER_REFRESH_MINUTES));
        int requestTimeoutSeconds = Math.max(1, cfg.getInt("weather.request-timeout-seconds", DEFAULT_REQUEST_TIMEOUT_SECONDS));
        String endpointTemplate = cfg.getString("weather.endpoint-template", "").trim();

        boolean farmEnabled = cfg.getBoolean("farm.enabled", true);
        int plotSize = Math.max(16, cfg.getInt("farm.plot-size", FarmConfig.DEFAULT_PLOT_SIZE));
        int plotSpacing = Math.max(plotSize, cfg.getInt("farm.plot-spacing", FarmConfig.DEFAULT_PLOT_SPACING));
        int baseY = cfg.getInt("farm.base-y", FarmConfig.DEFAULT_BASE_Y);
        String templateSchematic = cfg.getString("farm.template-schematic", FarmConfig.DEFAULT_TEMPLATE).trim();
        int pasteOffsetX = cfg.getInt("farm.paste-offset.x", 0);
        int pasteOffsetY = cfg.getInt("farm.paste-offset.y", 0);
        int pasteOffsetZ = cfg.getInt("farm.paste-offset.z", 0);
        double spawnOffsetX = cfg.getDouble("farm.spawn-offset.x", 0.5);
        double spawnOffsetY = cfg.getDouble("farm.spawn-offset.y", 1.0);
        double spawnOffsetZ = cfg.getDouble("farm.spawn-offset.z", 0.5);
        boolean adventureMode = cfg.getBoolean("farm.adventure-mode", true);
        boolean defaultAllowVisit = cfg.getBoolean("farm.default-allow-visit", true);
        boolean protectBorders = cfg.getBoolean("farm.protect-borders", true);

        FarmConfig farm = new FarmConfig(
                farmEnabled,
                cfg.getBoolean("farm.require-op-for-menu", true),
                StaminaConfig.read(cfg),
                plotSize,
                plotSpacing,
                baseY,
                templateSchematic,
                pasteOffsetX,
                pasteOffsetY,
                pasteOffsetZ,
                spawnOffsetX,
                spawnOffsetY,
                spawnOffsetZ,
                adventureMode,
                defaultAllowVisit,
                protectBorders
        );

        return new MlcWorldConfig(
                worldName,
                environment,
                worldType,
                generateStructures,
                seed,
                syncLobby,
                timezone,
                epochDate,
                daysPerSeason,
                syncIntervalTicks,
                weatherEnabled,
                locationName,
                latitude,
                longitude,
                weatherRefreshMinutes,
                requestTimeoutSeconds,
                endpointTemplate,
                farm
        );
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, E fallback, String key, Logger logger) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            logger.warning("[mlcworld] 无效配置 " + key + "=\"" + raw + "\"，回退为 " + fallback.name());
            return fallback;
        }
    }

    private static Long parseSeed(String raw, Logger logger) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException e) {
            long hashed = trimmed.hashCode();
            logger.info("[mlcworld] world.seed \"" + trimmed + "\" 非纯数字，使用哈希种子 " + hashed);
            return hashed;
        }
    }

    private static ZoneId parseZone(String raw, Logger logger) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_TIMEZONE;
        }
        try {
            return ZoneId.of(raw.trim());
        } catch (DateTimeException e) {
            logger.warning("[mlcworld] 无效时区 calendar.timezone=\"" + raw + "\"，回退为 " + DEFAULT_TIMEZONE.getId());
            return DEFAULT_TIMEZONE;
        }
    }

    private static LocalDate parseDate(String raw, Logger logger) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_EPOCH_DATE;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException e) {
            logger.warning("[mlcworld] 无效日期 calendar.epoch-date=\"" + raw + "\"，回退为 " + DEFAULT_EPOCH_DATE);
            return DEFAULT_EPOCH_DATE;
        }
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(min, Math.min(max, value));
    }
}
