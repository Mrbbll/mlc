package com.mlc.mlc.combat;

/** 攻击方属性与受击方属性；概率与百分比均以小数表示（如 0.25 = 25%）。 */
public final class CombatAttributes {
    private CombatAttributes() {}

    public record Attacker(
            CombatTypes.Attack type,
            double criticalChance,
            double criticalDamage,
            double flatDamage,
            double flatCritDamage,
            double attackBonus,
            double stability,
            double stunEfficiency,
            double dodgeResistance
    ) {
        public Attacker(CombatTypes.Attack type, double criticalChance, double criticalDamage) {
            this(type, criticalChance, criticalDamage, 0, 0, 0, 0, 0, 0);
        }
    }

    public record Defender(
            CombatTypes.Defense type,
            double criticalResistance,
            double criticalDamageResistance,
            double damageReduction,
            double healingBonus,
            double dodgeChance,
            double flatDamageReduction
    ) {
        public static final Defender DEFAULT = new Defender(CombatTypes.Defense.NONE, 0, 0, 0, 0, 0, 0);

        public Defender(CombatTypes.Defense type, double criticalResistance) {
            this(type, criticalResistance, 0, 0, 0, 0, 0);
        }

        public Defender(CombatTypes.Defense type, double criticalResistance, double dodgeChance) {
            this(type, criticalResistance, 0, 0, 0, dodgeChance, 0);
        }

        public Defender(CombatTypes.Defense type, double criticalResistance, double criticalDamageResistance,
                        double damageReduction, double healingBonus, double dodgeChance) {
            this(type, criticalResistance, criticalDamageResistance, damageReduction, healingBonus, dodgeChance, 0);
        }
    }

    public record BossAttack(CombatTypes.Attack type, double criticalChance, double criticalMultiplier) {
        public static final BossAttack DEFAULT = new BossAttack(CombatTypes.Attack.NONE, 0, 1.0);
    }
}
