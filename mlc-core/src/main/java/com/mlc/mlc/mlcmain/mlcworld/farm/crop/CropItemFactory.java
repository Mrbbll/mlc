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

    public static final String GIFT_GOLDEN = "golden_gift";
    public static final String GIFT_MYSTERY_SEED = "mystery_seed";

    private final NamespacedKey roleKey;
    private final NamespacedKey cropIdKey;
    private final NamespacedKey toolKey;
    private final NamespacedKey toolTierKey;
    private final NamespacedKey waterKey;
    private final NamespacedKey qualityKey;
    private final NamespacedKey fertilizerKey;
    private final NamespacedKey decorationKey;
    private final NamespacedKey sprinklerKey;
    private final NamespacedKey giftBoxKey;

    public CropItemFactory(JavaPlugin plugin) {
        this.roleKey = new NamespacedKey(plugin, "crop_role");
        this.cropIdKey = new NamespacedKey(plugin, "crop_id");
        this.toolKey = new NamespacedKey(plugin, "farm_tool");
        this.toolTierKey = new NamespacedKey(plugin, "farm_tool_tier");
        this.waterKey = new NamespacedKey(plugin, "water_level");
        this.qualityKey = new NamespacedKey(plugin, "crop_quality");
        this.fertilizerKey = new NamespacedKey(plugin, "farm_fertilizer");
        this.decorationKey = new NamespacedKey(plugin, "farm_decoration");
        this.sprinklerKey = new NamespacedKey(plugin, "farm_sprinkler");
        this.giftBoxKey = new NamespacedKey(plugin, "farm_gift_box");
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
        return createHoe(FarmToolTier.IRON);
    }

    public ItemStack createHoe(FarmToolTier tier) {
        FarmToolTier safeTier = tier == null ? FarmToolTier.IRON : tier;
        Material mat = switch (safeTier) {
            case IRON, COPPER -> Material.IRON_HOE;
            case GOLD -> Material.GOLDEN_HOE;
            case IRIDIUM -> Material.NETHERITE_HOE;
        };
        ItemStack item = ItemStack.of(mat, 1);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><" + safeTier.colorHex() + "><b>" + safeTier.hoeDisplayName()));
        applyModel(meta, safeTier.hoeModel());
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.setUnbreakable(true);
        if (safeTier.glint()) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>左键或右键草方块或泥土开垦耕地"),
                miniMessage.deserialize("<!i><#aab8b0>潜行左键或右键：铲除作物、回收洒水器或还原单格耕地"),
                miniMessage.deserialize("<!i><#71877a>工具等级：<" + safeTier.colorHex() + ">Lv." + safeTier.level()
                        + " (" + safeTier.label() + ") <#71877a>| 开垦范围：<#ffd166>" + safeTier.areaLabel()),
                miniMessage.deserialize("<!i><#71877a>限定世界：<#b8ffde>mlcworld 个人农场")
        ));
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(toolKey, PersistentDataType.STRING, TOOL_HOE);
        pdc.set(toolTierKey, PersistentDataType.STRING, safeTier.name());
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createWateringCan(int waterLevel) {
        return createWateringCan(FarmToolTier.IRON, waterLevel);
    }

    public ItemStack createWateringCan(FarmToolTier tier, int waterLevel) {
        FarmToolTier safeTier = tier == null ? FarmToolTier.IRON : tier;
        int cap = safeTier.canCapacity();
        int clamped = Math.max(0, Math.min(cap, waterLevel));
        ItemStack item = ItemStack.of(Material.PAPER, 1);
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.itemName(miniMessage.deserialize("<!i><" + safeTier.colorHex() + "><b>" + safeTier.canDisplayName()));
        applyModel(meta, safeTier.canModel(clamped <= 0));
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if (safeTier.glint()) {
            meta.setEnchantmentGlintOverride(true);
        }
        updateCanLore(meta, safeTier, clamped);
        applyCanDurability(meta, cap, clamped);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(toolKey, PersistentDataType.STRING, TOOL_WATERING_CAN);
        pdc.set(toolTierKey, PersistentDataType.STRING, safeTier.name());
        pdc.set(waterKey, PersistentDataType.INTEGER, clamped);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createFertilizer(FarmFertilizer fertilizer, int amount) {
        ItemStack item = ItemStack.of(Material.PAPER, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><" + fertilizer.colorHex() + "><b>" + fertilizer.displayName()));
        applyModel(meta, fertilizer.itemModel());
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>" + fertilizer.description()),
                miniMessage.deserialize("<!i> "),
                miniMessage.deserialize("<!i><#71877a>用法：<#d8e3dc>右键农场耕地或已种植作物施撒"),
                miniMessage.deserialize("<!i><#71877a>限定世界：<#b8ffde>mlcworld 个人农场")
        ));
        meta.getPersistentDataContainer().set(fertilizerKey, PersistentDataType.STRING, fertilizer.id());
        item.setItemMeta(meta);
        return item;
    }

    public FarmFertilizer fertilizer(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return FarmFertilizer.fromId(item.getItemMeta().getPersistentDataContainer().get(fertilizerKey, PersistentDataType.STRING));
    }

    public FarmStructure.Kind blueprintType(ItemStack item) {
        if (item == null || item.getType() != Material.PAPER || !item.hasItemMeta()) return null;
        return FarmStructure.Kind.from(item.getItemMeta().getPersistentDataContainer()
                .get(decorationKey, PersistentDataType.STRING));
    }

    public ItemStack blueprint(FarmStructure.Kind kind) {
        ItemStack item = createDisplayModelItem(kind.icon());
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><#ffd166>" + kind.label + "蓝图"));
        meta.getPersistentDataContainer().set(decorationKey, PersistentDataType.STRING, kind.id);
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#b8ffde>" + kind.size() + " · " + kind.help),
                miniMessage.deserialize("<!i><#d8e3dc>瞄准地基中心，潜行右键旋转，右键建造"),
                miniMessage.deserialize("<!i><#aab8b0>持农场锄头潜行点击可回收")));
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createDecoration(FarmDecoration type) {
        ItemStack item = ItemStack.of(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><#ffd166><b>" + type.displayName()));
        applyModel(meta, type.itemModel());
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>" + type.description()),
                miniMessage.deserialize("<!i> "),
                miniMessage.deserialize("<!i><#71877a>右键农场地面放置，空手或潜行右键收回")
        ));
        meta.getPersistentDataContainer().set(decorationKey, PersistentDataType.STRING, type.id());
        item.setItemMeta(meta);
        return item;
    }

    public FarmDecoration decoration(ItemStack item) {
        if (item == null || item.getType() != Material.PAPER || !item.hasItemMeta()) return null;
        return FarmDecoration.fromId(item.getItemMeta().getPersistentDataContainer()
                .get(decorationKey, PersistentDataType.STRING));
    }

    public ItemStack createSprinkler(FarmSprinklerTier tier, int amount) {
        ItemStack item = ItemStack.of(Material.PAPER, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><" + tier.colorHex() + "><b>" + tier.displayName()));
        applyModel(meta, tier.itemModel());
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if (tier.glint()) {
            meta.setEnchantmentGlintOverride(true);
        }
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>" + tier.description()),
                miniMessage.deserialize("<!i> "),
                miniMessage.deserialize("<!i><#71877a>自动浇灌范围：<#ffd166>" + tier.areaLabel()),
                miniMessage.deserialize("<!i><#71877a>用法：<#d8e3dc>右键地面放置，持农场锄头潜行左键或右键回收"),
                miniMessage.deserialize("<!i><#71877a>限定世界：<#b8ffde>mlcworld 个人农场")
        ));
        meta.getPersistentDataContainer().set(sprinklerKey, PersistentDataType.STRING, tier.id());
        item.setItemMeta(meta);
        return item;
    }

    public FarmSprinklerTier sprinklerTier(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return FarmSprinklerTier.fromId(item.getItemMeta().getPersistentDataContainer().get(sprinklerKey, PersistentDataType.STRING));
    }

    public ItemStack createGoldenGiftBox(int amount) {
        ItemStack item = ItemStack.of(Material.PAPER, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><#ffd166><b>委托全勤黄金礼盒"));
        applyModel(meta, "mlc:crops/golden_gift_box");
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.setEnchantmentGlintOverride(true);
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>完成每日全部 3 份季节委托的专属嘉奖"),
                miniMessage.deserialize("<!i> "),
                miniMessage.deserialize("<!i><#71877a>右键开启随机获得：<#ffd166>水晶币 + 养殖饲料 + 稀有鱼饵")
        ));
        meta.getPersistentDataContainer().set(giftBoxKey, PersistentDataType.STRING, GIFT_GOLDEN);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createMysterySeedBox(int amount) {
        ItemStack item = ItemStack.of(Material.PAPER, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<!i><#b8ffde><b>时令神秘种子礼盒"));
        applyModel(meta, "mlc:crops/mystery_seed_box");
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>右键开启随机获得 6~10 份当季作物种子"),
                miniMessage.deserialize("<!i><#71877a>有惊喜几率开出额外养殖饲料！")
        ));
        meta.getPersistentDataContainer().set(giftBoxKey, PersistentDataType.STRING, GIFT_MYSTERY_SEED);
        item.setItemMeta(meta);
        return item;
    }

    public String giftBoxType(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(giftBoxKey, PersistentDataType.STRING);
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

    public FarmToolTier toolTier(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return FarmToolTier.IRON;
        }
        String raw = item.getItemMeta().getPersistentDataContainer().get(toolTierKey, PersistentDataType.STRING);
        return FarmToolTier.parse(raw);
    }

    public int canCapacity(ItemStack item) {
        return toolTier(item).canCapacity();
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
        FarmToolTier tier = toolTier(item);
        int cap = tier.canCapacity();
        int clamped = Math.max(0, Math.min(cap, level));
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(waterKey, PersistentDataType.INTEGER, clamped);
        applyModel(meta, tier.canModel(clamped <= 0));
        updateCanLore(meta, tier, clamped);
        applyCanDurability(meta, cap, clamped);
        item.setItemMeta(meta);
    }

    private void applyCanDurability(ItemMeta meta, int capacity, int waterLevel) {
        if (meta instanceof Damageable damageable) {
            damageable.setMaxDamage(capacity);
            damageable.setDamage(Math.max(0, capacity - waterLevel));
        }
    }

    private void updateCanLore(ItemMeta meta, FarmToolTier tier, int level) {
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>右键水源装满，右键耕地/作物范围浇水"),
                miniMessage.deserialize("<!i><#71877a>工具等级：<" + tier.colorHex() + ">Lv." + tier.level()
                        + " (" + tier.label() + ") <#71877a>| 浇水范围：<#ffd166>" + tier.areaLabel()),
                miniMessage.deserialize("<!i><#71877a>剩余水量：<#76baff>" + level + " / " + tier.canCapacity()),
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
