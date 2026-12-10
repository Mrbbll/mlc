package com.mlc.mlcbot.data;

import java.io.File;
import java.io.IOException;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class YamlAiConfigRepository implements AiConfigRepository {
    private final JavaPlugin plugin;
    private final File file;

    public YamlAiConfigRepository(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "ai-player.yml");
    }

    @Override public YamlConfiguration loadInitial() {
        if (!file.exists()) plugin.saveResource("ai-player.yml", false);
        return YamlConfiguration.loadConfiguration(file);
    }

    @Override public YamlConfiguration reload() throws IOException, InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.load(file);
        return config;
    }
}
