package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 副手鱼饵类型与物品构建工具。
 */
public enum FishBait {

    SWIFT("swift", "疾速鱼饵", Material.SUGAR, "<#6ee7ff>", 15.0,
            "咬钩时间缩短约 40%，拉鱼指针减速 10%"),
    RARE("rare", "珍稀鱼饵", Material.PRISMARINE_CRYSTALS, "<#c77dff>", 35.0,
            "大幅提升稀有~传说鱼概率，体长额外 +10%"),
    WEATHER("weather", "异象鱼饵", Material.GLOW_INK_SAC, "<#4cc9f0>", 30.0,
            "无视昼夜与雨雷限制，体长额外 +5%"),
    TREASURE("treasure", "寻宝鱼饵", Material.AMETHYST_SHARD, "<#ffd166>", 35.0,
            "大幅提升沉船宝箱掉率，略微提升稀有度"),
    HEATPROOF("heatproof", "耐高温鱼饵", Material.MAGMA_CREAM, "<#ff7b39>", 30.0,
            "下界岩浆垂钓专用（需搭配下界合金钓竿），略微提升稀有度");

    public static final NamespacedKey KEY_FISH_BAIT = new NamespacedKey(Mlc.instance, "fish_bait");

    private static final Map<String, FishBait> BY_ID;

    static {
        Map<String, FishBait> map = new HashMap<>();
        for (FishBait bait : values()) {
            map.put(bait.id, bait);
        }
        BY_ID = Collections.unmodifiableMap(map);
    }

    private final String id;
    private final String displayName;
    private final Material material;
    private final String colorTag;
    private final double defaultPrice;
    private final String description;

    FishBait(String id, String displayName, Material material, String colorTag,
             double defaultPrice, String description) {
        this.id = id;
        this.displayName = displayName;
        this.material = material;
        this.colorTag = colorTag;
        this.defaultPrice = defaultPrice;
        this.description = description;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public Material material() {
        return material;
    }

    public String colorTag() {
        return colorTag;
    }

    public double defaultPrice() {
        return defaultPrice;
    }

    public String description() {
        return description;
    }

    public ItemStack createItem(int amount) {
        ItemStack item = ItemStack.of(material, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<b>" + colorTag + displayName));
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.setEnchantmentGlintOverride(true);
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>垂钓专用的副手特制鱼饵"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>" + description),
                miniMessage.deserialize("<!i><#ffd166>» 放入副手后，咬钩进入拉竿小游戏即消耗 1 个")
        ));
        meta.getPersistentDataContainer().set(KEY_FISH_BAIT, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    public Component styledName() {
        return miniMessage.deserialize("<!i><b>" + colorTag + displayName);
    }

    public static FishBait fromItem(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;
        String raw = meta.getPersistentDataContainer().get(KEY_FISH_BAIT, PersistentDataType.STRING);
        return byId(raw);
    }

    public static FishBait byId(String id) {
        if (id == null || id.isBlank()) return null;
        return BY_ID.get(id.trim().toLowerCase(Locale.ROOT));
    }
}
