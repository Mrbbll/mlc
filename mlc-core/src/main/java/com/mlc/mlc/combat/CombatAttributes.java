package com.mlc.mlc.combat;

/** 攻击方属性与受击方属性；概率以零至一的小数表示。 */
public final class CombatAttributes {
    private CombatAttributes() {}

    public record Attacker(CombatTypes.Attack type, double criticalChance, double criticalDamage) {}
    public record Defender(CombatTypes.Defense type, double criticalResistance) {
        public static final Defender DEFAULT = new Defender(CombatTypes.Defense.NONE, 0);
    }
}
