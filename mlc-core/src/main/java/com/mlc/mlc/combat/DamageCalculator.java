package com.mlc.mlc.combat;

import java.util.concurrent.ThreadLocalRandom;

/** 只计算总力战附加倍率，原版护甲和其他伤害处理仍由服务端结算。 */
public final class DamageCalculator {
    public static final double MIN_VARIATION = 0.80;
    public static final double BOSS_MIN_VARIATION = 0.95;
    public static final double MAX_VARIATION = 1.05;
    public static final double MAX_PLAYER_DAMAGE_REDUCTION = 0.35;
    public static final double MAX_PLAYER_DODGE = 0.20;
    private DamageCalculator() {}

    public record Result(double damage, boolean critical, boolean dodged) {
        public Result(double damage, boolean critical) {
            this(damage, critical, false);
        }
    }

    public static Result playerAttack(double damage, CombatAttributes.Attacker attacker, CombatAttributes.Defender defender) {
        double bossDodge = Math.clamp(finiteOrZero(defender.dodgeChance()) - finiteOrZero(attacker.dodgeResistance()), 0, 1);
        if (bossDodge > 0 && ThreadLocalRandom.current().nextDouble() < bossDodge) {
            return new Result(0.0, false, true);
        }
        double flatDmg = Math.max(0.0, finiteOrZero(attacker.flatDamage()));
        double base = (damage + flatDmg) - Math.max(0.0, finiteOrZero(defender.flatDamageReduction()));
        if (base <= 0.0) {
            return new Result(0.0, false, false);
        }
        double resistance = finiteOrZero(defender.criticalResistance());
        double chance = Math.clamp(finiteOrZero(attacker.criticalChance()) - resistance, 0, 1);
        boolean critical = chance > 0 && ThreadLocalRandom.current().nextDouble() < chance;
        double eff = Effectiveness.forPlayerAttack(attacker.type(), defender.type()).multiplier();
        double flatCritDmg = Math.max(0.0, finiteOrZero(attacker.flatCritDamage()));
        double atkBonus = Math.max(0.0, finiteOrZero(attacker.attackBonus()));
        double critMult = Math.max(1.0, finiteOrZero(attacker.criticalDamage()));
        double stability = Math.clamp(finiteOrZero(attacker.stability()), 0, 1);
        double minVar = Math.min(MAX_VARIATION, MIN_VARIATION + (MAX_VARIATION - MIN_VARIATION) * stability);
        double variation = minVar >= MAX_VARIATION
                ? MAX_VARIATION
                : ThreadLocalRandom.current().nextDouble(minVar, MAX_VARIATION);

        double total = critical
                ? (base + flatCritDmg) * critMult * (1.0 + atkBonus) * eff * variation
                : base * (1.0 + atkBonus) * eff * variation;
        return new Result(total, critical, false);
    }

    public static Result bossAttack(double damage, CombatAttributes.BossAttack bossAttack, CombatAttributes.Defender playerDefense) {
        double reducedBase = damage - Math.max(0.0, finiteOrZero(playerDefense.flatDamageReduction()));
        if (reducedBase <= 0.0) {
            return new Result(0.0, false, false);
        }
        double dodge = Math.clamp(finiteOrZero(playerDefense.dodgeChance()), 0, MAX_PLAYER_DODGE);
        if (dodge > 0 && ThreadLocalRandom.current().nextDouble() < dodge) {
            return new Result(0.0, false, true);
        }
        double critChance = Math.clamp(finiteOrZero(bossAttack.criticalChance()) - finiteOrZero(playerDefense.criticalResistance()), 0, 1);
        boolean critical = critChance > 0 && ThreadLocalRandom.current().nextDouble() < critChance;
        double critMult = critical
                ? Math.max(1.0, finiteOrZero(bossAttack.criticalMultiplier()) - finiteOrZero(playerDefense.criticalDamageResistance()))
                : 1.0;
        double dmgReduce = Math.clamp(finiteOrZero(playerDefense.damageReduction()), 0, MAX_PLAYER_DAMAGE_REDUCTION);
        double eff = Effectiveness.forBossAttack(bossAttack.type(), playerDefense.type()).multiplier();
        double total = reducedBase * eff * (1.0 - dmgReduce) * critMult * bossVariation();
        return new Result(total, critical, false);
    }

    public static double bossAttack(double damage) {
        return bossAttack(damage, CombatTypes.Attack.NONE, CombatTypes.Defense.NONE);
    }

    public static double bossAttack(double damage, CombatTypes.Attack bossAttack, CombatTypes.Defense playerDefense) {
        return damage * Effectiveness.forBossAttack(bossAttack, playerDefense).multiplier() * bossVariation();
    }

    private static double bossVariation() {
        return ThreadLocalRandom.current().nextDouble(BOSS_MIN_VARIATION, MAX_VARIATION);
    }

    private static double finiteOrZero(double value) {
        return Double.isFinite(value) ? value : 0.0;
    }
}
