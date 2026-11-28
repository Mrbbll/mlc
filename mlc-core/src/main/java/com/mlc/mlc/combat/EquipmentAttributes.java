package com.mlc.mlc.combat;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

/** 读取主手物品中的战斗属性；缺失或无效数据使用默认值。 */
public final class EquipmentAttributes {
    private final NamespacedKey attackType;
    private final NamespacedKey criticalChance;
    private final NamespacedKey criticalDamage;

    public EquipmentAttributes(JavaPlugin plugin) {
        attackType = new NamespacedKey(plugin, "attack_type");
        criticalChance = new NamespacedKey(plugin, "critical_chance");
        criticalDamage = new NamespacedKey(plugin, "critical_damage");
    }

    public CombatAttributes.Attacker read(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (!item.hasItemMeta()) return new CombatAttributes.Attacker(CombatTypes.Attack.NONE, 0.1, 1.5);
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        String type = data.get(attackType, PersistentDataType.STRING);
        CombatTypes.Attack attack = CombatTypes.Attack.NONE;
        if (type != null) {
            try { attack = CombatTypes.Attack.valueOf(type.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException ignored) { /* 未知类型按无属性处理。 */ }
        }
        double chance = number(data.get(criticalChance, PersistentDataType.DOUBLE), 0.1);
        double damage = number(data.get(criticalDamage, PersistentDataType.DOUBLE), 1.5);
        return new CombatAttributes.Attacker(attack, Math.clamp(chance, 0, 1), Math.max(1, damage));
    }

    private static double number(Double value, double fallback) {
        return value != null && Double.isFinite(value) ? value : fallback;
    }
}
