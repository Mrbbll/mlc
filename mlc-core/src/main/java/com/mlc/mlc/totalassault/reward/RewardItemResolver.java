package com.mlc.mlc.totalassault.reward;

import com.mlc.mlc.mlcmain.items.itemmannager.Cratesitems;
import com.mlc.mlc.mlcmain.items.itemmannager.Fesitems;
import com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems;
import com.mlc.mlc.totalassault.TaText;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** 解析奖励和商店配置中的物品字符串（支持 mlc / crate / fes / material）。 */
public final class RewardItemResolver {
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    /** 全服通用的金币精灵图（与 Mlcmenu / buildershop 一致）。 */
    public static final String MONEY_SPRITE = "<!shadow><white><sprite:items:\"mlc:item/crystal_coin\">";
    /** 总力战硬币精灵图。 */
    public static final String TA_COIN_SPRITE = "<!shadow><white><sprite:items:\"mlc:item/ta_coin\">";

    private RewardItemResolver() {}

    public static Optional<ItemStack> resolve(String rawSpec) {
        if (rawSpec == null || rawSpec.isBlank()) return Optional.empty();
        String[] parts = rawSpec.trim().split("\\s+");
        if (parts.length == 0 || parts.length > 2) return Optional.empty();
        int amount = 1;
        if (parts.length == 2) {
            try {
                amount = Integer.parseInt(parts[1]);
                if (amount <= 0) return Optional.empty();
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        String token = parts[0];
        int colon = token.indexOf(':');
        if (colon <= 0 || colon >= token.length() - 1) return Optional.empty();
        String source = token.substring(0, colon).toLowerCase(Locale.ROOT);
        String key = token.substring(colon + 1);

        ItemStack base = switch (source) {
            case "mlc" -> lookupById(Mlcitems.itemsmap, key);
            case "crate" -> lookupById(Cratesitems.itemsmap, key);
            case "fes" -> lookupById(Fesitems.itemsmap, key);
            case "material" -> lookupMaterial(key);
            default -> null;
        };
        if (base == null || base.getType().isAir()) return Optional.empty();
        ItemStack copy = base.clone();
        copy.setAmount(amount);
        return Optional.of(copy);
    }

    /** 返回供菜单或聊天展示的简短物品名与数量（如“抽奖箱子 x3”）。 */
    public static String describe(String rawSpec) {
        Optional<ItemStack> resolved = resolve(rawSpec);
        if (resolved.isEmpty()) return rawSpec == null ? "未知物品" : rawSpec;
        ItemStack item = resolved.get();
        String name = PLAIN.serialize(item.effectiveName());
        if (name.isBlank()) name = item.getType().name();
        return name + " x" + item.getAmount();
    }

    /** 根据物品的 item_model 或原版材质生成 MiniMessage 精灵图标签。 */
    public static String spriteTag(ItemStack item) {
        if (item == null || item.getType().isAir()) return "";
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasItemModel()) {
            NamespacedKey model = meta.getItemModel();
            if (model != null) {
                return "<!shadow><white><sprite:items:\"" + model.getNamespace() + ":item/" + model.getKey() + "\">";
            }
        }
        NamespacedKey key = item.getType().getKey();
        return "<!shadow><white><sprite:items:\"" + key.getNamespace() + ":item/" + key.getKey() + "\">";
    }

    /** 紧凑精灵图格式（适合菜单 Lore）：精灵图 + x数量。 */
    public static String describeCompactWithSprite(String rawSpec) {
        Optional<ItemStack> resolved = resolve(rawSpec);
        if (resolved.isEmpty()) return "<#b8ffde>" + TaText.escape(rawSpec == null ? "未知物品" : rawSpec);
        ItemStack item = resolved.get();
        return spriteTag(item) + "<#b8ffde>x" + item.getAmount();
    }

    /** 完整精灵图格式（适合聊天栏通知）：精灵图 + 物品名 x数量。 */
    public static String describeWithSprite(String rawSpec) {
        Optional<ItemStack> resolved = resolve(rawSpec);
        if (resolved.isEmpty()) return "<#b8ffde>" + TaText.escape(rawSpec == null ? "未知物品" : rawSpec);
        ItemStack item = resolved.get();
        String name = PLAIN.serialize(item.effectiveName());
        if (name.isBlank()) name = item.getType().name();
        return spriteTag(item) + " <#b8ffde>" + TaText.escape(name) + " x" + item.getAmount();
    }

    private static ItemStack lookupById(Map<Integer, ItemStack> map, String idText) {
        if (map == null) return null;
        try {
            return map.get(Integer.parseInt(idText));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static ItemStack lookupMaterial(String materialName) {
        Material material = Material.matchMaterial(materialName.toUpperCase(Locale.ROOT));
        if (material == null || !material.isItem() || material.isAir()) return null;
        return ItemStack.of(material);
    }
}
