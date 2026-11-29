package com.mlc.mlc.mlcmain.items.loader;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.combat.EquipmentAttributes;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class PDCloader {
    private static final DecimalFormat PERCENT_FORMAT = new DecimalFormat("0.##");

    public static void loadpdc(ConfigurationSection configurationSection, ItemMeta meta) {
        loadpdc(configurationSection, meta,
                Mlc.attackType, Mlc.defenseType, Mlc.criticalChance, Mlc.criticalDamage, Mlc.raritytier);
    }

    public static void loadpdc(ConfigurationSection configurationSection, ItemMeta meta,
                               NamespacedKey attackTypeKey, NamespacedKey defenseTypeKey,
                               NamespacedKey criticalChanceKey, NamespacedKey criticalDamageKey,
                               NamespacedKey rarityTierKey) {
        ConfigurationSection section = configurationSection.getConfigurationSection("tagged");
        if (section == null) return;

        PersistentDataContainer container = meta.getPersistentDataContainer();
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        boolean loreChanged = false;

        // 优先读取新版键名，同时兼容旧版配置中的 damagetype / armortype 并写入新版 PDC 键。
        String rawAttack = firstNonBlank(section, EquipmentAttributes.ATTACK_TYPE_KEY, "damagetype");
        if (rawAttack != null && attackTypeKey != null) {
            CombatTypes.Attack attack = parseAttack(rawAttack);
            if (attack != null) {
                container.set(attackTypeKey, PersistentDataType.STRING, attack.name());
                lore.add(Component.text("攻击类型：" + attack.displayName()));
                loreChanged = true;
            }
        }

        String rawDefense = firstNonBlank(section, EquipmentAttributes.DEFENSE_TYPE_KEY, "armortype");
        if (rawDefense != null && defenseTypeKey != null) {
            CombatTypes.Defense defense = parseDefense(rawDefense);
            if (defense != null) {
                container.set(defenseTypeKey, PersistentDataType.STRING, defense.name());
                lore.add(Component.text("防御类型：" + defense.displayName()));
                loreChanged = true;
            }
        }

        Double rawChance = readFiniteDouble(section, EquipmentAttributes.CRITICAL_CHANCE_KEY);
        if (rawChance != null && criticalChanceKey != null) {
            double clamped = Math.clamp(rawChance, 0, 1);
            container.set(criticalChanceKey, PersistentDataType.DOUBLE, clamped);
            lore.add(Component.text("暴击率：" + PERCENT_FORMAT.format(clamped * 100) + "%"));
            loreChanged = true;
        }

        Double rawDamage = readFiniteDouble(section, EquipmentAttributes.CRITICAL_DAMAGE_KEY);
        if (rawDamage != null && criticalDamageKey != null) {
            double clamped = Math.max(1, rawDamage);
            container.set(criticalDamageKey, PersistentDataType.DOUBLE, clamped);
            lore.add(Component.text("暴击伤害：" + PERCENT_FORMAT.format(clamped * 100) + "%"));
            loreChanged = true;
        }

        if (section.isInt("cratesraritytier") && rarityTierKey != null) {
            int tier = section.getInt("cratesraritytier");
            if (tier >= 1 && tier <= 3) {
                container.set(rarityTierKey, PersistentDataType.INTEGER, tier);
            }
        }

        if (loreChanged) {
            meta.lore(lore);
        }
    }

    private static String firstNonBlank(ConfigurationSection section, String primary, String legacy) {
        String value = section.getString(primary);
        if (value != null && !value.isBlank()) return value.trim();
        String fallback = section.getString(legacy);
        if (fallback != null && !fallback.isBlank()) return fallback.trim();
        return null;
    }

    private static Double readFiniteDouble(ConfigurationSection section, String key) {
        if (!section.isDouble(key) && !section.isInt(key)) return null;
        double value = section.getDouble(key);
        return Double.isFinite(value) ? value : null;
    }

    private static CombatTypes.Attack parseAttack(String raw) {
        try {
            return CombatTypes.Attack.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static CombatTypes.Defense parseDefense(String raw) {
        try {
            return CombatTypes.Defense.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
