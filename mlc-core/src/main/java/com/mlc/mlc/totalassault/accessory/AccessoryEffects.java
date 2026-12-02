package com.mlc.mlc.totalassault.accessory;

import com.mlc.mlc.combat.CombatAttributes;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** 在总力战中识别已发放的副手饰品及其效果。 */
public final class AccessoryEffects {
    private final NamespacedKey equipmentId;
    private final NamespacedKey effectId;
    private final NamespacedKey effectValue;

    public AccessoryEffects(JavaPlugin plugin) {
        equipmentId = new NamespacedKey(plugin, "ta_equipment_id");
        effectId = new NamespacedKey(plugin, "ta_equipment_effect");
        effectValue = new NamespacedKey(plugin, "ta_equipment_effect_value");
    }

    public boolean isAccessory(ItemStack item) {
        return accessoryType(item) != null;
    }

    public CombatAttributes.Attacker applyOffHand(CombatAttributes.Attacker source, ItemStack item) {
        AccessoryType type = accessoryType(item);
        if (type == null) return source;
        double bonus = item.getPersistentDataContainer().getOrDefault(effectValue, PersistentDataType.DOUBLE, 0.0);
        return Double.isFinite(bonus) && bonus > 0 ? type.apply(source, bonus) : source;
    }

    private AccessoryType accessoryType(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        var data = item.getPersistentDataContainer();
        if (!data.has(equipmentId, PersistentDataType.STRING)) return null;
        AccessoryType type = AccessoryType.find(data.get(effectId, PersistentDataType.STRING));
        return type != null && item.getType() == type.material ? type : null;
    }
}
