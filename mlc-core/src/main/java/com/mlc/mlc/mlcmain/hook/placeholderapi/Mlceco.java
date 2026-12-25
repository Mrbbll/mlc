package com.mlc.mlc.mlcmain.hook.placeholderapi;

import com.mlc.mlc.mlcmain.hook.economy.Moneyfilemanager;
import com.mlc.mlc.mlcmain.mlcworld.MlcCalendar;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

public class Mlceco extends PlaceholderExpansion {
    @Override
    public String getIdentifier() {
        return "mlc";
    }

    @Override
    public String getAuthor() {
        return "Mr_bl";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public String onPlaceholderRequest(Player player, @NotNull String params) {
        if (params.startsWith("world_")) {
            return resolveWorldPlaceholder(params);
        }
        if (player == null) {
            return "";
        }
        // %mlc_money%
        if (params.equals("money")) {
            if(!Moneyfilemanager.playermoneyMap.containsKey(player.getUniqueId())){
                Moneyfilemanager.createPlayer(player.getUniqueId(), player.getName());
            }
            return String.valueOf(Moneyfilemanager.playermoneyMap.get(player.getUniqueId()));
        }

        return null;
    }

    private String resolveWorldPlaceholder(String params) {
        MlcWorldService service = MlcWorldService.instance();
        if (service == null) {
            return "";
        }
        MlcCalendar.CalendarSnapshot cal = service.currentCalendar();
        WeatherState weather = service.currentWeather();
        return switch (params) {
            case "world_year" -> cal != null ? String.valueOf(cal.year()) : "";
            case "world_season" -> cal != null ? cal.season().displayName() : "";
            case "world_season_id" -> cal != null ? cal.season().id() : "";
            case "world_season_day" -> cal != null ? String.valueOf(cal.dayOfSeason()) : "";
            case "world_day_of_year" -> cal != null ? String.valueOf(cal.dayOfYear()) : "";
            case "world_date" -> cal != null ? cal.formattedGameDate() : "";
            case "world_real_date" -> cal != null ? cal.formattedRealDate() : "";
            case "world_real_time" -> cal != null ? cal.formattedRealTime() : "";
            case "world_tick" -> cal != null ? String.valueOf(cal.worldTick()) : "";
            case "world_weather" -> weather.description();
            case "world_weather_type" -> weather.condition().displayName();
            case "world_temp" -> weather.temperatureC() != null
                    ? String.format(Locale.ROOT, "%.1f", weather.temperatureC())
                    : "";
            default -> null;
        };
    }
}
