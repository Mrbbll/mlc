package com.mlc.mlc.totalassault.reward;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** 读取 totalassault/rewards.yml 中的单次通关、首通与排行结算奖励。 */
public final class RewardConfig {
    private static final String RESOURCE_PATH = "totalassault/rewards.yml";

    public record RankTier(String id, String displayName, int maxRank, double maxPercent, RewardBundle reward) {
        public boolean matches(int rank, int totalPlayers) {
            if (maxRank <= 0 && maxPercent <= 0.0) return true;
            if (maxRank > 0 && rank <= maxRank) return true;
            return maxPercent > 0.0 && totalPlayers > 0 && rank * 100.0 <= totalPlayers * maxPercent;
        }
    }

    private final Map<String, RewardBundle> clearRewards;
    private final Map<String, RewardBundle> firstClearRewards;
    private final List<RankTier> rankTiers;

    private RewardConfig(Map<String, RewardBundle> clearRewards,
                         Map<String, RewardBundle> firstClearRewards,
                         List<RankTier> rankTiers) {
        this.clearRewards = Map.copyOf(clearRewards);
        this.firstClearRewards = Map.copyOf(firstClearRewards);
        this.rankTiers = List.copyOf(rankTiers);
    }

    public static RewardConfig load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), RESOURCE_PATH);
        if (!file.exists()) {
            plugin.saveResource(RESOURCE_PATH, false);
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        Map<String, RewardBundle> clear = readDifficultySection(config.getConfigurationSection("clear"));
        Map<String, RewardBundle> firstClear = readDifficultySection(config.getConfigurationSection("first-clear"));
        List<RankTier> tiers = readRankTiers(config.getConfigurationSection("rank"));
        return new RewardConfig(clear, firstClear, tiers);
    }

    public RewardBundle clearReward(String difficulty) {
        if (difficulty == null) return RewardBundle.EMPTY;
        return clearRewards.getOrDefault(difficulty.toLowerCase(Locale.ROOT), RewardBundle.EMPTY);
    }

    public RewardBundle firstClearReward(String difficulty) {
        if (difficulty == null) return RewardBundle.EMPTY;
        return firstClearRewards.getOrDefault(difficulty.toLowerCase(Locale.ROOT), RewardBundle.EMPTY);
    }

    public Optional<RankTier> matchRankTier(int rank, int totalPlayers) {
        if (rank <= 0) return Optional.empty();
        for (RankTier tier : rankTiers) {
            if (tier.matches(rank, totalPlayers)) {
                return Optional.of(tier);
            }
        }
        return Optional.empty();
    }

    public List<RankTier> rankTiers() {
        return rankTiers;
    }

    private static Map<String, RewardBundle> readDifficultySection(ConfigurationSection section) {
        Map<String, RewardBundle> result = new LinkedHashMap<>();
        if (section == null) return result;
        for (String key : section.getKeys(false)) {
            ConfigurationSection sub = section.getConfigurationSection(key);
            if (sub == null) continue;
            result.put(key.toLowerCase(Locale.ROOT), readBundle(sub));
        }
        return result;
    }

    private static List<RankTier> readRankTiers(ConfigurationSection section) {
        List<RankTier> result = new ArrayList<>();
        if (section == null) return result;
        for (String key : section.getKeys(false)) {
            ConfigurationSection sub = section.getConfigurationSection(key);
            if (sub == null) continue;
            String display = sub.getString("display-name", key);
            int maxRank = sub.getInt("max-rank", 0);
            double maxPercent = sub.getDouble("max-percent", 0.0);
            result.add(new RankTier(key, display, maxRank, maxPercent, readBundle(sub)));
        }
        return result;
    }

    private static RewardBundle readBundle(ConfigurationSection section) {
        double money = Math.max(0.0, section.getDouble("money", 0.0));
        long coins = Math.max(0L, section.getLong("ta-coins", 0L));
        List<String> items = section.getStringList("items").stream()
                .filter(s -> s != null && !s.isBlank())
                .toList();
        List<String> commands = section.getStringList("commands").stream()
                .filter(s -> s != null && !s.isBlank())
                .toList();
        return new RewardBundle(money, coins, items, commands);
    }
}
