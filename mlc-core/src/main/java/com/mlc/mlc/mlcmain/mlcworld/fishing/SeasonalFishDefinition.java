package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * {@code mlcworld} 独立季节性鱼种定义（完全独立于原生存钓鱼系统）。
 */
public record SeasonalFishDefinition(
        String id,
        String displayName,
        String description,
        Set<Season> seasons,
        Rarity rarity,
        TimeWindow timeWindow,
        WeatherRule weatherRule,
        double minCm,
        double maxCm,
        double basePrice,
        double weight,
        String colorHex,
        String itemModel
) {

    public enum Rarity {
        COMMON("普通", "#d8e3dc", 1.0, false),
        UNCOMMON("精良", "#8ce89b", 1.2, false),
        RARE("稀有", "#6ad8ff", 1.45, false),
        LEGENDARY("传说", "#ffd166", 1.8, true);

        private final String label;
        private final String colorHex;
        private final double priceBonus;
        private final boolean glint;

        Rarity(String label, String colorHex, double priceBonus, boolean glint) {
            this.label = label;
            this.colorHex = colorHex;
            this.priceBonus = priceBonus;
            this.glint = glint;
        }

        public String label() {
            return label;
        }

        public String colorHex() {
            return colorHex;
        }

        public double priceBonus() {
            return priceBonus;
        }

        public boolean glint() {
            return glint;
        }

        public static Rarity parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return COMMON;
            }
            try {
                return Rarity.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return COMMON;
            }
        }
    }

    public enum TimeWindow {
        ANY("全天"),
        DAY("白天"),
        NIGHT("夜晚"),
        DAWN_DUSK("清晨/黄昏");

        private final String label;

        TimeWindow(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /**
         * 判断当前小时（0..23）是否满足出没时段。
         */
        public boolean matchesHour(int hour) {
            return switch (this) {
                case ANY -> true;
                case DAY -> hour >= 6 && hour < 18;
                case NIGHT -> hour >= 18 || hour < 6;
                case DAWN_DUSK -> (hour >= 5 && hour < 9) || (hour >= 17 && hour < 20);
            };
        }

        public static TimeWindow parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return ANY;
            }
            try {
                return TimeWindow.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return ANY;
            }
        }
    }

    public enum WeatherRule {
        ANY("任意天气"),
        CLEAR("晴朗"),
        RAIN("雨/雪天"),
        STORM("雷暴");

        private final String label;

        WeatherRule(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean matches(WeatherState weather) {
            WeatherState.Condition cond = weather == null ? WeatherState.Condition.CLEAR : weather.condition();
            return switch (this) {
                case ANY -> true;
                case CLEAR -> cond == WeatherState.Condition.CLEAR;
                case RAIN -> cond == WeatherState.Condition.RAIN || cond == WeatherState.Condition.THUNDER;
                case STORM -> cond == WeatherState.Condition.THUNDER;
            };
        }

        public static WeatherRule parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return ANY;
            }
            try {
                return WeatherRule.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return ANY;
            }
        }
    }

    public SeasonalFishDefinition {
        seasons = seasons == null || seasons.isEmpty()
                ? EnumSet.allOf(Season.class)
                : EnumSet.copyOf(seasons);
        rarity = rarity == null ? Rarity.COMMON : rarity;
        timeWindow = timeWindow == null ? TimeWindow.ANY : timeWindow;
        weatherRule = weatherRule == null ? WeatherRule.ANY : weatherRule;
    }

    public boolean availableIn(Season season) {
        return season != null && seasons.contains(season);
    }

    public boolean matchesEnvironment(Season season, int hourOfDay, WeatherState weather) {
        return availableIn(season) && timeWindow.matchesHour(hourOfDay) && weatherRule.matches(weather);
    }

    public String seasonLabel() {
        if (seasons.size() == Season.values().length) {
            return "四季";
        }
        return seasons.stream().map(Season::displayName).collect(Collectors.joining("/"));
    }

    /**
     * 按品质与体长计算出售单价（体长在 min..max 之间提供 0.85x ~ 1.25x 浮动）。
     */
    public double computePrice(String quality, double lengthCm) {
        double qualityMult = switch (quality == null ? "" : quality) {
            case "GOLD" -> 1.5;
            case "SILVER" -> 1.25;
            default -> 1.0;
        };
        double span = Math.max(0.1, maxCm - minCm);
        double ratio = Math.max(0.0, Math.min(1.0, (lengthCm - minCm) / span));
        double sizeMult = 0.85 + ratio * 0.40;
        return Math.round(basePrice * qualityMult * sizeMult * 100.0) / 100.0;
    }
}
