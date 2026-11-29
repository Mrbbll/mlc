package com.mlc.mlc.totalassault.boss;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import org.bukkit.Location;
import org.bukkit.Material;

import java.util.Set;
import java.util.List;

/** 每种总力战 Boss 提供各自的难度属性、物品禁用规则和生成方法。 */
public interface AssaultBoss {
    /** 显示在难度说明中的技能名称、描述和当前难度参数。 */
    record SkillInfo(String name, String description, List<String> details) {}
    /** 创建挑战前检查依赖和模型，失败时不得扣票。 */
    default void validate() {}
    String id();
    /** 用于通关通报的纯文字名称，展示时由调用方转义并套用格式。 */
    default String displayName() { return id(); }
    default List<SkillInfo> skillInfo(String difficulty) { return List.of(); }
    /** 未设置时为无属性攻击。 */
    default CombatTypes.Attack attackType(String difficulty) { return CombatTypes.Attack.NONE; }
    /** 未设置时不参与属性克制，也没有暴击抗性。 */
    default CombatAttributes.Defender combatAttributes(String difficulty) { return CombatAttributes.Defender.DEFAULT; }
    BossAttributes attributes(String difficulty);
    Set<String> bannedModels();
    Set<Material> bannedMaterials();
    BossHandle spawn(Location location, String difficulty, double health);
}
