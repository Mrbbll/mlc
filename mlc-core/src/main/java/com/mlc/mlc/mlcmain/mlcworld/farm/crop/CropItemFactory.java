package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 创建与识别农场特殊作物种子、产物及初始农具（统一使用 PDC 打标与 {@code mlc:crops/*} 模型）。
 */
public final class CropItemFactory {
    public static final String ROLE_SEED = "seed";
    public static final String ROLE_PRODUCE = "produce";
    public static final String TOOL_HOE = "hoe";
    public static final String TOOL_WATERING_CAN = "watering_can";
    public static final int DEFAULT_CAN_CAPACITY = 16;

    private final NamespacedKey roleKey;
    private final NamespacedKey cropIdKey;
    private final NamespacedKey toolKey;
    private final NamespacedKey waterKey;
    private final NamespacedKey qualityKey;

    public CropItemFactory(JavaPlugin plugin) {
        this.roleKey = new NamespacedKey(plugin, "crop_role");
        this.cropIdKey = new NamespacedKey(plugin, "crop_id");
        this.toolKey = new NamespacedKey(plugin, "farm_tool");
        this.waterKey = new NamespacedKey(plugin, "water_level");
        this.qualityKey = new NamespacedKey(plugin, "crop_quality");
    }

    public ItemStack createSeed(CropDefinition def, int amount) {
        ItemStack item = ItemStack.of(Material.PAPER, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><" + def.colorHex() + "><b>" + def.displayName() + "种子"));
        applyModel(meta, def.seedModel());
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));

        List<Component> lore = new ArrayList<>();
        lore.add(miniMessage.deserialize("<!i><#aab8b0>" + def.description()));
        lore.add(miniMessage.deserialize("<!i> "));
        lore.add(miniMessage.deserialize("<!i><#71877a>适宜季节：<#ffd166>" + def.seasonLabel()));
        lore.add(miniMessage.deserialize("<!i><#71877a>生长阶段：<#d8e3dc>" + def.stages() + " 阶段"
                + (def.isRegrowable() ? " <#b8ffde>（可重复采收）" : "")));
        lore.add(miniMessage.deserialize("<!i><#71877a>限定世界：<#b8ffde>mlcworld 个人农场"));
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(roleKey, PersistentDataType.STRING, ROLE_SEED);
        pdc.set(cropIdKey, PersistentDataType.STRING, def.id());
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createProduce(CropDefinition def, int amount, String quality) {
        ItemStack item = ItemStack.of(Material.PAPER, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        String qualityTag = switch (quality) {
            case "GOLD" -> "<#ffd166>★ ";
            case "SILVER" -> "<#d8e3dc>☆ ";
            default -> "";
        };
        meta.itemName(miniMessage.deserialize("<!i>" + qualityTag + "<" + def.colorHex() + "><b>" + def.displayName()));
        applyModel(meta, def.produceModel());
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if ("GOLD".equals(quality)) {
            meta.setEnchantmentGlintOverride(true);
        }

        double priceMult = switch (quality) {
            case "GOLD" -> 1.5;
            case "SILVER" -> 1.25;
            default -> 1.0;
        };
        double price = Math.round(def.basePrice() * priceMult * 100.0) / 100.0;
        String qualityLabel = switch (quality) {
            case "GOLD" -> "<#ffd166>金星特级";
            case "SILVER" -> "<#d8e3dc>银星优质";
            default -> "<#aab8b0>普通";
        };

        List<Component> lore = new ArrayList<>();
        lore.add(miniMessage.deserialize("<!i><#aab8b0>" + def.description()));
        lore.add(miniMessage.deserialize("<!i> "));
        lore.add(miniMessage.deserialize("<!i><#71877a>品质：" + qualityLabel));
        lore.add(miniMessage.deserialize("<!i><#71877a>参考价值：<#ffd166>" + String.format(Locale.ROOT, "%.1f", price) + " 水晶币"));
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(roleKey, PersistentDataType.STRING, ROLE_PRODUCE);
        pdc.set(cropIdKey, PersistentDataType.STRING, def.id());
        pdc.set(qualityKey, PersistentDataType.STRING, quality);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createHoe() {
        ItemStack item = ItemStack.of(Material.IRON_HOE, 1);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><#ffd166><b>农场铁锄"));
        applyModel(meta, "mlc:crops/farm_hoe");
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.setUnbreakable(true);
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>右键草方块或泥土开垦耕地"),
                miniMessage.deserialize("<!i><#aab8b0>潜行右键作物铲除，潜行右键空耕地还原泥土"),
                miniMessage.deserialize("<!i><#71877a>限定世界：<#b8ffde>mlcworld 个人农场")
        ));
        meta.getPersistentDataContainer().set(toolKey, PersistentDataType.STRING, TOOL_HOE);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createWateringCan(int waterLevel) {
        int clamped = Math.max(0, Math.min(DEFAULT_CAN_CAPACITY, waterLevel));
        ItemStack item = ItemStack.of(Material.PAPER, 1);
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.itemName(miniMessage.deserialize("<!i><#76baff><b>铁制水壶"));
        applyModel(meta, "mlc:crops/watering_can");
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        updateCanLore(meta, clamped);
        applyCanDurability(meta, clamped);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(toolKey, PersistentDataType.STRING, TOOL_WATERING_CAN);
        pdc.set(waterKey, PersistentDataType.INTEGER, clamped);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createDisplayModelItem(String modelKey) {
        ItemStack item = ItemStack.of(Material.PAPER, 1);
        ItemMeta meta = item.getItemMeta();
        applyModel(meta, modelKey);
        item.setItemMeta(meta);
        return item;
    }

    public String seedCropId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        String role = pdc.get(roleKey, PersistentDataType.STRING);
        if (!ROLE_SEED.equals(role)) {
            return null;
        }
        return pdc.get(cropIdKey, PersistentDataType.STRING);
    }

    public String produceCropId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        String role = pdc.get(roleKey, PersistentDataType.STRING);
        if (!ROLE_PRODUCE.equals(role)) {
            return null;
        }
        return pdc.get(cropIdKey, PersistentDataType.STRING);
    }

    public String produceQuality(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return "NORMAL";
        }
        String q = item.getItemMeta().getPersistentDataContainer().get(qualityKey, PersistentDataType.STRING);
        return (q == null || q.isBlank()) ? "NORMAL" : q;
    }

    public String toolId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(toolKey, PersistentDataType.STRING);
    }

    public int getWaterLevel(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return 0;
        }
        Integer value = item.getItemMeta().getPersistentDataContainer().get(waterKey, PersistentDataType.INTEGER);
        return value == null ? 0 : value;
    }

    public void setWaterLevel(ItemStack item, int level) {
        if (item == null || !item.hasItemMeta()) {
            return;
        }
        int clamped = Math.max(0, Math.min(DEFAULT_CAN_CAPACITY, level));
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(waterKey, PersistentDataType.INTEGER, clamped);
        updateCanLore(meta, clamped);
        applyCanDurability(meta, clamped);
        item.setItemMeta(meta);
    }

    private void applyCanDurability(ItemMeta meta, int waterLevel) {
        if (meta instanceof Damageable damageable) {
            damageable.setMaxDamage(DEFAULT_CAN_CAPACITY);
            damageable.setDamage(Math.max(0, DEFAULT_CAN_CAPACITY - waterLevel));
        }
    }

    private void updateCanLore(ItemMeta meta, int level) {
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>右键水源装满，右键耕地/作物浇水"),
                miniMessage.deserialize("<!i><#71877a>剩余水量：<#76baff>" + level + " / " + DEFAULT_CAN_CAPACITY),
                miniMessage.deserialize("<!i><#71877a>限定世界：<#b8ffde>mlcworld 个人农场")
        ));
    }

    private static void applyModel(ItemMeta meta, String modelKey) {
        if (modelKey == null || modelKey.isBlank()) {
            return;
        }
        NamespacedKey key = NamespacedKey.fromString(modelKey);
        if (key != null) {
            meta.setItemModel(key);
        }
    }
}
