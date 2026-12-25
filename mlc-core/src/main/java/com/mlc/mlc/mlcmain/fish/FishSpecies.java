package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 钓鱼鱼种模型、环境抽取与 fish.yml 热重载管理。
 */
public record FishSpecies(
        String id,
        String displayName,
        Material material,
        FishRarity rarity,
        double minCm,
        double maxCm,
        double basePrice,
        Habitat habitat,
        TimeCondition time,
        WeatherCondition weather,
        String flavor,
        String itemModel
) {

    public record PricingConfig(
            double featuredMultiplier,
            int featuredCount,
            double sizeMinMultiplier,
            double sizeMaxMultiplier,
            double critMaxBonus
    ) {
    }

    public enum FishRarity {
        COMMON("普通", "<#d8e3dc>", 1.0, 52.0, 1, 4, 0.55, 0),
        UNCOMMON("精良", "<#7CFF4D>", 1.5, 25.0, 2, 3, 0.70, 1),
        RARE("稀有", "<#4cc9f0>", 2.2, 14.0, 2, 3, 0.85, 1),
        EPIC("史诗", "<#c77dff>", 3.5, 6.5, 3, 2, 1.00, 1),
        LEGENDARY("传说", "<#ffd166>", 6.0, 1.6, 3, 2, 1.15, 1);

        private final String label;
        private final String colorTag;
        private final double priceMultiplier;
        private final double baseWeight;
        private final int rounds;
        private final int zoneHalfWidth;
        private final double cursorSpeed;
        private final int maxMisses;

        FishRarity(String label, String colorTag, double priceMultiplier, double baseWeight,
                   int rounds, int zoneHalfWidth, double cursorSpeed, int maxMisses) {
            this.label = label;
            this.colorTag = colorTag;
            this.priceMultiplier = priceMultiplier;
            this.baseWeight = baseWeight;
            this.rounds = rounds;
            this.zoneHalfWidth = zoneHalfWidth;
            this.cursorSpeed = cursorSpeed;
            this.maxMisses = maxMisses;
        }

        public String label() {
            return label;
        }

        public String colorTag() {
            return colorTag;
        }

        public double priceMultiplier() {
            return priceMultiplier;
        }

        public double baseWeight() {
            return baseWeight;
        }

        public int rounds() {
            return rounds;
        }

        public int zoneHalfWidth() {
            return zoneHalfWidth;
        }

        public double cursorSpeed() {
            return cursorSpeed;
        }

        public int maxMisses() {
            return maxMisses;
        }

        public boolean hasGlint() {
            return this == EPIC || this == LEGENDARY;
        }
    }

    public enum Habitat {
        ANY("通用水域"),
        RIVER("河流溪涧"),
        OCEAN("广袤海洋"),
        DEEP_OCEAN("幽邃深海"),
        WARM_OCEAN("暖水珊瑚海"),
        COAST("海滨浅滩"),
        SWAMP("幽暗沼泽"),
        JUNGLE("热带雨林"),
        COLD("冰原寒流"),
        CAVE("地底洞穴"),
        PLAINS("草原静湖"),
        FOREST("林间湖泊"),
        DARK_FOREST("幽影密林"),
        CHERRY("樱花芳林"),
        HIGHLAND("高山云瀑"),
        ARID("沙海绿洲"),
        MUSHROOM("菌丝秘境"),
        END("末地虚空池"),
        NETHER_WASTES("下界荒原"),
        CRIMSON_FOREST("绯红森林"),
        WARPED_FOREST("诡异森林"),
        SOUL_SAND_VALLEY("灵魂沙峡谷"),
        BASALT_DELTAS("玄武岩三角洲");

        private final String displayName;

        Habitat(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public boolean isNether() {
            return this == NETHER_WASTES
                    || this == CRIMSON_FOREST
                    || this == WARPED_FOREST
                    || this == SOUL_SAND_VALLEY
                    || this == BASALT_DELTAS;
        }
    }

    public enum TimeCondition {
        ANY("全天"),
        DAY("白昼"),
        NIGHT("夜晚");

        private final String displayName;

        TimeCondition(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public enum WeatherCondition {
        ANY("不限天气"),
        RAIN("雨天"),
        THUNDER("雷暴");

        private final String displayName;

        WeatherCondition(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public static final PricingConfig DEFAULT_PRICING = new PricingConfig(1.6, 3, 0.75, 1.50, 0.25);

    private static volatile List<FishSpecies> loadedSpecies;
    private static volatile Map<String, FishSpecies> byId;
    private static volatile PricingConfig pricing = DEFAULT_PRICING;

    static {
        List<FishSpecies> defaults = new ArrayList<>();
        Map<String, FishSpecies> map = new HashMap<>();
        for (FishType type : FishType.values()) {
            FishSpecies species = type.toDefaultSpecies();
            defaults.add(species);
            map.put(species.id(), species);
        }
        loadedSpecies = List.copyOf(defaults);
        byId = Collections.unmodifiableMap(map);
    }

    private static final String RESOURCE_PATH = "fish/fish.yml";

    public static void initConfig() {
        if (Mlc.instance == null) return;
        File file = new File(Mlc.instance.getDataFolder(), RESOURCE_PATH);
        if (!file.exists()) {
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            File legacy = new File(Mlc.instance.getDataFolder(), "fish.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), file.toPath());
                    return;
                } catch (IOException ignored) {
                }
            }
            Mlc.instance.saveResource(RESOURCE_PATH, false);
        }
    }

    public static boolean reload() {
        if (Mlc.instance == null) return false;
        initConfig();
        File file = new File(Mlc.instance.getDataFolder(), RESOURCE_PATH);
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
            PricingConfig parsedPricing = parsePricing(config.getConfigurationSection("pricing"));
            ConfigurationSection speciesSection = config.getConfigurationSection("species");
            if (speciesSection == null) {
                throw new IllegalArgumentException("缺少 species 配置节点");
            }

            List<FishSpecies> parsedList = new ArrayList<>();
            Map<String, FishSpecies> parsedMap = new HashMap<>();
            Set<String> configuredIds = new HashSet<>();

            for (String rawId : speciesSection.getKeys(false)) {
                ConfigurationSection entry = speciesSection.getConfigurationSection(rawId);
                if (entry == null) {
                    throw new IllegalArgumentException("鱼种 " + rawId + " 必须是配置节点");
                }
                String id = rawId.trim().toLowerCase(Locale.ROOT);
                if (id.isEmpty()) {
                    throw new IllegalArgumentException("鱼种 id 不能为空");
                }
                if (!configuredIds.add(id)) {
                    throw new IllegalArgumentException("鱼种 id 重复: " + id);
                }
                if (!entry.getBoolean("enabled", true)) {
                    continue;
                }
                FishSpecies species = parseSpecies(id, entry, FishType.byId(id));
                parsedMap.put(id, species);
                parsedList.add(species);
            }

            int appendedBuiltins = 0;
            for (FishType type : FishType.values()) {
                if (configuredIds.contains(type.id())) {
                    continue;
                }
                FishSpecies builtin = type.toDefaultSpecies();
                parsedMap.put(builtin.id(), builtin);
                parsedList.add(builtin);
                appendedBuiltins++;
            }
            if (appendedBuiltins > 0) {
                Mlc.instance.getLogger().info("已自动补充 " + appendedBuiltins
                        + " 种新增内置鱼类到当前鱼种池（如需在 fish/fish.yml 中单独调整它们，可备份并删除旧 fish/fish.yml 后重启/重载生成完整配置）。");
            }

            if (parsedList.isEmpty()) {
                throw new IllegalArgumentException("至少需要启用 1 种鱼");
            }

            pricing = parsedPricing;
            loadedSpecies = List.copyOf(parsedList);
            byId = Collections.unmodifiableMap(parsedMap);
            return true;
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            Mlc.instance.getLogger().severe("无法加载 fish/fish.yml，保留原有钓鱼配置: " + e.getMessage());
            return false;
        }
    }

    private static PricingConfig parsePricing(ConfigurationSection section) {
        if (section == null) return DEFAULT_PRICING;
        double featuredMult = section.getDouble("featured-multiplier", DEFAULT_PRICING.featuredMultiplier());
        int featuredCount = section.getInt("featured-count", DEFAULT_PRICING.featuredCount());
        double sizeMinMult = section.getDouble("size-min-multiplier", DEFAULT_PRICING.sizeMinMultiplier());
        double sizeMaxMult = section.getDouble("size-max-multiplier", DEFAULT_PRICING.sizeMaxMultiplier());
        double critMaxBonus = section.getDouble("crit-max-bonus", DEFAULT_PRICING.critMaxBonus());

        if (!Double.isFinite(featuredMult) || featuredMult < 1.0) {
            throw new IllegalArgumentException("pricing.featured-multiplier 必须 >= 1.0");
        }
        if (featuredCount < 0) {
            throw new IllegalArgumentException("pricing.featured-count 必须 >= 0");
        }
        if (!Double.isFinite(sizeMinMult) || sizeMinMult < 0.0
                || !Double.isFinite(sizeMaxMult) || sizeMaxMult < sizeMinMult) {
            throw new IllegalArgumentException("pricing.size-min-multiplier / size-max-multiplier 配置无效");
        }
        if (!Double.isFinite(critMaxBonus) || critMaxBonus < 0.0) {
            throw new IllegalArgumentException("pricing.crit-max-bonus 必须 >= 0.0");
        }
        return new PricingConfig(featuredMult, featuredCount, sizeMinMult, sizeMaxMult, critMaxBonus);
    }

    private static FishSpecies parseSpecies(String id, ConfigurationSection entry, FishType fallback) {
        String name = entry.getString("name", fallback != null ? fallback.displayName() : "");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("鱼种 " + id + " 缺少 name");
        }

        String matRaw = entry.getString("material", fallback != null ? fallback.material().name() : "");
        Material material = Material.matchMaterial(matRaw == null ? "" : matRaw.trim());
        if (material == null || !material.isItem() || material.isAir()) {
            throw new IllegalArgumentException("鱼种 " + id + " 的 material 无效: " + matRaw);
        }

        FishRarity rarity = parseEnum(
                entry.getString("rarity", fallback != null ? fallback.rarity().name() : null),
                FishRarity.class, id, "rarity"
        );
        Habitat habitat = parseEnum(
                entry.getString("habitat", fallback != null ? fallback.habitat().name() : Habitat.ANY.name()),
                Habitat.class, id, "habitat"
        );
        TimeCondition time = parseEnum(
                entry.getString("time", fallback != null ? fallback.time().name() : TimeCondition.ANY.name()),
                TimeCondition.class, id, "time"
        );
        WeatherCondition weather = parseEnum(
                entry.getString("weather", fallback != null ? fallback.weather().name() : WeatherCondition.ANY.name()),
                WeatherCondition.class, id, "weather"
        );

        double minCm = entry.contains("min-cm")
                ? entry.getDouble("min-cm")
                : (fallback != null ? fallback.minCm() : -1.0);
        double maxCm = entry.contains("max-cm")
                ? entry.getDouble("max-cm")
                : (fallback != null ? fallback.maxCm() : -1.0);
        double basePrice = entry.contains("base-price")
                ? entry.getDouble("base-price")
                : (fallback != null ? fallback.basePrice() : -1.0);

        if (!Double.isFinite(minCm) || minCm <= 0 || !Double.isFinite(maxCm) || maxCm < minCm) {
            throw new IllegalArgumentException("鱼种 " + id + " 的体长范围无效: " + minCm + " ~ " + maxCm);
        }
        if (!Double.isFinite(basePrice) || basePrice < 0) {
            throw new IllegalArgumentException("鱼种 " + id + " 的 base-price 无效: " + basePrice);
        }

        String flavor = entry.getString("flavor", fallback != null ? fallback.flavor() : "");
        if (flavor == null) flavor = "";

        String itemModel = entry.getString("item-model", null);
        if (itemModel != null && itemModel.isBlank()) {
            itemModel = null;
        }

        return new FishSpecies(id, name, material, rarity, minCm, maxCm, basePrice,
                habitat, time, weather, flavor, itemModel);
    }

    private static <E extends Enum<E>> E parseEnum(String raw, Class<E> type, String fishId, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("鱼种 " + fishId + " 缺少 " + field);
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("鱼种 " + fishId + " 的 " + field + " 无效: " + raw);
        }
    }

    public static List<FishSpecies> all() {
        return loadedSpecies;
    }

    public static FishSpecies byId(String id) {
        return id == null ? null : byId.get(id);
    }

    public static PricingConfig pricing() {
        return pricing;
    }

    public static Habitat detectHabitat(Location hookLoc) {
        if (hookLoc == null || hookLoc.getWorld() == null) return Habitat.ANY;
        World world = hookLoc.getWorld();
        String biomeKey = hookLoc.getBlock().getBiome().getKey().getKey().toLowerCase(Locale.ROOT);
        boolean undergroundCave = hookLoc.getBlockY() <= 45
                && !hookLoc.getBlock().getType().isAir()
                && !biomeKey.contains("ocean")
                && world.getHighestBlockYAt(hookLoc) > hookLoc.getBlockY() + 8;
        return detectHabitat(world.getEnvironment(), biomeKey, undergroundCave);
    }

    static Habitat detectHabitat(World.Environment environment, String rawBiomeKey, boolean undergroundCave) {
        if (environment == World.Environment.THE_END) {
            return Habitat.END;
        }
        if (environment == World.Environment.NETHER) {
            String biomeKey = rawBiomeKey == null ? "" : rawBiomeKey.toLowerCase(Locale.ROOT);
            if (biomeKey.contains("crimson")) return Habitat.CRIMSON_FOREST;
            if (biomeKey.contains("warped")) return Habitat.WARPED_FOREST;
            if (biomeKey.contains("soul_sand")) return Habitat.SOUL_SAND_VALLEY;
            if (biomeKey.contains("basalt")) return Habitat.BASALT_DELTAS;
            return Habitat.NETHER_WASTES;
        }
        String biomeKey = rawBiomeKey == null ? "" : rawBiomeKey.toLowerCase(Locale.ROOT);
        if (biomeKey.contains("cave") || biomeKey.contains("deep_dark") || undergroundCave) {
            return Habitat.CAVE;
        }
        if (biomeKey.contains("mushroom")) {
            return Habitat.MUSHROOM;
        }
        if (biomeKey.contains("cherry")) {
            return Habitat.CHERRY;
        }
        if (biomeKey.contains("deep_") && biomeKey.contains("ocean")) {
            return Habitat.DEEP_OCEAN;
        }
        if (biomeKey.contains("warm_ocean") || biomeKey.contains("lukewarm_ocean")) {
            return Habitat.WARM_OCEAN;
        }
        if (biomeKey.contains("swamp") || biomeKey.contains("mangrove")) {
            return Habitat.SWAMP;
        }
        if (biomeKey.contains("frozen") || biomeKey.contains("cold_ocean")
                || biomeKey.contains("snowy") || biomeKey.contains("ice")
                || biomeKey.contains("taiga") || biomeKey.contains("grove")
                || biomeKey.contains("jagged_peaks")) {
            return Habitat.COLD;
        }
        if (biomeKey.contains("ocean")) {
            return Habitat.OCEAN;
        }
        if (biomeKey.contains("jungle") || biomeKey.contains("bamboo")) {
            return Habitat.JUNGLE;
        }
        if (biomeKey.contains("beach") || biomeKey.contains("stony_shore")) {
            return Habitat.COAST;
        }
        if (biomeKey.contains("river")) {
            return Habitat.RIVER;
        }
        if (biomeKey.contains("dark_forest") || biomeKey.contains("pale_garden")) {
            return Habitat.DARK_FOREST;
        }
        if (biomeKey.contains("desert") || biomeKey.contains("badlands") || biomeKey.contains("savanna")) {
            return Habitat.ARID;
        }
        if (biomeKey.contains("meadow") || biomeKey.contains("windswept") || biomeKey.contains("stony_peaks")) {
            return Habitat.HIGHLAND;
        }
        if (biomeKey.contains("forest")) {
            return Habitat.FOREST;
        }
        if (biomeKey.contains("plains")) {
            return Habitat.PLAINS;
        }
        return Habitat.ANY;
    }

    public static Habitat resolveHabitat(Location hookLoc, boolean lavaFishing) {
        Habitat detected = detectHabitat(hookLoc);
        if (lavaFishing) {
            return detected.isNether() ? detected : Habitat.NETHER_WASTES;
        }
        return detected.isNether() ? Habitat.ANY : detected;
    }

    public static FishSpecies rollSpecies(Location hookLoc, int luckOfTheSea) {
        return rollSpecies(hookLoc, luckOfTheSea, null, false);
    }

    public static FishSpecies rollSpecies(Location hookLoc, int luckOfTheSea, FishBait bait) {
        return rollSpecies(hookLoc, luckOfTheSea, bait, false);
    }

    public static FishSpecies rollSpecies(Location hookLoc, int luckOfTheSea, FishBait bait, boolean lavaFishing) {
        Habitat habitat = resolveHabitat(hookLoc, lavaFishing);
        return rollSpecies(hookLoc, habitat, luckOfTheSea, bait, lavaFishing);
    }

    public static FishSpecies rollSpecies(Location hookLoc, Habitat habitat, int luckOfTheSea,
                                          FishBait bait, boolean lavaFishing) {
        List<FishSpecies> speciesPool = loadedSpecies;
        World world = hookLoc.getWorld();
        boolean isNight = world != null && world.getTime() >= 13000L && world.getTime() <= 23000L;
        boolean hasStorm = world != null && world.hasStorm();
        boolean isThundering = world != null && world.isThundering();
        boolean ignoreTimeWeather = bait == FishBait.WEATHER;
        int effectiveLuck = luckOfTheSea + switch (bait) {
            case RARE -> 3;
            case TREASURE, HEATPROOF -> 1;
            case null, default -> 0;
        };

        List<FishSpecies> candidates = new ArrayList<>();
        double totalWeight = 0.0;

        for (FishSpecies species : speciesPool) {
            if (lavaFishing) {
                if (species.habitat != habitat) continue;
            } else {
                if (species.habitat != Habitat.ANY && species.habitat != habitat) continue;
            }
            if (!ignoreTimeWeather) {
                if (species.time == TimeCondition.DAY && isNight) continue;
                if (species.time == TimeCondition.NIGHT && !isNight) continue;
                if (species.weather == WeatherCondition.RAIN && !hasStorm) continue;
                if (species.weather == WeatherCondition.THUNDER && !isThundering) continue;
            }

            double weight = weightFor(species, habitat, effectiveLuck);
            candidates.add(species);
            totalWeight += weight;
        }

        if (candidates.isEmpty() && lavaFishing) {
            for (FishSpecies species : speciesPool) {
                if (!species.habitat.isNether()) continue;
                double weight = weightFor(species, habitat, effectiveLuck);
                candidates.add(species);
                totalWeight += weight;
            }
        }

        if (candidates.isEmpty()) {
            return speciesPool.getFirst();
        }

        double roll = ThreadLocalRandom.current().nextDouble(totalWeight);
        double cursor = 0.0;
        for (FishSpecies species : candidates) {
            cursor += weightFor(species, habitat, effectiveLuck);
            if (roll <= cursor) {
                return species;
            }
        }
        return candidates.getLast();
    }

    private static double weightFor(FishSpecies species, Habitat currentHabitat, int luckOfTheSea) {
        double weight = species.rarity.baseWeight();
        if (species.habitat != Habitat.ANY && species.habitat == currentHabitat) {
            weight *= 1.4;
        }
        if (luckOfTheSea > 0) {
            weight *= switch (species.rarity) {
                case COMMON -> Math.max(0.55, 1.0 - luckOfTheSea * 0.12);
                case UNCOMMON -> 1.0 + luckOfTheSea * 0.12;
                case RARE -> 1.0 + luckOfTheSea * 0.30;
                case EPIC -> 1.0 + luckOfTheSea * 0.45;
                case LEGENDARY -> 1.0 + luckOfTheSea * 0.45;
            };
        }
        return weight;
    }

    public static List<FishSpecies> dailyFeatured(LocalDate date) {
        int count = pricing.featuredCount();
        List<FishSpecies> pool = new ArrayList<>(loadedSpecies);
        if (count <= 0 || pool.isEmpty()) return List.of();
        Collections.shuffle(pool, new Random(date.toEpochDay() * 31337L + 7919L));
        return List.copyOf(pool.subList(0, Math.min(count, pool.size())));
    }

    public String conditionLabel() {
        List<String> parts = new ArrayList<>();
        parts.add(habitat.displayName());
        if (time != TimeCondition.ANY) parts.add(time.displayName());
        if (weather != WeatherCondition.ANY) parts.add(weather.displayName());
        return String.join(" · ", parts);
    }
}
