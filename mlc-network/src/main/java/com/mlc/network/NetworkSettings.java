package com.mlc.network;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

record NetworkSettings(Chunks chunks, Culling culling, Dynamic dynamic, Afk afk, Tracking tracking, PortalMobAi portalMobAi, SpawnerMobAi spawnerMobAi,
                       boolean skipEmptyMovement, boolean esuZeroMovement, Latency latency,
                       TrafficMonitor trafficMonitor) {

    record Chunks(boolean enabled, List<Material> overworld, List<Material> nether, List<Material> end,
                  int radius, boolean enhancedAntiXray, boolean checkMinimumHeight,
                  boolean checkNetherRoof, int resendThreshold, boolean updateOnTeleport,
                  boolean updateOnNonEntityDamage, Map<String, List<Material>> worldFills,
                  Set<Material> nonInvisibleBlocks, boolean invisibleSingleBlock, boolean lavaPool,
                  boolean updateOnLegalInteractOnly) {
        List<Material> fills(String world, org.bukkit.World.Environment environment) {
            if (worldFills.containsKey(world)) return worldFills.get(world);
            if (worldFills.containsKey("_default")) return worldFills.get("_default");
            return switch (environment) {
                case NETHER -> nether;
                case THE_END -> end;
                default -> overworld;
            };
        }
    }

    record Culling(boolean enabled, int period, int visible, int distance, int checks, Set<EntityType> excluded,
                   boolean fastRaytrace, boolean predictMovement, int threshold, int raytraceThreads,
                   int updatesPerSecond) {}

    record Dynamic(boolean enabled, long totalBytes, long playerBytes, int reserve, int ticks,
                   boolean throttleLoadAndGenerate) {}

    record Afk(boolean enabled, int seconds, int minimumActivateDelaySeconds,
               boolean entityTrackingEnabled, boolean limitedPacketEnabled,
               int entities, int entityUpdateTicks, AfkPackets.Rules packets,
               boolean messagesEnabled, String activatedMessage, String activatedSubtitle,
               String deactivatedSubtitle) {}

    record Tracking(boolean enabled, Map<EntityType, Integer> ranges, Map<EntityType, Integer> intervals,
                    Map<EntityType, Integer> clientRanges) {
        boolean appliesTo(EntityType type) {
            return ranges.containsKey(type) || intervals.containsKey(type) || clientRanges.containsKey(type);
        }
    }

    record Latency(boolean enabled, int high, int seconds, int distance, int low, int recoverySeconds,
                   boolean progressive, boolean newViewDistanceToReset) {}
    record PortalMobAi(boolean enabled, Set<EntityType> excluded) {}
    record SpawnerMobAi(boolean enabled, Set<EntityType> excluded) {}

    record TrafficMonitor(int ackPacketLength, NetworkUtils.EstimatorOptions estimatorOptions,
                          double outgoingPpsMultiplier, double incomingPpsMultiplier) {
        static final TrafficMonitor DEFAULT = new TrafficMonitor(
            54, NetworkUtils.EstimatorOptions.DEFAULT, 1.0, 1.0
        );
    }

    static NetworkSettings read(YamlConfiguration y) {
        int visible = number(y, "entity-culling.force-visible-distance", 1, 128);
        return new NetworkSettings(
            readChunks(y),
            new Culling(enabled(y, "entity-culling"), optionalNumber(y, "entity-culling.period-ticks", 5, 1, 200),
                visible, number(y, "entity-culling.max-distance", visible, 1024),
                optionalNumber(y, "entity-culling.max-checks", 32, 1, 256),
                y.getStringList("entity-culling.excluded-types").stream().map(NetworkSettings::entityType).collect(Collectors.toUnmodifiableSet()),
                y.getBoolean("entity-culling.fast-raytrace", false),
                y.getBoolean("entity-culling.predict-player-position", false),
                optionalNumber(y, "entity-culling.cull-threshold", -1, -1, Integer.MAX_VALUE),
                optionalNumber(y, "entity-culling.raytrace-threads",
                    Math.min(64, Math.max(1, Runtime.getRuntime().availableProcessors() / 3)), 1, 64),
                optionalNumber(y, "entity-culling.updates-per-second", 15, 1, 20)),
            new Dynamic(enabled(y, "dynamic-chunks"),
                1024L * number(y, "dynamic-chunks.total-kib-per-second", 1, 1_000_000),
                1024L * number(y, "dynamic-chunks.player-kib-per-second", 1, 1_000_000),
                number(y, "dynamic-chunks.remaining-send-tokens", 1, 1000),
                number(y, "dynamic-chunks.throttle-ticks", 1, 40),
                y.getBoolean("dynamic-chunks.throttle-load-and-generate", true)),
            readAfk(y),
            new Tracking(enabled(y, "entity-tracking"),
                y.contains("entity-tracking.ranges") ? entities(y, "entity-tracking.ranges", 8, 256) : Map.of(),
                y.contains("entity-tracking.entity-type-update-interval")
                    ? entities(y, "entity-tracking.entity-type-update-interval", 1, Integer.MAX_VALUE)
                    : (y.contains("entity-tracking.update-intervals")
                        ? entities(y, "entity-tracking.update-intervals", 1, Integer.MAX_VALUE)
                        : Map.of()),
                y.contains("entity-tracking.client-tracking-range-override")
                    ? entities(y, "entity-tracking.client-tracking-range-override", 0, 32) : Map.of()),
            new PortalMobAi(y.contains("portal-mob-ai.enabled") && enabled(y, "portal-mob-ai"),
                y.getStringList("portal-mob-ai.excluded-types").stream()
                    .map(NetworkSettings::entityType).collect(Collectors.toUnmodifiableSet())),
            new SpawnerMobAi(y.contains("spawner-mob-ai.enabled") && enabled(y, "spawner-mob-ai"),
                y.contains("spawner-mob-ai.excluded-types")
                    ? y.getStringList("spawner-mob-ai.excluded-types").stream()
                        .map(NetworkSettings::entityType).collect(Collectors.toUnmodifiableSet())
                    : Set.of(EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.CAVE_SPIDER,
                        EntityType.SILVERFISH, EntityType.BLAZE, EntityType.MAGMA_CUBE)),
            enabled(y, "skip-empty-movement"),
            y.getBoolean("skip-empty-movement.esu-zero-movement", false),
            readLatency(y),
            readTrafficMonitor(y));
    }

    private static TrafficMonitor readTrafficMonitor(YamlConfiguration y) {
        int ack = optionalNumber(y, "traffic-monitor.ack-packet-length", 54, 0, 1500);
        var estimator = new NetworkUtils.EstimatorOptions(
            y.getBoolean("traffic-monitor.include-padding", false),
            y.getBoolean("traffic-monitor.include-layer2", false),
            y.getBoolean("traffic-monitor.include-layer1", false)
        );
        double outMult = positiveDouble(y, "traffic-monitor.outgoing-pps-multiplier", 1.0);
        double inMult = positiveDouble(y, "traffic-monitor.incoming-pps-multiplier", 1.0);
        return new TrafficMonitor(ack, estimator, outMult, inMult);
    }

    private static Afk readAfk(YamlConfiguration y) {
        boolean legacy = y.contains("afk.effects-distance") && !y.contains("afk.ranged-packets");
        int effects = legacy ? number(y, "afk.effects-distance", 0, 128) : 0;
        return new Afk(enabled(y, "afk"),
            number(y, "afk.idle-seconds", 5, 86400),
            optionalNumber(y, "afk.minimum-activate-delay-seconds", 30, 0, 86400),
            y.getBoolean("afk.entity-tracking.enabled", true),
            y.getBoolean("afk.limited-packet.enabled", true),
            number(y, "afk.entity-distance", 1, 128),
            optionalNumber(y, "afk.entity-update-interval-ticks", 5, 1, 200),
            new AfkPackets.Rules(
                legacy ? effects : packetDistance(y, "particle", 0),
                legacy ? effects : packetDistance(y, "sound-effect", 8),
                packetDistance(y, "entity-sound-effect", legacy ? -1 : 10),
                packetDistance(y, "hurt-animation", legacy ? -1 : 0),
                packetDistance(y, "damage-event", legacy ? -1 : 0),
                packetDistance(y, "entity-head-look", legacy ? -1 : 0),
                y.getBoolean("afk.global-packets.time-update", true),
                y.getBoolean("afk.global-packets.player-info-update.update-game-mode", true),
                y.getBoolean("afk.global-packets.player-info-update.update-latency", legacy)),
            y.getBoolean("afk.messages.enabled", true),
            y.getString("afk.messages.activated", "<yellow>挂机省流模式已开启，世界状态更新将适当延迟。"),
            y.getString("afk.messages.activated-subtitle", "<gray>挂机省流模式激活中"),
            y.getString("afk.messages.deactivated-subtitle", "<green>挂机省流模式已关闭"));
    }

    private static double packetDistance(YamlConfiguration y, String name, double fallback) {
        String path = "afk.ranged-packets." + name;
        if (!y.contains(path)) return fallback;
        if (y.get(path) instanceof Number number) {
            double distance = number.doubleValue();
            if (Double.isFinite(distance) && (distance == -1 || distance >= 0)) return distance;
        }
        throw new IllegalArgumentException(path + " 必须为 -1 或非负距离");
    }

    private static double positiveDouble(YamlConfiguration y, String path, double fallback) {
        if (!y.contains(path)) return fallback;
        if (y.get(path) instanceof Number number) {
            double val = number.doubleValue();
            if (Double.isFinite(val) && val > 0.0) return val;
        }
        throw new IllegalArgumentException(path + " 必须为正数");
    }

    private static Latency readLatency(YamlConfiguration y) {
        String path = "high-latency.";
        boolean progressive = y.contains(path + "min-view-distance") || !y.contains(path + "send-view-distance");
        int high = optionalNumber(y, path + "ping-ms", 150, 1, 60000);
        return new Latency(enabled(y, "high-latency"), high,
            optionalNumber(y, path + "duration-seconds", 60, 1, 300),
            optionalNumber(y, path + (progressive ? "min-view-distance" : "send-view-distance"), 5, 2, 32),
            progressive ? 0 : number(y, path + "recovery-ping-ms", 0, high - 1),
            progressive ? 0 : number(y, path + "recovery-seconds", 1, 300),
            progressive, y.getBoolean(path + "new-view-distance-to-reset", false));
    }

    static Chunks readChunks(YamlConfiguration y) {
        return new Chunks(enabled(y, "chunk-data"), legacyFills(y, "chunk-data.overworld-fill"),
            legacyFills(y, "chunk-data.nether-fill"), legacyFills(y, "chunk-data.end-fill"),
            optionalNumber(y, chunkPath(y, "update-distance", "reveal-radius"), 2, 0, 128),
            y.getBoolean("chunk-data.enhanced-anti-xray", true),
            y.getBoolean("chunk-data.checks.minimal-height", false),
            y.getBoolean("chunk-data.checks.nether-roof", true),
            optionalNumber(y, chunkPath(y, "updates-to-resent-whole-chunk", "updates-to-resend-whole-chunk"),
                -1, -1, Integer.MAX_VALUE),
            y.getBoolean(chunkPath(y, "update-pos-on-teleport", "update-on-teleport"), true),
            y.getBoolean(chunkPath(y, "update-pos-on-non-entity-damage", "update-on-non-entity-damage"), true),
            worldFills(y), blockOverrides(y),
            y.getBoolean("chunk-data.checks.invisible-single-block", false),
            y.getBoolean("chunk-data.checks.lava-pool", false),
            y.getBoolean(chunkPath(y, "update-on-legal-interact-only", "update-on-legal-interact-only"), true));
    }

    private static boolean enabled(YamlConfiguration y, String path) {
        String key = path + ".enabled";
        if (!y.isBoolean(key)) throw new IllegalArgumentException(key + " 必须为 true 或 false");
        return y.getBoolean(key);
    }

    private static int optionalNumber(YamlConfiguration y, String path, int fallback, int min, int max) {
        return y.contains(path) ? number(y, path, min, max) : fallback;
    }

    private static int number(ConfigurationSection y, String path, int min, int max) {
        int value = y.getInt(path, -1);
        if (!y.isInt(path) || value < min || value > max) {
            throw new IllegalArgumentException(y.getCurrentPath() + " " + path + " 必须是 " + min + " 至 " + max + " 的整数");
        }
        return value;
    }

    private static String chunkPath(YamlConfiguration y, String key, String legacyKey) {
        String path = "chunk-data.block-update." + key;
        return y.contains(path) ? path : "chunk-data." + legacyKey;
    }

    private static List<Material> legacyFills(YamlConfiguration y, String path) {
        return y.contains(path) ? materials(y, path) : List.of(Material.BEDROCK);
    }

    private static List<Material> materials(ConfigurationSection y, String path) {
        var values = y.getList(path);
        if (values == null) throw new IllegalArgumentException(path + " 必须是方块列表");
        List<Material> result = values.stream().map(value -> {
            String name = value instanceof String string ? string : "";
            Material material = Material.matchMaterial(name);
            if (material == null || !material.isBlock()) {
                throw new IllegalArgumentException(path + " 含未知方块 " + value);
            }
            return material;
        }).toList();
        return result.isEmpty() ? List.of(Material.BEDROCK) : result;
    }

    private static Map<String, List<Material>> worldFills(YamlConfiguration y) {
        String path = "chunk-data.anti-xray-random-block-list";
        boolean canonical = y.contains(path);
        if (!canonical) path = "chunk-data.world-fills";
        var section = y.getConfigurationSection(path);
        if (section == null) {
            if (y.contains(path)) throw new IllegalArgumentException(path + " 必须按世界名配置");
            return Map.of();
        }
        Map<String, List<Material>> result = new HashMap<>();
        for (String world : section.getKeys(false)) {
            result.put(world, materials(section, world));
        }
        if (canonical) result.putIfAbsent("_default", List.of(Material.BEDROCK));
        return Map.copyOf(result);
    }

    private static Set<Material> blockOverrides(YamlConfiguration y) {
        return y.getStringList("chunk-data.non-invisible-blocks-overrides").stream().map(name -> {
            Material material = Material.matchMaterial(name);
            if (material == null || !material.isBlock()) {
                throw new IllegalArgumentException("chunk-data.non-invisible-blocks-overrides 含未知方块 " + name);
            }
            return material;
        }).collect(Collectors.toUnmodifiableSet());
    }

    private static Map<EntityType, Integer> entities(YamlConfiguration y, String path, int min, int max) {
        ConfigurationSection section = y.getConfigurationSection(path);
        if (section == null) throw new IllegalArgumentException(path + " 必须是实体类型到整数的映射");
        Map<EntityType, Integer> result = new HashMap<>();
        for (String key : section.getKeys(false)) result.put(entityType(key), number(section, key, min, max));
        return Map.copyOf(result);
    }

    private static EntityType entityType(String name) {
        NamespacedKey key = NamespacedKey.fromString(name);
        EntityType type = key == null ? null : Registry.ENTITY_TYPE.get(key);
        if (type == null) throw new IllegalArgumentException("未知的实体类型 " + name);
        return type;
    }
}
