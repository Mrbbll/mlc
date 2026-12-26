package com.mlc.mlc.mlcmain.mlcworld.fishing;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 创建与识别 {@code mlcworld} 季节性鱼类物品（使用 {@code mlc:seasonal_fish/*} 独立模型与 PDC）。
 */
public final class SeasonalFishItemFactory {
    private final NamespacedKey fishIdKey;
    private final NamespacedKey qualityKey;
    private final NamespacedKey lengthKey;

    public SeasonalFishItemFactory(JavaPlugin plugin) {
        this.fishIdKey = new NamespacedKey(plugin, "sf_fish_id");
        this.qualityKey = new NamespacedKey(plugin, "sf_quality");
        this.lengthKey = new NamespacedKey(plugin, "sf_length_cm");
    }

    public ItemStack createFish(SeasonalFishDefinition def, String quality, double lengthCm, int amount) {
        String normalizedQuality = quality == null ? "NORMAL" : quality.toUpperCase(Locale.ROOT);
        double roundedCm = Math.round(lengthCm * 10.0) / 10.0;

        ItemStack item = ItemStack.of(Material.PAPER, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();

        String star = switch (normalizedQuality) {
            case "GOLD" -> "<#ffd166>★ ";
            case "SILVER" -> "<#d8e3dc>☆ ";
            default -> "";
        };
        meta.itemName(miniMessage.deserialize("<!i>" + star + "<" + def.colorHex() + "><b>" + def.displayName()));
        NamespacedKey modelKey = NamespacedKey.fromString(def.itemModel());
        if (modelKey != null) {
            meta.setItemModel(modelKey);
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if (def.rarity().glint() || "GOLD".equals(normalizedQuality)) {
            meta.setEnchantmentGlintOverride(true);
        }

        String qualityLabel = switch (normalizedQuality) {
            case "GOLD" -> "<#ffd166>金星特级";
            case "SILVER" -> "<#d8e3dc>银星优质";
            default -> "<#aab8b0>普通";
        };
        double price = def.computePrice(normalizedQuality, roundedCm);

        List<Component> lore = new ArrayList<>();
        lore.add(miniMessage.deserialize("<!i><#aab8b0>" + def.description()));
        lore.add(miniMessage.deserialize("<!i> "));
        lore.add(miniMessage.deserialize("<!i><#71877a>季节：<#ffd166>" + def.seasonLabel()
                + " <#71877a>| 稀有度：<" + def.rarity().colorHex() + ">" + def.rarity().label()));
        lore.add(miniMessage.deserialize("<!i><#71877a>体长：<#d8e3dc>" + String.format(Locale.ROOT, "%.1f", roundedCm)
                + " cm <#71877a>| 品质：" + qualityLabel));
        lore.add(miniMessage.deserialize("<!i><#71877a>收购参考价：<#ffd166>" + String.format(Locale.ROOT, "%.1f", price) + " 水晶币"));
        lore.add(miniMessage.deserialize("<!i><#71877a>可投入 <#b8ffde>/farm sell <#71877a>收购箱出售"));
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(fishIdKey, PersistentDataType.STRING, def.id());
        pdc.set(qualityKey, PersistentDataType.STRING, normalizedQuality);
        pdc.set(lengthKey, PersistentDataType.DOUBLE, roundedCm);
        item.setItemMeta(meta);
        return item;
    }

    public String fishId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(fishIdKey, PersistentDataType.STRING);
    }

    public String quality(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return "NORMAL";
        }
        String q = item.getItemMeta().getPersistentDataContainer().get(qualityKey, PersistentDataType.STRING);
        return q == null ? "NORMAL" : q;
    }

    public double lengthCm(ItemStack item, SeasonalFishDefinition fallback) {
        if (item != null && !item.getType().isAir() && item.hasItemMeta()) {
            Double val = item.getItemMeta().getPersistentDataContainer().get(lengthKey, PersistentDataType.DOUBLE);
            if (val != null && val > 0) {
                return val;
            }
        }
        return fallback == null ? 20.0 : (fallback.minCm() + fallback.maxCm()) / 2.0;
    }
}
