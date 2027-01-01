package com.mlc.mlc.totalassault.reforge;

import java.util.List;
import java.util.Locale;

/** 总力战装备洗练词条定义（全部仅在总力战生效，区间内按 e^-x 衰减抽样）。 */
public enum ReforgeStat {
    // 武器词条池（8 项）
    CRIT_CHANCE(Category.WEAPON, "暴击率", true, true,
            0.0001, 0.20, 0.20, 0.40, 0.40, 1.50, 1e-6),
    CRIT_MULTIPLIER(Category.WEAPON, "暴击倍率", true, false,
            1.5001, 2.00, 2.00, 4.50, 4.50, 10.00, 1e-6),
    CRIT_DAMAGE(Category.WEAPON, "暴击伤害", false, true,
            0.01, 2.0, 2.0, 5.0, 5.0, 10.0, 1e-5),
    BASE_DAMAGE(Category.WEAPON, "基础伤害", false, true,
            0.01, 0.5, 0.5, 1.0, 1.0, 3.0, 1e-4),
    ATTACK_BONUS(Category.WEAPON, "攻击增伤", true, true,
            0.0001, 0.05, 0.05, 0.10, 0.12, 0.18, 1e-5),
    STABILITY(Category.WEAPON, "伤害安定", true, true,
            0.0001, 0.05, 0.05, 0.30, 0.30, 1.00, 1e-5),
    STUN_EFFICIENCY(Category.WEAPON, "眩晕效率", true, true,
            0.0001, 0.10, 0.10, 0.40, 0.40, 1.00, 1e-5),
    DODGE_RESISTANCE(Category.WEAPON, "闪避抗性", true, true,
            0.0001, 0.05, 0.05, 0.15, 0.15, 0.50, 1e-5),

    // 防具词条池（6 项）
    CRIT_RESISTANCE(Category.ARMOR, "暴击抗性", true, true,
            0.0001, 0.02, 0.02, 0.10, 0.10, 0.40, 1e-5),
    CRIT_MULT_RESISTANCE(Category.ARMOR, "暴击倍率抗性", true, true,
            0.0001, 0.10, 0.10, 0.30, 0.30, 5.00, 1e-5),
    DAMAGE_REDUCTION(Category.ARMOR, "总力战减伤", true, true,
            0.005, 0.015, 0.016, 0.030, 0.035, 0.050, 1e-5),
    HEALING_BONUS(Category.ARMOR, "受治疗强化", true, true,
            0.02, 0.04, 0.04, 0.08, 0.08, 0.15, 1e-4),
    DODGE_CHANCE(Category.ARMOR, "闪避率", true, true,
            0.005, 0.010, 0.0102, 0.040, 0.04, 0.125, 1e-6),
    FLAT_DAMAGE_REDUCTION(Category.ARMOR, "基础减伤", false, true,
            0.1, 0.5, 0.5, 1.0, 1.0, 3.0, 1e-6);

    public enum Category {
        WEAPON, ARMOR
    }

    public static final List<ReforgeStat> WEAPON_POOL = List.of(
            CRIT_CHANCE, CRIT_MULTIPLIER, CRIT_DAMAGE, BASE_DAMAGE,
            ATTACK_BONUS, STABILITY, STUN_EFFICIENCY, DODGE_RESISTANCE
    );

    public static final List<ReforgeStat> ARMOR_POOL = List.of(
            CRIT_RESISTANCE, CRIT_MULT_RESISTANCE, DAMAGE_REDUCTION, HEALING_BONUS, DODGE_CHANCE, FLAT_DAMAGE_REDUCTION
    );

    private final Category category;
    private final String displayName;
    private final boolean percent;
    private final boolean showPlus;
    private final double commonMin, commonMax;
    private final double rareMin, rareMax;
    private final double epicMin, epicMax;
    private final double topProbability;

    ReforgeStat(Category category, String displayName, boolean percent, boolean showPlus,
                double commonMin, double commonMax,
                double rareMin, double rareMax,
                double epicMin, double epicMax,
                double topProbability) {
        this.category = category;
        this.displayName = displayName;
        this.percent = percent;
        this.showPlus = showPlus;
        this.commonMin = commonMin;
        this.commonMax = commonMax;
        this.rareMin = rareMin;
        this.rareMax = rareMax;
        this.epicMin = epicMin;
        this.epicMax = epicMax;
        this.topProbability = topProbability;
    }

    public Category category() {
        return category;
    }

    public String displayName() {
        return displayName;
    }

    public boolean percent() {
        return percent;
    }

    public double min(ReforgeTier tier) {
        return switch (tier) {
            case COMMON -> commonMin;
            case RARE -> rareMin;
            case EPIC -> epicMin;
        };
    }

    public double max(ReforgeTier tier) {
        return switch (tier) {
            case COMMON -> commonMax;
            case RARE -> rareMax;
            case EPIC -> epicMax;
        };
    }

    /** 区间顶端（最高值）的相对概率密度，用于确定截断指数分布参数 k = -ln(topProbability)。 */
    public double topProbability() {
        return topProbability;
    }

    public String formatValue(double value) {
        String prefix = showPlus ? "+" : "";
        if (percent) {
            return String.format(Locale.ROOT, "%s%.2f%%", prefix, value * 100.0);
        }
        return String.format(Locale.ROOT, "%s%.2f", prefix, value);
    }

    public static List<ReforgeStat> pool(Category category) {
        return category == Category.WEAPON ? WEAPON_POOL : ARMOR_POOL;
    }
}
