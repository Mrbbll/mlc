package com.mlc.mlc.totalassault.reward;

import com.mlc.mlc.mlcmain.items.itemmannager.Cratesitems;
import com.mlc.mlc.mlcmain.items.itemmannager.Fesitems;
import com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** 解析奖励和商店配置中的物品字符串（支持 mlc / crate / fes / material）。 */
public final class RewardItemResolver {
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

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
