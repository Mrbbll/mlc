package com.mlc.mlc.totalassault.boss;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import org.bukkit.Location;
import org.bukkit.Material;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 每种总力战 Boss 提供各自的难度属性、物品禁用规则和生成方法。 */
public interface AssaultBoss {
    /** 显示在难度说明中的技能名称、描述和当前难度参数。 */
    record SkillInfo(String name, String description, List<String> details) {}
    /** 入场镜头绝对坐标；每个点的 durationTicks 是从该点移动到下一点的时间。 */
    record CameraPoint(double x, double y, double z, float yaw, float pitch, int durationTicks) {}
    /** Boss 入场演出配置；空 Optional 表示无入场演出。 */
    record IntroConfig(List<CameraPoint> points, String title, String subtitle, String dialogue, int titleCharacterTicks) {
        public IntroConfig {
            points = List.copyOf(points);
        }
    }
    /** 创建挑战前检查依赖和模型，失败时不得扣票。 */
    default void validate() {}
    String id();
    /** 用于通关通报的纯文字名称，展示时由调用方转义并套用格式。 */
    default String displayName() { return id(); }
    default List<SkillInfo> skillInfo(String difficulty) { return List.of(); }
    default Optional<IntroConfig> intro() { return Optional.empty(); }
    /** 未设置时为无属性攻击。 */
    default CombatTypes.Attack attackType(String difficulty) { return CombatTypes.Attack.NONE; }
    /** Boss 攻击属性、暴击率与暴击倍率；默认不暴击。 */
    default CombatAttributes.BossAttack bossAttack(String difficulty) {
        return new CombatAttributes.BossAttack(attackType(difficulty), 0, 1.0);
    }
    /** 未设置时不参与属性克制，也没有暴击抗性。 */
    default CombatAttributes.Defender combatAttributes(String difficulty) { return CombatAttributes.Defender.DEFAULT; }
    BossAttributes attributes(String difficulty);
    Set<String> bannedModels();
    Set<Material> bannedMaterials();
    BossHandle spawn(Location location, String difficulty, double health);
}
