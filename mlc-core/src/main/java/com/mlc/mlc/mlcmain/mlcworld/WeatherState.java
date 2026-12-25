package com.mlc.mlc.mlcmain.mlcworld;

import java.time.Instant;
import java.util.Objects;

/**
 * 现实天气快照及其到 Minecraft 天气的映射。
 */
public record WeatherState(
        Condition condition,
        int wmoCode,
        String description,
        Double temperatureC,
        Integer humidity,
        Double precipitationMm,
        Instant updatedAt,
        boolean fetched
) {
    public enum Condition {
        CLEAR("晴"),
        RAIN("雨"),
        THUNDER("雷暴");

        private final String displayName;

        Condition(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public static WeatherState defaultClear() {
        return new WeatherState(Condition.CLEAR, 0, "晴", null, null, null, Instant.EPOCH, false);
    }

    public static WeatherState fromWmo(int wmoCode, Double temperatureC, Integer humidity,
                                       Double precipitationMm, Instant updatedAt) {
        Condition condition = mapWmoToCondition(wmoCode);
        String description = describeWmo(wmoCode);
        return new WeatherState(condition, wmoCode, description, temperatureC, humidity,
                precipitationMm, Objects.requireNonNull(updatedAt, "updatedAt"), true);
    }

    /**
     * 将 WMO 国际天气代码映射为 Minecraft 天气类型。
     */
    public static Condition mapWmoToCondition(int code) {
        return switch (code) {
            case 95, 96, 99 -> Condition.THUNDER;
            case 51, 53, 55, 56, 57,
                 61, 63, 65, 66, 67,
                 71, 73, 75, 77,
                 80, 81, 82,
                 85, 86 -> Condition.RAIN;
            default -> Condition.CLEAR;
        };
    }

    /**
     * WMO 天气代码对应的中文简述。
     */
    public static String describeWmo(int code) {
        return switch (code) {
            case 0 -> "晴";
            case 1 -> "少云";
            case 2 -> "多云";
            case 3 -> "阴";
            case 45, 48 -> "雾";
            case 51 -> "毛毛雨";
            case 53 -> "小毛毛雨";
            case 55 -> "浓毛毛雨";
            case 56, 57 -> "冻毛毛雨";
            case 61 -> "小雨";
            case 63 -> "中雨";
            case 65 -> "大雨";
            case 66, 67 -> "冻雨";
            case 71 -> "小雪";
            case 73 -> "中雪";
            case 75 -> "大雪";
            case 77 -> "雪粒";
            case 80 -> "小阵雨";
            case 81 -> "阵雨";
            case 82 -> "强阵雨";
            case 85 -> "小阵雪";
            case 86 -> "强阵雪";
            case 95 -> "雷阵雨";
            case 96, 99 -> "雷阵雨伴冰雹";
            default -> "未知(" + code + ")";
        };
    }

    public boolean isStorming() {
        return condition != Condition.CLEAR;
    }

    public boolean isThundering() {
        return condition == Condition.THUNDER;
    }
}
