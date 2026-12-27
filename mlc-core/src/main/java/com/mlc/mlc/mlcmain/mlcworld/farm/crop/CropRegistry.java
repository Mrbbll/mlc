package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.Season;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * 读取并缓存 {@code crops.yml} 中的自定义作物定义。
 */
public final class CropRegistry {
    public static final String FILE_NAME = "crops.yml";

    private volatile Map<String, CropDefinition> crops = Map.of();

    public boolean reload(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.exists()) {
            plugin.saveResource(FILE_NAME, false);
        }
        FileConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        return loadFrom(cfg, plugin.getLogger());
    }

    public boolean loadFrom(FileConfiguration cfg, Logger logger) {
        ConfigurationSection section = cfg.getConfigurationSection("crops");
        if (section == null) {
            if (logger != null) {
                logger.warning("[mlcworld-crop] crops.yml 缺少 crops 节点");
            }
            return false;
        }

        Map<String, CropDefinition> loaded = new LinkedHashMap<>();
        for (String id : section.getKeys(false)) {
            ConfigurationSection c = section.getConfigurationSection(id);
            if (c == null) {
                continue;
            }
            String normalizedId = id.trim().toLowerCase(Locale.ROOT);
            String displayName = c.getString("display-name", normalizedId);
            String description = c.getString("description", "");

            Set<Season> seasons = EnumSet.noneOf(Season.class);
            for (String s : c.getStringList("seasons")) {
                try {
                    seasons.add(Season.valueOf(s.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    if (logger != null) {
                        logger.warning("[mlcworld-crop] 作物 " + normalizedId + " 包含无效季节：" + s);
                    }
                }
            }

            List<String> stageModels = new ArrayList<>(c.getStringList("stage-models"));
            int stages = Math.max(1, c.getInt("stages", stageModels.isEmpty() ? 3 : stageModels.size()));
            if (stageModels.isEmpty()) {
                for (int i = 0; i < stages; i++) {
                    stageModels.add("mlc:crops/" + normalizedId + "_stage_" + i);
                }
            }

            int regrowStage = c.getInt("regrow-stage", -1);
            int harvestMin = Math.max(1, c.getInt("harvest-min", 1));
            int harvestMax = Math.max(harvestMin, c.getInt("harvest-max", harvestMin));
            double basePrice = Math.max(0.0, c.getDouble("base-price", 10.0));
            double seedPrice = Math.max(0.0, c.getDouble("seed-price", Math.max(5.0, Math.round(basePrice * 0.5))));
            String color = c.getString("color", "#b8ffde");
            String seedModel = c.getString("seed-model", "mlc:crops/" + normalizedId + "_seed");
            String produceModel = c.getString("produce-model", "mlc:crops/" + normalizedId);

            loaded.put(normalizedId, new CropDefinition(
                    normalizedId,
                    displayName,
                    description,
                    Collections.unmodifiableSet(seasons.isEmpty() ? EnumSet.allOf(Season.class) : seasons),
                    stages,
                    regrowStage,
                    harvestMin,
                    harvestMax,
                    seedPrice,
                    basePrice,
                    color,
                    seedModel,
                    produceModel,
                    List.copyOf(stageModels)
            ));
        }

        if (loaded.isEmpty()) {
            return false;
        }
        this.crops = Collections.unmodifiableMap(loaded);
        return true;
    }

    public CropDefinition get(String id) {
        if (id == null) {
            return null;
        }
        return crops.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public Collection<CropDefinition> all() {
        return crops.values();
    }

    public List<String> ids() {
        return List.copyOf(crops.keySet());
    }

    public List<CropDefinition> cropsForSeason(Season season) {
        List<CropDefinition> list = new ArrayList<>();
        for (CropDefinition def : crops.values()) {
            if (def.growsIn(season)) {
                list.add(def);
            }
        }
        return list;
    }
}
