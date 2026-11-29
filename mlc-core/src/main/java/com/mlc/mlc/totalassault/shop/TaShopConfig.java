package com.mlc.mlc.totalassault.shop;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 读取 totalassault/shop.yml 中的总力战硬币兑换商品。 */
public final class TaShopConfig {
    private static final String RESOURCE_PATH = "totalassault/shop.yml";

    public enum LimitType {
        ACTIVITY("本期活动限购"),
        DAILY("每日限购"),
        LIFETIME("永久限购"),
        UNLIMITED("不限购");

        private final String label;

        LimitType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static LimitType parse(String raw) {
            if (raw == null || raw.isBlank()) return UNLIMITED;
            try {
                return LimitType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return UNLIMITED;
            }
        }
    }

    public record ShopEntry(String id, String itemSpec, long cost, LimitType limitType, int limit) {}

    private final List<ShopEntry> entries;

    private TaShopConfig(List<ShopEntry> entries) {
        this.entries = List.copyOf(entries);
    }

    public static TaShopConfig load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), RESOURCE_PATH);
        if (!file.exists()) {
            plugin.saveResource(RESOURCE_PATH, false);
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        List<ShopEntry> list = new ArrayList<>();
        ConfigurationSection items = config.getConfigurationSection("items");
        if (items != null) {
            for (String id : items.getKeys(false)) {
                ConfigurationSection sub = items.getConfigurationSection(id);
                if (sub == null) continue;
                String itemSpec = sub.getString("item", "").trim();
                if (itemSpec.isBlank()) continue;
                long cost = Math.max(0L, sub.getLong("cost", 0L));
                LimitType limitType = LimitType.parse(sub.getString("limit-type", "UNLIMITED"));
                int limit = Math.max(0, sub.getInt("limit", 0));
                if (limitType != LimitType.UNLIMITED && limit <= 0) {
                    limitType = LimitType.UNLIMITED;
                }
                list.add(new ShopEntry(id, itemSpec, cost, limitType, limit));
            }
        }
        return new TaShopConfig(list);
    }

    public List<ShopEntry> entries() {
        return entries;
    }
}
