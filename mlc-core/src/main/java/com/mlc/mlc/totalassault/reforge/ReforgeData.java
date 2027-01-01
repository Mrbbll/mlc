package com.mlc.mlc.totalassault.reforge;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mlc.mlc.totalassault.TaText;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/** 负责装备洗练词条的 PDC 序列化、Lore 覆盖写入以及洗练石/适用装备识别。 */
public final class ReforgeData {
    public static final String AFFIXES_KEY = "ta_reforge_affixes";
    public static final String STONE_KEY = "ta_reforge_stone";
    private static final String LORE_HEADER_PLAIN = "── 总力战洗练词条 ──";
    private static final String LORE_FOOTER_PLAIN = "── 仅总力战生效 ──";
    private static final String LORE_HEADER_MINI = "<#4a5c52>── <#ffd166>总力战洗练词条 <#4a5c52>──";
    private static final String LORE_FOOTER_MINI = "<#4a5c52>── <#71877a>仅总力战生效 <#4a5c52>──";
    private static final Gson GSON = new Gson();
    private static final Type ENTRY_LIST_TYPE = new TypeToken<List<StoredAffix>>() {}.getType();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private record StoredAffix(String stat, String tier, double value) {}

    private ReforgeData() {}

    public static NamespacedKey affixesKey(Plugin plugin) {
        return new NamespacedKey(plugin, AFFIXES_KEY);
    }

    public static NamespacedKey stoneKey(Plugin plugin) {
        return new NamespacedKey(plugin, STONE_KEY);
    }

    public static boolean isReforgeStone(ItemStack item, Plugin plugin) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(stoneKey(plugin), PersistentDataType.BYTE);
    }

    public static ReforgeStat.Category categoryOf(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        Material material = item.getType();
        if (isWeapon(material)) return ReforgeStat.Category.WEAPON;
        if (isArmor(material)) return ReforgeStat.Category.ARMOR;
        return null;
    }

    public static boolean isWeapon(Material material) {
        String name = material.name();
        return name.endsWith("_SWORD")
                || name.endsWith("_AXE")
                || name.endsWith("_SPEAR")
                || material == Material.TRIDENT
                || material == Material.BOW
                || material == Material.CROSSBOW
                || material == Material.MACE;
    }

    public static boolean isArmor(Material material) {
        String name = material.name();
        return name.endsWith("_HELMET")
                || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS")
                || name.endsWith("_BOOTS");
    }

    public static List<ReforgeRoller.Affix> read(ItemStack item, NamespacedKey key) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return List.of();
        String json = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return parse(json);
    }

    public static List<ReforgeRoller.Affix> read(ItemStack item, Plugin plugin) {
        return read(item, affixesKey(plugin));
    }

    static List<ReforgeRoller.Affix> parse(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<StoredAffix> stored = GSON.fromJson(json, ENTRY_LIST_TYPE);
            if (stored == null || stored.isEmpty()) return List.of();
            List<ReforgeRoller.Affix> result = new ArrayList<>(stored.size());
            for (StoredAffix entry : stored) {
                if (entry == null || entry.stat() == null || entry.tier() == null || !Double.isFinite(entry.value())) continue;
                try {
                    ReforgeStat stat = ReforgeStat.valueOf(entry.stat());
                    ReforgeTier tier = ReforgeTier.valueOf(entry.tier());
                    result.add(new ReforgeRoller.Affix(stat, tier, entry.value()));
                } catch (IllegalArgumentException ignored) { }
            }
            return List.copyOf(result);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    /** 覆盖写入装备的洗练词条 PDC 与 Lore 区块，完整保留原有属性核心、附魔与其它 Lore。 */
    public static void write(ItemStack item, List<ReforgeRoller.Affix> affixes, Plugin plugin) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        List<StoredAffix> stored = affixes.stream()
                .map(a -> new StoredAffix(a.stat().name(), a.tier().name(), a.value()))
                .toList();
        pdc.set(affixesKey(plugin), PersistentDataType.STRING, GSON.toJson(stored));

        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        stripReforgeLoreBlock(lore);
        if (!affixes.isEmpty()) {
            lore.add(TaText.line(LORE_HEADER_MINI));
            for (ReforgeRoller.Affix affix : affixes) {
                lore.add(TaText.line("  " + affix.formatLine()));
            }
            lore.add(TaText.line(LORE_FOOTER_MINI));
        }
        meta.lore(lore);
        item.setItemMeta(meta);
    }

    private static void stripReforgeLoreBlock(List<Component> lore) {
        int start = -1;
        int end = -1;
        for (int i = 0; i < lore.size(); i++) {
            String plain = PLAIN.serialize(lore.get(i)).trim();
            if (start < 0 && plain.equals(LORE_HEADER_PLAIN)) {
                start = i;
            } else if (start >= 0 && plain.equals(LORE_FOOTER_PLAIN)) {
                end = i;
                break;
            }
        }
        if (start >= 0 && end >= start) {
            lore.subList(start, end + 1).clear();
        }
    }
}
