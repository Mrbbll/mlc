package com.mlc.mlc.combat;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

/** 读取装备物品中的战斗属性；缺失或无效数据使用默认值。 */
public final class EquipmentAttributes {
    public static final String ATTACK_TYPE_KEY = "attack_type";
    public static final String DEFENSE_TYPE_KEY = "defense_type";
    public static final String CRITICAL_CHANCE_KEY = "critical_chance";
    public static final String CRITICAL_DAMAGE_KEY = "critical_damage";

    private final NamespacedKey attackType;
    private final NamespacedKey defenseType;
    private final NamespacedKey criticalChance;
    private final NamespacedKey criticalDamage;

    public EquipmentAttributes(JavaPlugin plugin) {
        this(
                new NamespacedKey(plugin, ATTACK_TYPE_KEY),
                new NamespacedKey(plugin, DEFENSE_TYPE_KEY),
                new NamespacedKey(plugin, CRITICAL_CHANCE_KEY),
                new NamespacedKey(plugin, CRITICAL_DAMAGE_KEY)
        );
    }

    EquipmentAttributes(NamespacedKey attackType, NamespacedKey defenseType,
                        NamespacedKey criticalChance, NamespacedKey criticalDamage) {
        this.attackType = attackType;
        this.defenseType = defenseType;
        this.criticalChance = criticalChance;
        this.criticalDamage = criticalDamage;
    }

    public CombatAttributes.Attacker read(Player player) {
        return read(player.getInventory().getItemInMainHand());
    }

    public CombatAttributes.Attacker read(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return new CombatAttributes.Attacker(CombatTypes.Attack.NONE, 0.1, 1.5);
        }
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        String type = data.get(attackType, PersistentDataType.STRING);
        CombatTypes.Attack attack = CombatTypes.Attack.NONE;
        if (type != null) {
            try { attack = CombatTypes.Attack.valueOf(type.trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException ignored) { /* 未知类型按无属性处理。 */ }
        }
        double chance = number(data.get(criticalChance, PersistentDataType.DOUBLE), 0.1);
        double damage = number(data.get(criticalDamage, PersistentDataType.DOUBLE), 1.5);
        return new CombatAttributes.Attacker(attack, Math.clamp(chance, 0, 1), Math.max(1, damage));
    }

    /** 按头盔的防御类型读取玩家防御属性；未戴头盔或未配置时返回无属性。 */
    public CombatTypes.Defense readDefense(Player player) {
        return readDefense(player.getInventory().getHelmet());
    }

    public CombatTypes.Defense readDefense(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return CombatTypes.Defense.NONE;
        }
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        String type = data.get(defenseType, PersistentDataType.STRING);
        if (type == null) return CombatTypes.Defense.NONE;
        try {
            return CombatTypes.Defense.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return CombatTypes.Defense.NONE;
        }
    }

    private static double number(Double value, double fallback) {
        return value != null && Double.isFinite(value) ? value : fallback;
    }
}
