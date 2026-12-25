package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.BotStrength;
import com.mlc.mlcbot.BotType;

/**
 * Clean difficulty and mode parameter profile for PvP bots.
 * Difficulty governs perception, aim smoothness, reaction cadence, and tactic adoption
 * while leaving vanilla health, reach, speed, and damage intact.
 */
public record CombatProfile(
        float aimTurnDegPerTick,
        float attackCooldownThreshold,
        double meleeReach,
        double critChance,
        boolean strafeEnabled,
        boolean wTapEnabled,
        boolean sTapEnabled,
        boolean shieldEnabled,
        boolean shieldBreakEnabled,
        boolean healEnabled,
        boolean crystalEnabled,
        boolean anchorEnabled,
        boolean maceEnabled,
        boolean pearlEnabled,
        boolean rangedEnabled,
        boolean blockClearEnabled,
        double gappleHealHp,
        double potionHealHp,
        double pearlChaseDistance,
        double pearlEscapeHp,
        double selfDamageWeight,
        int crystalCooldownTicks,
        int anchorCooldownTicks,
        int maceCooldownTicks,
        int pearlCooldownTicks) {

    public static CombatProfile of(BotType type, BotStrength strength) {
        boolean basic = strength == BotStrength.EASY;
        boolean mediumOrBetter = strength != BotStrength.EASY;
        boolean hardOrBetter = strength == BotStrength.HARD || strength == BotStrength.EXPERT;
        boolean expert = strength == BotStrength.EXPERT;

        float turnDeg = switch (strength) {
            case EASY -> 20.0f;
            case NORMAL -> 35.0f;
            case HARD -> 56.0f;
            case EXPERT -> 95.0f;
        };
        float cooldown = switch (strength) {
            case EASY -> 0.84f;
            case NORMAL -> 0.90f;
            case HARD -> 0.94f;
            case EXPERT -> 0.97f;
        };
        double crit = switch (strength) {
            case EASY -> 0.0;
            case NORMAL -> 0.25;
            case HARD -> 0.60;
            case EXPERT -> 0.85;
        };
        double gappleHp = switch (strength) {
            case EASY -> 9.0;
            case NORMAL -> 11.5;
            case HARD -> 13.5;
            case EXPERT -> 14.5;
        };
        double potionHp = switch (strength) {
            case EASY -> 8.0;
            case NORMAL -> 10.5;
            case HARD -> 12.5;
            case EXPERT -> 14.0;
        };
        double selfWeight = switch (strength) {
            case EASY -> 1.4;
            case NORMAL -> 1.15;
            case HARD -> 0.95;
            case EXPERT -> 0.80;
        };
        int crystalCd = switch (strength) {
            case EASY -> 16;
            case NORMAL -> 10;
            case HARD -> 6;
            case EXPERT -> 3;
        };
        int anchorCd = switch (strength) {
            case EASY -> 18;
            case NORMAL -> 11;
            case HARD -> 7;
            case EXPERT -> 4;
        };
        int maceCd = switch (strength) {
            case EASY -> 35;
            case NORMAL -> 25;
            case HARD -> 18;
            case EXPERT -> 12;
        };

        boolean cpvp = type == BotType.CPVP || type == BotType.ANCHOR || type == BotType.ADVANCED;
        boolean anchor = type == BotType.ANCHOR || type == BotType.ADVANCED;
        boolean mace = type == BotType.MACE || type == BotType.ADVANCED;
        boolean swordOnly = type == BotType.NORMAL || type == BotType.DUMMY;

        return new CombatProfile(
                turnDeg,
                cooldown,
                3.0,
                crit,
                mediumOrBetter,
                mediumOrBetter,
                hardOrBetter,
                !swordOnly && !basic,
                !swordOnly && hardOrBetter,
                !swordOnly,
                cpvp,
                anchor,
                mace,
                !swordOnly && mediumOrBetter,
                cpvp && hardOrBetter,
                type == BotType.ADVANCED || (cpvp && hardOrBetter),
                gappleHp,
                potionHp,
                expert ? 12.0 : 15.0,
                expert ? 6.5 : 5.0,
                selfWeight,
                crystalCd,
                anchorCd,
                maceCd,
                hardOrBetter ? 60 : 90);
    }
}
