package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.BotStrength;
import com.mlc.mlcbot.BotType;
import com.mlc.mlcbot.practice.BotTrait;
import com.mlc.mlcbot.practice.x.CpvpSettings;
import com.mlc.mlcbot.practice.x.CpvpDifficulty;
import com.mlc.mlcbot.practice.x.CpvpDefaults;

/** Maps MLC difficulty levels to the melee and crystal combat settings. */
public final class PracticeProfiles {
    private PracticeProfiles() {}

    static void applyMelee(BotTrait trait, BotStrength strength) {
        boolean usesTactics = strength != BotStrength.EASY;
        boolean advanced = strength == BotStrength.HARD || strength == BotStrength.EXPERT;
        trait.setPvpEnabled(true);
        trait.setPvpStrafe(usesTactics);
        trait.setPvpWTap(usesTactics);
        trait.setPvpSTap(advanced);
        trait.setPvpCrits(usesTactics);
        trait.setPvpCritChance(switch (strength) {
            case EASY, NORMAL -> 0;
            case HARD -> 2;
            case EXPERT -> 3;
        });
        trait.setPvpCritSpeed(switch (strength) {
            case EASY, NORMAL -> 0;
            case HARD -> 1;
            case EXPERT -> 2;
        });
        trait.setPvpShieldBreaker(advanced);
        trait.setPvpRetreat(usesTactics);
        trait.setPvpAggression(switch (strength) {
            case EASY -> 0;
            case NORMAL -> 1;
            case HARD, EXPERT -> 2;
        });
        trait.setPvpReachMode(1);
    }

    public static CpvpSettings cpvp(BotType type, BotStrength strength) {
        return cpvp(type, strength, new CpvpDefaults());
    }
    public static CpvpSettings cpvp(BotType type, BotStrength strength, CpvpDefaults defaults) {
        CpvpSettings settings = new CpvpSettings();
        settings.a(defaults);
        settings.a(switch (strength) {
            case EASY -> CpvpDifficulty.EASY;
            case NORMAL -> CpvpDifficulty.MEDIUM;
            case HARD -> CpvpDifficulty.HARD;
            case EXPERT -> CpvpDifficulty.PRO;
        });
        settings.a(true); // Pearl pursuit, retreat and predicted landing.
        settings.b(type == BotType.MACE || type == BotType.ADVANCED);
        settings.c(true); // Original golden apple strategy.
        settings.d(true); // Obsidian placement.
        settings.e(type == BotType.ADVANCED); // Original soft obstacle breaking.
        settings.f(true); // Strafing.
        settings.g(type == BotType.ANCHOR || type == BotType.ADVANCED);
        return settings;
    }
}
