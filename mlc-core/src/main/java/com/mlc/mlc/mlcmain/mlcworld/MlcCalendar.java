package com.mlc.mlc.mlcmain.mlcworld;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 基于现实时间线性映射的游戏历法计算器。
 * <p>
 * - 现实 1 天 = 游戏 1 日；
 * - 现实钟表 06:00 → MC 0 tick、12:00 → 6000 tick、18:00 → 12000 tick、00:00 → 18000 tick；
 * - 每 {@code daysPerSeason} 天轮换一季，4 季为一年。
 */
public final class MlcCalendar {
    public static final int SEASON_COUNT = Season.values().length;
    private static final long SECONDS_PER_DAY = 86_400L;
    private static final long SUNRISE_OFFSET_SECONDS = 21_600L; // 06:00
    private static final long TICKS_PER_DAY = 24_000L;
    private static final DateTimeFormatter REAL_DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter REAL_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final ZoneId zoneId;
    private final LocalDate epochDate;
    private final int daysPerSeason;
    private final int daysPerYear;

    public MlcCalendar(ZoneId zoneId, LocalDate epochDate, int daysPerSeason) {
        this.zoneId = Objects.requireNonNull(zoneId, "zoneId");
        this.epochDate = Objects.requireNonNull(epochDate, "epochDate");
        if (daysPerSeason < 1) {
            throw new IllegalArgumentException("daysPerSeason must be >= 1, got " + daysPerSeason);
        }
        this.daysPerSeason = daysPerSeason;
        this.daysPerYear = daysPerSeason * SEASON_COUNT;
    }

    public ZoneId zoneId() {
        return zoneId;
    }

    public LocalDate epochDate() {
        return epochDate;
    }

    public int daysPerSeason() {
        return daysPerSeason;
    }

    public int daysPerYear() {
        return daysPerYear;
    }

    public CalendarSnapshot now() {
        return at(Instant.now());
    }

    public CalendarSnapshot at(Instant instant) {
        ZonedDateTime zdt = instant.atZone(zoneId);
        return at(zdt.toLocalDate(), zdt.toLocalTime());
    }

    public CalendarSnapshot at(LocalDate realDate, LocalTime realTime) {
        long elapsedDays = ChronoUnit.DAYS.between(epochDate, realDate);
        long yearIndex = Math.floorDiv(elapsedDays, daysPerYear);
        int dayOfYearIndex = Math.floorMod(elapsedDays, daysPerYear);
        int seasonIndex = dayOfYearIndex / daysPerSeason;
        int dayOfSeason = (dayOfYearIndex % daysPerSeason) + 1;
        Season season = Season.values()[seasonIndex];
        long worldTick = toMinecraftTick(realTime);

        return new CalendarSnapshot(
                realDate,
                realTime,
                zoneId,
                elapsedDays,
                (int) (yearIndex + 1L),
                dayOfYearIndex + 1,
                season,
                dayOfSeason,
                daysPerSeason,
                worldTick
        );
    }

    /**
     * 将现实时间换算为 Minecraft 日内 tick（0..23999）。
     */
    public static long toMinecraftTick(LocalTime time) {
        long secondsOfDay = time.toSecondOfDay();
        long shifted = (secondsOfDay - SUNRISE_OFFSET_SECONDS + SECONDS_PER_DAY) % SECONDS_PER_DAY;
        return (shifted * TICKS_PER_DAY) / SECONDS_PER_DAY;
    }

    /**
     * 某一时刻的历法快照。
     */
    public record CalendarSnapshot(
            LocalDate realDate,
            LocalTime realTime,
            ZoneId zoneId,
            long elapsedDays,
            int year,
            int dayOfYear,
            Season season,
            int dayOfSeason,
            int daysPerSeason,
            long worldTick
    ) {
        public String formattedGameDate() {
            return "第" + year + "年 " + season.displayName() + " 第" + dayOfSeason + "日";
        }

        public String formattedRealDate() {
            return REAL_DATE_FORMAT.format(realDate);
        }

        public String formattedRealTime() {
            return REAL_TIME_FORMAT.format(realTime);
        }

        public boolean isNight() {
            return worldTick >= 13_000L && worldTick <= 23_000L;
        }
    }
}
