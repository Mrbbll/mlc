package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.fish.FishSpecies.FishRarity;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DamageResistant;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 自定义鱼类物品生成与 PDC 读写工具。
 */
public final class FishItemFactory {

    public static final String MONEY_SPRITE = "<!shadow><white><sprite:items:\"mlc:item/crystal_coin\">";

    public static final NamespacedKey KEY_FISH_ID = new NamespacedKey(Mlc.instance, "fish_id");
    public static final NamespacedKey KEY_FISH_RARITY = new NamespacedKey(Mlc.instance, "fish_rarity");
    public static final NamespacedKey KEY_FISH_SIZE = new NamespacedKey(Mlc.instance, "fish_size");
    public static final NamespacedKey KEY_FISH_PRICE = new NamespacedKey(Mlc.instance, "fish_price");
    public static final NamespacedKey KEY_FISH_CRIT = new NamespacedKey(Mlc.instance, "fish_crit");
    public static final NamespacedKey KEY_FISH_TRAIT = new NamespacedKey(Mlc.instance, "fish_trait");
    public static final NamespacedKey KEY_NETHERITE_ROD = new NamespacedKey(Mlc.instance, "netherite_fishing_rod");
    public static final int NETHERITE_ROD_MAX_DURABILITY = 384;

    private static final String[] TRAITS = {
            "活蹦乱跳", "鳞光闪耀", "肥美饱满", "身手矫健",
            "沉甸甸的", "晶莹剔透", "线条流畅", "野性十足",
            "憨态可掬", "水润鲜亮"
    };

    private FishItemFactory() {
    }

    public static double rollSizeCm(FishSpecies species, int perfectHits, int totalRounds) {
        return rollSizeCm(species, perfectHits, totalRounds, null);
    }

    public static double rollSizeCm(FishSpecies species, int perfectHits, int totalRounds, FishBait bait) {
        double min = species.minCm();
        double max = species.maxCm();
        // 使用偏向中位数的双随机平均分布，偶尔出现极小或极大个体
        double u = (ThreadLocalRandom.current().nextDouble() + ThreadLocalRandom.current().nextDouble()) * 0.5;
        double critBonus = totalRounds > 0 ? 0.14 * ((double) perfectHits / totalRounds) : 0.0;
        double baitBonus = bait == FishBait.RARE ? 0.10 : (bait == FishBait.WEATHER ? 0.05 : 0.0);
        double ratio = Math.min(1.0, Math.max(0.0, u + critBonus + baitBonus));
        double size = min + (max - min) * ratio;
        return round2(size);
    }

