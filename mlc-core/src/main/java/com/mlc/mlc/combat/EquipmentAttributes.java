package com.mlc.mlc.combat;

import com.mlc.mlc.totalassault.reforge.ReforgeData;
import com.mlc.mlc.totalassault.reforge.ReforgeRoller;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrowableProjectile;
import org.bukkit.entity.Trident;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** 读取实体与装备物品中的战斗属性；缺失或无效数据使用默认值。 */
public final class EquipmentAttributes {
    public static final String ATTACK_TYPE_KEY = "attack_type";
    public static final String DEFENSE_TYPE_KEY = "defense_type";
    public static final String CRITICAL_CHANCE_KEY = "critical_chance";
    public static final String CRITICAL_DAMAGE_KEY = "critical_damage";

    private final NamespacedKey attackType;
    private final NamespacedKey defenseType;
    private final NamespacedKey criticalChance;
    private final NamespacedKey criticalDamage;
    private final NamespacedKey reforgeAffixes;

    public EquipmentAttributes(JavaPlugin plugin) {
        this(
                new NamespacedKey(plugin, ATTACK_TYPE_KEY),
                new NamespacedKey(plugin, DEFENSE_TYPE_KEY),
                new NamespacedKey(plugin, CRITICAL_CHANCE_KEY),
                new NamespacedKey(plugin, CRITICAL_DAMAGE_KEY),
                ReforgeData.affixesKey(plugin)
        );
    }

    EquipmentAttributes(NamespacedKey attackType, NamespacedKey defenseType,
                        NamespacedKey criticalChance, NamespacedKey criticalDamage) {
        this(attackType, defenseType, criticalChance, criticalDamage, null);
    }

    EquipmentAttributes(NamespacedKey attackType, NamespacedKey defenseType,
                        NamespacedKey criticalChance, NamespacedKey criticalDamage,
                        NamespacedKey reforgeAffixes) {
        this.attackType = attackType;
        this.defenseType = defenseType;
        this.criticalChance = criticalChance;
        this.criticalDamage = criticalDamage;
        this.reforgeAffixes = reforgeAffixes;
    }

    public CombatAttributes.Attacker read(Entity damager) {
        return read(attackingWeapon(damager));
    }

    public CombatAttributes.Attacker read(Player player) {
        return read(player.getInventory().getItemInMainHand());
    }

