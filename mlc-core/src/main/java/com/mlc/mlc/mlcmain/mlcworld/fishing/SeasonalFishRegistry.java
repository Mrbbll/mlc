package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * {@code seasonal_fish.yml} 鱼种注册表与环境加权抽取器。
 */
public final class SeasonalFishRegistry {
    public static final String FILE_NAME = "seasonal_fish.yml";

    private final Map<String, SeasonalFishDefinition> byId;

    private SeasonalFishRegistry(Map<String, SeasonalFishDefinition> byId) {
        this.byId = Collections.unmodifiableMap(byId);
    }

    public static SeasonalFishRegistry load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.exists()) {
            plugin.saveResource(FILE_NAME, false);
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource(FILE_NAME)) {
            if (in != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(in, StandardCharsets.UTF_8));
                cfg.setDefaults(defaults);
            }
        } catch (Exception ignored) {
        }
        return fromYaml(cfg);
    }

    public static SeasonalFishRegistry fromYaml(YamlConfiguration cfg) {
        Map<String, SeasonalFishDefinition> map = new LinkedHashMap<>();
        ConfigurationSection section = cfg.getConfigurationSection("fish");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null) {
                    continue;
                }
                String id = key.trim().toLowerCase(Locale.ROOT);
                String name = entry.getString("name", id);
                String desc = entry.getString("description", "");
                Set<Season> seasons = parseSeasons(entry.getStringList("seasons"));
                SeasonalFishDefinition.Rarity rarity = SeasonalFishDefinition.Rarity.parse(entry.getString("rarity"));
                SeasonalFishDefinition.TimeWindow time = SeasonalFishDefinition.TimeWindow.parse(entry.getString("time"));
                SeasonalFishDefinition.WeatherRule weather = SeasonalFishDefinition.WeatherRule.parse(entry.getString("weather"));
                double minCm = Math.max(1.0, entry.getDouble("min-cm", 15.0));
                double maxCm = Math.max(minCm, entry.getDouble("max-cm", minCm + 15.0));
                double basePrice = Math.max(1.0, entry.getDouble("base-price", 30.0));
                double weight = Math.max(0.1, entry.getDouble("weight", 20.0));
                String color = entry.getString("color", "#b8ffde");
                String model = entry.getString("item-model", "mlc:seasonal_fish/" + id);
                map.put(id, new SeasonalFishDefinition(
                        id, name, desc, seasons, rarity, time, weather,
                        minCm, maxCm, basePrice, weight, color, model));
            }
        }
        return new SeasonalFishRegistry(map);
    }

    private static Set<Season> parseSeasons(List<String> rawList) {
        EnumSet<Season> result = EnumSet.noneOf(Season.class);
        if (rawList != null) {
            for (String s : rawList) {
                if (s == null) {
                    continue;
                }
                try {
                    result.add(Season.valueOf(s.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return result.isEmpty() ? EnumSet.allOf(Season.class) : result;
    }

    public SeasonalFishDefinition get(String id) {
        if (id == null) {
            return null;
        }
        return byId.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public Collection<SeasonalFishDefinition> all() {
        return byId.values();
    }

    public List<SeasonalFishDefinition> bySeason(Season season) {
        List<SeasonalFishDefinition> list = new ArrayList<>();
        for (SeasonalFishDefinition def : byId.values()) {
            if (def.availableIn(season)) {
                list.add(def);
            }
        }
        return list;
    }

    public List<SeasonalFishDefinition> candidates(Season season, int hourOfDay, WeatherState weather) {
        return candidates(season, hourOfDay, weather, false);
    }

    public List<SeasonalFishDefinition> candidates(Season season, int hourOfDay, WeatherState weather, boolean ignoreWeather) {
        List<SeasonalFishDefinition> exact = new ArrayList<>();
        for (SeasonalFishDefinition def : byId.values()) {
            boolean envMatch = def.availableIn(season)
                    && def.timeWindow().matchesHour(hourOfDay)
                    && (ignoreWeather || def.weatherRule().matches(weather));
            if (envMatch) {
                exact.add(def);
            }
        }
        if (!exact.isEmpty()) {
            return exact;
        }
        List<SeasonalFishDefinition> seasonal = bySeason(season);
        if (!seasonal.isEmpty()) {
            return seasonal;
        }
        return new ArrayList<>(byId.values());
    }

    public SeasonalFishDefinition roll(Season season, int hourOfDay, WeatherState weather, Random random) {
        return roll(season, hourOfDay, weather, FishingGearConfig.TackleStats.EMPTY, random);
    }

    public SeasonalFishDefinition roll(Season season, int hourOfDay, WeatherState weather,
                                       FishingGearConfig.TackleStats stats, Random random) {
        FishingGearConfig.TackleStats safeStats = stats == null ? FishingGearConfig.TackleStats.EMPTY : stats;
        List<SeasonalFishDefinition> pool = candidates(season, hourOfDay, weather, safeStats.ignoreWeather());
        if (pool.isEmpty()) {
            return null;
        }
        double totalWeight = 0.0;
        double[] weights = new double[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            SeasonalFishDefinition def = pool.get(i);
            double mult = switch (def.rarity()) {
                case RARE -> 1.0 + Math.max(0.0, safeStats.rareBonus());
                case LEGENDARY -> 1.0 + Math.max(0.0, safeStats.legendaryBonus());
                default -> 1.0;
            };
            weights[i] = def.weight() * mult;
            totalWeight += weights[i];
        }
        double pick = random.nextDouble() * totalWeight;
        double acc = 0.0;
        for (int i = 0; i < pool.size(); i++) {
            acc += weights[i];
            if (pick <= acc) {
                return pool.get(i);
            }
        }
        return pool.get(pool.size() - 1);
    }
}