    public static ItemStack createFish(FishSpecies species, double sizeCm, int perfectHits,
                                       int totalRounds, String catcherName, String habitatName) {
        ItemStack item = ItemStack.of(species.material());
        ItemMeta meta = item.getItemMeta();
        FishRarity rarity = species.rarity();

        double min = species.minCm();
        double max = species.maxCm();
        double sizeRatio = max > min ? Math.max(0.0, Math.min(1.0, (sizeCm - min) / (max - min))) : 0.5;

        String gradeLabel = gradeLabel(sizeRatio);
        String trait = TRAITS[ThreadLocalRandom.current().nextInt(TRAITS.length)];
        boolean fullCrit = totalRounds > 0 && perfectHits >= totalRounds;

        FishSpecies.PricingConfig pricing = FishSpecies.pricing();
        double sizeMult = pricing.sizeMinMultiplier()
                + sizeRatio * (pricing.sizeMaxMultiplier() - pricing.sizeMinMultiplier());
        double critMult = 1.0 + (totalRounds > 0
                ? pricing.critMaxBonus() * ((double) perfectHits / totalRounds) : 0.0);
        double basePrice = round2(species.basePrice() * sizeMult * critMult);

        meta.itemName(miniMessage.deserialize("<b>" + rarity.colorTag() + species.displayName()));
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.setMaxStackSize(1);
        if (species.itemModel() != null) {
            NamespacedKey modelKey = NamespacedKey.fromString(species.itemModel());
            if (modelKey != null) {
                meta.setItemModel(modelKey);
            }
        }
        if (rarity.hasGlint() || fullCrit) {
            meta.setEnchantmentGlintOverride(true);
        }

        List<Component> lore = new ArrayList<>();
        lore.add(miniMessage.deserialize("<!i><#aab8b0>" + species.flavor()));
        lore.add(miniMessage.deserialize("<!i> "));
        lore.add(miniMessage.deserialize("<!i><#71877a>稀有度：" + rarity.colorTag() + rarity.label()));
        lore.add(miniMessage.deserialize("<!i><#71877a>体长：<#ffd166>"
                + String.format(Locale.ROOT, "%.1f cm", sizeCm) + " <#aab8b0>· " + gradeLabel));
        lore.add(miniMessage.deserialize("<!i><#71877a>品相：<#d8e3dc>" + trait));
        lore.add(miniMessage.deserialize("<!i><#71877a>水域：<#b8ffde>" + habitatName));
        if (perfectHits > 0) {
            lore.add(miniMessage.deserialize("<!i><#71877a>手法：<#ffd166>"
                    + (fullCrit ? "★ 完美收竿 (全暴击)" : "精准卡点 ×" + perfectHits)));
        }
        lore.add(miniMessage.deserialize("<!i><#71877a>钓手：<#d8e3dc>" + catcherName));
        lore.add(miniMessage.deserialize("<!i><#71877a>参考收购价：<#ffd166>" + formatPrice(basePrice) + " " + MONEY_SPRITE));
        lore.add(miniMessage.deserialize("<!i><#555e59>» 可在 /menu → 渔市中心 出售"));
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(KEY_FISH_ID, PersistentDataType.STRING, species.id());
        pdc.set(KEY_FISH_RARITY, PersistentDataType.STRING, rarity.name());
        pdc.set(KEY_FISH_SIZE, PersistentDataType.DOUBLE, sizeCm);
        pdc.set(KEY_FISH_PRICE, PersistentDataType.DOUBLE, basePrice);
        pdc.set(KEY_FISH_CRIT, PersistentDataType.BYTE, (byte) Math.min(127, perfectHits));
        pdc.set(KEY_FISH_TRAIT, PersistentDataType.STRING, trait);

        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack createNetheriteRod() {
        ItemStack rod = ItemStack.of(Material.FISHING_ROD);
        ItemMeta meta = rod.getItemMeta();
        meta.itemName(miniMessage.deserialize("<b><#ff7b39>下界合金钓竿"));
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if (meta instanceof Damageable damageable) {
            damageable.setMaxDamage(NETHERITE_ROD_MAX_DURABILITY);
        }
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>以远古合金与耐火丝线锻造而成的特制钓竿"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>免疫火焰与岩浆烧毁，最大耐久提升至 <#ffd166>"
                        + NETHERITE_ROD_MAX_DURABILITY),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>副手携带 <#ff7b39>耐高温鱼饵 <#d8e3dc>可在下界岩浆中垂钓"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>垂钓时额外提供 <#ffd166>+1 <#d8e3dc>等效海之眷顾")
        ));
        meta.getPersistentDataContainer().set(KEY_NETHERITE_ROD, PersistentDataType.BYTE, (byte) 1);
        rod.setItemMeta(meta);
        var fireDamageTypes = RegistryAccess.registryAccess()
                .getRegistry(RegistryKey.DAMAGE_TYPE)
                .getTag(DamageTypeTagKeys.IS_FIRE);
        rod.setData(DataComponentTypes.DAMAGE_RESISTANT, DamageResistant.damageResistant(fireDamageTypes));
        return rod;
    }

    public static boolean isNetheriteRod(ItemStack item) {
        if (item == null || item.getType() != Material.FISHING_ROD || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(KEY_NETHERITE_ROD, PersistentDataType.BYTE);
    }

    public static boolean isCustomFish(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(KEY_FISH_ID, PersistentDataType.STRING);
    }

    public static String getFishId(ItemStack item) {
        if (!isCustomFish(item)) return null;
        return item.getItemMeta().getPersistentDataContainer().get(KEY_FISH_ID, PersistentDataType.STRING);
    }

    public static double getFishSize(ItemStack item) {
        if (!isCustomFish(item)) return 0.0;
        Double size = item.getItemMeta().getPersistentDataContainer().get(KEY_FISH_SIZE, PersistentDataType.DOUBLE);
        return size == null ? 0.0 : size;
    }

    public static double getBasePrice(ItemStack item) {
        if (!isCustomFish(item)) return 0.0;
        Double price = item.getItemMeta().getPersistentDataContainer().get(KEY_FISH_PRICE, PersistentDataType.DOUBLE);
        return price == null ? 0.0 : Math.max(0.0, price);
    }

    public static double calculateSellPrice(ItemStack item, Set<String> featuredIds) {
        double base = getBasePrice(item);
        if (base <= 0.0) return 0.0;
        String id = getFishId(item);
        boolean featured = id != null && featuredIds.contains(id);
        BigDecimal value = BigDecimal.valueOf(base);
        if (featured) {
            value = value.multiply(BigDecimal.valueOf(FishSpecies.pricing().featuredMultiplier()));
        }
        return value.multiply(BigDecimal.valueOf(item.getAmount()))
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }

    public static String formatPrice(double value) {
        return BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static String gradeLabel(double ratio) {
        if (ratio >= 0.90) return "<#ffd166>鱼王级";
        if (ratio >= 0.70) return "<#c77dff>巨型";
        if (ratio >= 0.45) return "<#7CFF4D>肥美";
        if (ratio >= 0.20) return "<#d8e3dc>标准";
        return "<#aab8b0>小巧";
    }
}
