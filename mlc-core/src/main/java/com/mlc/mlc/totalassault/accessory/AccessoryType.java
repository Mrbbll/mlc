package com.mlc.mlc.totalassault.accessory;

import com.mlc.mlc.combat.CombatAttributes;
import org.bukkit.Material;

/** 副手饰品的效果定义，ID 与已发放的饰品数据对应。 */
enum AccessoryType {
    CRITICAL_CHANCE("critical_chance_charm", Material.AMETHYST_SHARD),
    CRITICAL_DAMAGE("critical_damage_charm", Material.AMETHYST_SHARD);

    private static final AccessoryType[] TYPES = values();

    private final String id;
    final Material material;

    AccessoryType(String id, Material material) {
        this.id = id;
        this.material = material;
    }

    static AccessoryType find(String id) {
        for (AccessoryType type : TYPES) {
            if (type.id.equals(id)) return type;
        }
        return null;
    }

    CombatAttributes.Attacker apply(CombatAttributes.Attacker source, double bonus) {
        return switch (this) {
            case CRITICAL_CHANCE -> new CombatAttributes.Attacker(source.type(),
                    source.criticalChance() + bonus, source.criticalDamage(),
                    source.flatDamage(), source.flatCritDamage(), source.attackBonus(),
                    source.stability(), source.stunEfficiency(), source.dodgeResistance());
            case CRITICAL_DAMAGE -> new CombatAttributes.Attacker(source.type(),
                    source.criticalChance(), source.criticalDamage() + bonus,
                    source.flatDamage(), source.flatCritDamage(), source.attackBonus(),
                    source.stability(), source.stunEfficiency(), source.dodgeResistance());
        };
    }
}
