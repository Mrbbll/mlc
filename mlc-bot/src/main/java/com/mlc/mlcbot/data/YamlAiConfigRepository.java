package com.mlc.mlcbot.data;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class YamlAiConfigRepository implements AiConfigRepository {
    private final JavaPlugin plugin;
    private final File file;
    private final File profilesDir;

    public YamlAiConfigRepository(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "ai-player.yml");
        this.profilesDir = new File(plugin.getDataFolder(), "ai-profiles");
    }

    @Override public YamlConfiguration loadInitial() {
        if (!file.exists()) plugin.saveResource("ai-player.yml", false);
        if (!profilesDir.exists()) profilesDir.mkdirs();
        return YamlConfiguration.loadConfiguration(file);
    }

    @Override public YamlConfiguration reload() throws IOException, InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.load(file);
        return config;
    }

    @Override public Map<String, AiProfileConfig> loadProfiles() {
        if (!profilesDir.isDirectory()) return Map.of();
        File[] files = profilesDir.listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            return (lower.endsWith(".yml") || lower.endsWith(".yaml"))
                    && !name.startsWith("_") && !name.startsWith(".");
        });
        if (files == null || files.length == 0) return Map.of();
        Map<String, AiProfileConfig> profiles = new HashMap<>();
        for (File profileFile : files) {
            String fileName = profileFile.getName();
            int dot = fileName.lastIndexOf('.');
            String key = (dot > 0 ? fileName.substring(0, dot) : fileName).toLowerCase(Locale.ROOT);
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.load(profileFile);
                profiles.put(key, AiProfileConfig.fromYaml(key, yaml));
            } catch (IOException | InvalidConfigurationException ex) {
                plugin.getLogger().warning("加载 AI 角色配置失败 (" + fileName + "): " + ex.getMessage());
            }
        }
        return Map.copyOf(profiles);
    }
}
