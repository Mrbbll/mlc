package com.mlc.mlc.mlcmain.mlcworld.fishing;

import net.kyori.adventure.text.Component;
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
 * 创建与识别可配置的季节鱼竿、鱼漂、鱼钩、鱼饵物品，并读写装配在鱼竿上的钓具 PDC。
 */
public final class FishingGearItemFactory {
    private final NamespacedKey gearTypeKey;
    private final NamespacedKey gearIdKey;
    private final NamespacedKey slotBobberKey;
    private final NamespacedKey slotHookKey;
    private final NamespacedKey slotBaitKey;
    private final NamespacedKey slotBaitCountKey;

    public record EquippedTackle(
            String rodId,
            String bobberId,
            String hookId,
            String baitId,
            int baitCount
    ) {
    }

    public FishingGearItemFactory(JavaPlugin plugin) {
        this.gearTypeKey = new NamespacedKey(plugin, "sf_gear_type");
        this.gearIdKey = new NamespacedKey(plugin, "sf_gear_id");
        this.slotBobberKey = new NamespacedKey(plugin, "sf_slot_bobber");
        this.slotHookKey = new NamespacedKey(plugin, "sf_slot_hook");
        this.slotBaitKey = new NamespacedKey(plugin, "sf_slot_bait");
        this.slotBaitCountKey = new NamespacedKey(plugin, "sf_slot_bait_count");
    }

    public ItemStack createRod(FishingGearConfig.RodDef def, FishingGearConfig config) {
        ItemStack item = ItemStack.of(def.material(), 1);
        ItemMeta meta = item.getItemMeta();
        meta.setUnbreakable(true);
        meta.itemName(line("<" + def.colorHex() + "><b>" + def.displayName()));
        applyModelAndStyle(meta, def.itemModel(), def.glint());
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(gearTypeKey, PersistentDataType.STRING, FishingGearConfig.GearType.ROD.name());
        pdc.set(gearIdKey, PersistentDataType.STRING, def.id());
        item.setItemMeta(meta);
        refreshRodLore(item, config);
        return item;
    }

