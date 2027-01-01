package com.mlc.mlc.totalassault.reforge;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/** 黑盒洗练随机器：70% 普通 / 27% 优秀 / 3% 高级，区间内按截断指数分布 e^-kx 采样。 */
public final class ReforgeRoller {
    public static final int AFFIX_COUNT = 3;

    public record Affix(ReforgeStat stat, ReforgeTier tier, double value) {
        public String formatLine() {
            return tier.colorTag() + "[" + tier.displayName() + "] <#e6eee9>"
                    + stat.displayName() + " " + tier.colorTag() + stat.formatValue(value);
        }
    }

    private ReforgeRoller() {}

    public static List<Affix> roll(ReforgeStat.Category category) {
        return roll(category, ThreadLocalRandom.current());
    }

    public static List<Affix> roll(ReforgeStat.Category category, Random random) {
        List<ReforgeStat> pool = ReforgeStat.pool(category);
        List<Affix> result = new ArrayList<>(AFFIX_COUNT);
        for (int i = 0; i < AFFIX_COUNT; i++) {
            ReforgeTier tier = rollTier(random);
            ReforgeStat stat = pool.get(random.nextInt(pool.size()));
            double value = sampleExponential(stat.min(tier), stat.max(tier), stat.topProbability(), stat.percent(), random);
            result.add(new Affix(stat, tier, value));
        }
        return List.copyOf(result);
    }

    public static ReforgeTier rollTier(Random random) {
        double p = random.nextDouble();
        if (p < ReforgeTier.COMMON.weight()) return ReforgeTier.COMMON;
        if (p < ReforgeTier.COMMON.weight() + ReforgeTier.RARE.weight()) return ReforgeTier.RARE;
        return ReforgeTier.EPIC;
    }

    /**
     * 在 [min, max] 内按截断指数分布 p(t) ∝ e^(-k*t) (t ∈ [0, 1]) 逆变换采样。
     * 其中 k = -ln(topProbability)，使区间顶端密度相对起点衰减至 topProbability。
     */
    static double sampleExponential(double min, double max, double topProbability, boolean percent, Random random) {
        if (max <= min) return min;
        double clampedTop = Math.clamp(topProbability, 1e-12, 0.999999);
        double k = -Math.log(clampedTop);
        double u = random.nextDouble();
        double t = -Math.log(1.0 - u * (1.0 - Math.exp(-k))) / k;
        t = Math.clamp(t, 0.0, 1.0);
        double raw = min + (max - min) * t;
        // 百分比保留两位小数（即 0.01% = 0.0001），固定值保留两位小数（0.01）。
        double scale = percent ? 10_000.0 : 100.0;
        double rounded = Math.round(raw * scale) / scale;
        return Math.clamp(rounded, min, max);
    }
}
