package com.mlc.mlcbot.data;

import java.io.IOException;
import java.util.Map;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Configuration access; reload is called off the server thread. */
public interface AiConfigRepository {
    YamlConfiguration loadInitial();
    YamlConfiguration reload() throws IOException, InvalidConfigurationException;
    default Map<String, AiProfileConfig> loadProfiles() { return Map.of(); }
}