    public ItemStack createBobber(FishingGearConfig.BobberDef def, int amount) {
        ItemStack item = ItemStack.of(def.material(), Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.itemName(line("<" + def.colorHex() + "><b>" + def.displayName()));
        applyModelAndStyle(meta, def.itemModel(), def.glint());

        List<Component> lore = new ArrayList<>();
        lore.add(line("<#aab8b0>" + def.description()));
        lore.add(line(" "));
        lore.add(line("<#71877a>部位：<#6ad8ff>鱼漂（装配于钓具台）"));
        appendStatLines(lore, def.waitReduction(), def.rareBonus(), def.legendaryBonus(), def.qualityBonus(), def.sizeBonus());
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(gearTypeKey, PersistentDataType.STRING, FishingGearConfig.GearType.BOBBER.name());
        pdc.set(gearIdKey, PersistentDataType.STRING, def.id());
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createHook(FishingGearConfig.HookDef def, int amount) {
        ItemStack item = ItemStack.of(def.material(), Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.setMaxStackSize(1);
        meta.itemName(line("<" + def.colorHex() + "><b>" + def.displayName()));
        applyModelAndStyle(meta, def.itemModel(), def.glint());

        List<Component> lore = new ArrayList<>();
        lore.add(line("<#aab8b0>" + def.description()));
        lore.add(line(" "));
        lore.add(line("<#71877a>部位：<#ffd166>鱼钩（装配于钓具台）"));
        appendStatLines(lore, def.waitReduction(), def.rareBonus(), def.legendaryBonus(), def.qualityBonus(), def.sizeBonus());
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(gearTypeKey, PersistentDataType.STRING, FishingGearConfig.GearType.HOOK.name());
        pdc.set(gearIdKey, PersistentDataType.STRING, def.id());
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createBait(FishingGearConfig.BaitDef def, int amount) {
        ItemStack item = ItemStack.of(def.material(), Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line("<" + def.colorHex() + "><b>" + def.displayName()));
        applyModelAndStyle(meta, def.itemModel(), def.glint());

        List<Component> lore = new ArrayList<>();
        lore.add(line("<#aab8b0>" + def.description()));
        lore.add(line(" "));
        lore.add(line("<#71877a>部位：<#b8ffde>鱼饵（每次钓起消耗 1 个）"));
        appendStatLines(lore, def.waitReduction(), def.rareBonus(), def.legendaryBonus(), def.qualityBonus(), def.sizeBonus());
        if (def.ignoreWeather()) {
            lore.add(line("<#6ad8ff>✦ 特效：晴天也可吸引雨天限定鱼"));
        }
        meta.lore(lore);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(gearTypeKey, PersistentDataType.STRING, FishingGearConfig.GearType.BAIT.name());
        pdc.set(gearIdKey, PersistentDataType.STRING, def.id());
        item.setItemMeta(meta);
        return item;
    }

    public FishingGearConfig.GearType gearType(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        String raw = item.getItemMeta().getPersistentDataContainer().get(gearTypeKey, PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return FishingGearConfig.GearType.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public String gearId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(gearIdKey, PersistentDataType.STRING);
    }

    public boolean isSeasonalRod(ItemStack item) {
        return gearType(item) == FishingGearConfig.GearType.ROD;
    }

    public EquippedTackle readTackle(ItemStack rodItem) {
        if (!isSeasonalRod(rodItem)) {
            return null;
        }
        PersistentDataContainer pdc = rodItem.getItemMeta().getPersistentDataContainer();
        String rodId = pdc.get(gearIdKey, PersistentDataType.STRING);
        String bobberId = pdc.get(slotBobberKey, PersistentDataType.STRING);
        String hookId = pdc.get(slotHookKey, PersistentDataType.STRING);
        String baitId = pdc.get(slotBaitKey, PersistentDataType.STRING);
        Integer count = pdc.get(slotBaitCountKey, PersistentDataType.INTEGER);
        int baitCount = count == null ? 0 : Math.max(0, count);
        if (baitCount <= 0) {
            baitId = null;
            baitCount = 0;
        }
        return new EquippedTackle(rodId, blankToNull(bobberId), blankToNull(hookId), blankToNull(baitId), baitCount);
    }

    public void writeTackle(ItemStack rodItem, String bobberId, String hookId, String baitId, int baitCount,
                            FishingGearConfig config) {
        if (!isSeasonalRod(rodItem)) {
            return;
        }
        ItemMeta meta = rodItem.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        setOrRemove(pdc, slotBobberKey, bobberId);
        setOrRemove(pdc, slotHookKey, hookId);
        if (baitId != null && !baitId.isBlank() && baitCount > 0) {
            pdc.set(slotBaitKey, PersistentDataType.STRING, baitId);
            pdc.set(slotBaitCountKey, PersistentDataType.INTEGER, Math.min(64, baitCount));
        } else {
            pdc.remove(slotBaitKey);
            pdc.remove(slotBaitCountKey);
        }
        rodItem.setItemMeta(meta);
        refreshRodLore(rodItem, config);
    }

    public void refreshRodLore(ItemStack rodItem, FishingGearConfig config) {
        EquippedTackle eq = readTackle(rodItem);
        if (eq == null || config == null) {
            return;
        }
        FishingGearConfig.RodDef rod = config.rod(eq.rodId());
        if (rod == null) {
            return;
        }
        FishingGearConfig.BobberDef bobber = rod.allowBobber() ? config.bobber(eq.bobberId()) : null;
        FishingGearConfig.HookDef hook = rod.allowHook() ? config.hook(eq.hookId()) : null;
        FishingGearConfig.BaitDef bait = (rod.allowBait() && eq.baitCount() > 0) ? config.bait(eq.baitId()) : null;
        FishingGearConfig.TackleStats stats = config.computeStats(rod, bobber, hook, bait);

        ItemMeta meta = rodItem.getItemMeta();
        List<Component> lore = new ArrayList<>();
        lore.add(line("<#aab8b0>" + rod.description()));
        lore.add(line(" "));
        lore.add(line("<#71877a>鱼漂槽：" + (!rod.allowBobber()
                ? "<#5c6962>✖ 未解锁"
                : (bobber != null ? "<" + bobber.colorHex() + ">" + bobber.displayName() : "<#aab8b0>空槽位"))));
        lore.add(line("<#71877a>鱼钩槽：" + (!rod.allowHook()
                ? "<#5c6962>✖ 未解锁"
                : (hook != null ? "<" + hook.colorHex() + ">" + hook.displayName() : "<#aab8b0>空槽位"))));
        lore.add(line("<#71877a>鱼饵槽：" + (!rod.allowBait()
                ? "<#5c6962>✖ 未解锁"
                : (bait != null ? "<" + bait.colorHex() + ">" + bait.displayName() + " <#ffd166>×" + eq.baitCount() : "<#aab8b0>空槽位"))));
        lore.add(line(" "));
        lore.add(line("<#6ad8ff><b>综合垂钓属性"));
        appendStatLines(lore, stats.clampedWaitReduction(), stats.rareBonus(), stats.legendaryBonus(),
                stats.qualityBonus(), stats.sizeBonus());
        if (stats.ignoreWeather()) {
            lore.add(line("<#6ad8ff>✦ 引雨生效：晴天也可钓起雨天限定鱼"));
        }
        lore.add(line("<#71877a>通过 <#b8ffde>/farm fish tackle <#71877a>装配或更换钓具"));
        meta.lore(lore);
        rodItem.setItemMeta(meta);
    }

    private static void appendStatLines(List<Component> lore, double waitRed, double rare, double leg,
                                        double qual, double size) {
        if (waitRed > 0.001) {
            lore.add(line("<#71877a>• 咬钩加速：<#b8ffde>+" + pct(waitRed)));
        }
        if (rare > 0.001) {
            lore.add(line("<#71877a>• 稀有鱼权重：<#6ad8ff>+" + pct(rare)));
        }
        if (leg > 0.001) {
            lore.add(line("<#71877a>• 传说鱼王权重：<#ffd166>+" + pct(leg)));
        }
        if (qual > 0.001) {
            lore.add(line("<#71877a>• 高星品质几率：<#ffd166>+" + pct(qual)));
        }
        if (size > 0.001) {
            lore.add(line("<#71877a>• 大体型倾向：<#d8e3dc>+" + pct(size)));
        }
        if (waitRed <= 0.001 && rare <= 0.001 && leg <= 0.001 && qual <= 0.001 && size <= 0.001) {
            lore.add(line("<#aab8b0>• 基础属性（装配钓具获得加成）"));
        }
    }

    private static String pct(double v) {
        return String.format(Locale.ROOT, "%.0f%%", v * 100.0);
    }

    private static void setOrRemove(PersistentDataContainer pdc, NamespacedKey key, String val) {
        if (val == null || val.isBlank()) {
            pdc.remove(key);
        } else {
            pdc.set(key, PersistentDataType.STRING, val);
        }
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    private static void applyModelAndStyle(ItemMeta meta, String itemModel, boolean glint) {
        if (itemModel != null && !itemModel.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(itemModel);
            if (key != null) {
                meta.setItemModel(key);
            }
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if (glint) {
            meta.setEnchantmentGlintOverride(true);
        }
    }

    private static Component line(String mm) {
        return miniMessage.deserialize("<!i>" + mm);
    }
}
