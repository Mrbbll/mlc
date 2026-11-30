package com.mlc.mlc.combat;

import java.util.concurrent.ThreadLocalRandom;

/** 只计算总力战附加倍率，原版护甲和其他伤害处理仍由服务端结算。 */
public final class DamageCalculator {
    public static final double MIN_VARIATION = 0.95;
    public static final double MAX_VARIATION = 1.05;
    private DamageCalculator() {}

    public record Result(double damage, boolean critical) {}

    public static Result playerAttack(double damage, CombatAttributes.Attacker attacker, CombatAttributes.Defender defender) {
        double resistance = Double.isFinite(defender.criticalResistance()) ? defender.criticalResistance() : 0;
        double chance = Math.clamp(attacker.criticalChance() - resistance, 0, 1);
        boolean critical = ThreadLocalRandom.current().nextDouble() < chance;
        double multiplier = Effectiveness.forPlayerAttack(attacker.type(), defender.type()).multiplier();
        if (critical) multiplier *= attacker.criticalDamage();
        return new Result(damage * multiplier * variation(), critical);
    }

    public static double bossAttack(double damage) {
        return bossAttack(damage, CombatTypes.Attack.NONE, CombatTypes.Defense.NONE);
    }

    public static double bossAttack(double damage, CombatTypes.Attack bossAttack, CombatTypes.Defense playerDefense) {
        return damage * Effectiveness.forBossAttack(bossAttack, playerDefense).multiplier() * variation();
    }

    private static double variation() {
        return ThreadLocalRandom.current().nextDouble(MIN_VARIATION, MAX_VARIATION);
    }
}