    public CombatAttributes.Attacker read(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return new CombatAttributes.Attacker(CombatTypes.Attack.NONE, 0.0, 1.0);
        }
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        CombatTypes.Attack attack = CombatTypes.Attack.parse(data.get(attackType, PersistentDataType.STRING));
        double chance = number(data.get(criticalChance, PersistentDataType.DOUBLE), 0.0);
        double critMult = number(data.get(criticalDamage, PersistentDataType.DOUBLE), 1.0);
        double flatDmg = 0.0;
        double flatCritDmg = 0.0;
        double atkBonus = 0.0;
        double stability = 0.0;
        double stunEff = 0.0;
        double dodgeRes = 0.0;
        if (reforgeAffixes != null) {
            for (ReforgeRoller.Affix affix : ReforgeData.read(item, reforgeAffixes)) {
                switch (affix.stat()) {
                    case CRIT_CHANCE -> chance += affix.value();
                    case CRIT_MULTIPLIER -> critMult += Math.max(0.0, affix.value() - 1.0);
                    case CRIT_DAMAGE -> flatCritDmg += affix.value();
                    case BASE_DAMAGE -> flatDmg += affix.value();
                    case ATTACK_BONUS -> atkBonus += affix.value();
                    case STABILITY -> stability += affix.value();
                    case STUN_EFFICIENCY -> stunEff += affix.value();
                    case DODGE_RESISTANCE -> dodgeRes += affix.value();
                    default -> { }
                }
            }
        }
        return new CombatAttributes.Attacker(
                attack,
                Math.max(0.0, chance),
                Math.max(1.0, critMult),
                Math.max(0.0, flatDmg),
                Math.max(0.0, flatCritDmg),
                Math.max(0.0, atkBonus),
                Math.max(0.0, stability),
                Math.max(0.0, stunEff),
                Math.max(0.0, dodgeRes)
        );
    }

    /** 读取受击实体的完整防御属性（头盔防御类型 + 全身四件防具的洗练词条累加）。 */
    public CombatAttributes.Defender readDefenseAttributes(LivingEntity entity) {
        if (entity == null) return CombatAttributes.Defender.DEFAULT;
        EntityEquipment equipment = entity.getEquipment();
        if (equipment == null) return CombatAttributes.Defender.DEFAULT;
        CombatTypes.Defense defense = readDefense(equipment.getHelmet());
        double critRes = 0.0;
        double critMultRes = 0.0;
        double dmgReduce = 0.0;
        double healBonus = 0.0;
        double dodge = 0.0;
        double flatReduce = 0.0;
        if (reforgeAffixes != null) {
            for (ItemStack armor : equipment.getArmorContents()) {
                for (ReforgeRoller.Affix affix : ReforgeData.read(armor, reforgeAffixes)) {
                    switch (affix.stat()) {
                        case CRIT_RESISTANCE -> critRes += affix.value();
                        case CRIT_MULT_RESISTANCE -> critMultRes += affix.value();
                        case DAMAGE_REDUCTION -> dmgReduce += affix.value();
                        case HEALING_BONUS -> healBonus += affix.value();
                        case DODGE_CHANCE -> dodge += affix.value();
                        case FLAT_DAMAGE_REDUCTION -> flatReduce += affix.value();
                        default -> { }
                    }
                }
            }
        }
        return new CombatAttributes.Defender(
                defense,
                Math.max(0.0, critRes),
                Math.max(0.0, critMultRes),
                Math.max(0.0, dmgReduce),
                Math.max(0.0, healBonus),
                Math.max(0.0, dodge),
                Math.max(0.0, flatReduce)
        );
    }

    /** 按头盔的防御类型读取受击实体防御属性；未戴头盔或未配置时返回无属性。 */
    public CombatTypes.Defense readDefense(LivingEntity entity) {
        if (entity == null) return CombatTypes.Defense.NONE;
        EntityEquipment equipment = entity.getEquipment();
        return equipment == null ? CombatTypes.Defense.NONE : readDefense(equipment.getHelmet());
    }

    public CombatTypes.Defense readDefense(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return CombatTypes.Defense.NONE;
        }
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        return CombatTypes.Defense.parse(data.get(defenseType, PersistentDataType.STRING));
    }

    /** 提取本次伤害事件中攻击方实际使用的武器（兼容三叉戟、弓弩箭矢、投掷物与主副手）。 */
    public static ItemStack attackingWeapon(Entity damager) {
        if (damager instanceof Trident trident) {
            return trident.getItemStack();
        }
        if (damager instanceof AbstractArrow arrow) {
            ItemStack weapon = arrow.getWeapon();
            if (weapon != null && !weapon.getType().isAir()) return weapon;
        }
        if (damager instanceof ThrowableProjectile throwable) {
            ItemStack item = throwable.getItem();
            if (!item.getType().isAir()) return item;
        }
        LivingEntity attacker = null;
        if (damager instanceof LivingEntity living) {
            attacker = living;
        } else if (damager instanceof Projectile projectile && projectile.getShooter() instanceof LivingEntity shooter) {
            attacker = shooter;
        }
        if (attacker == null) return null;
        EntityEquipment equipment = attacker.getEquipment();
        if (equipment == null) return null;
        ItemStack mainHand = equipment.getItemInMainHand();
        if (!mainHand.getType().isAir()) return mainHand;
        return equipment.getItemInOffHand();
    }

    private static double number(Double value, double fallback) {
        return value != null && Double.isFinite(value) ? value : fallback;
    }
}
