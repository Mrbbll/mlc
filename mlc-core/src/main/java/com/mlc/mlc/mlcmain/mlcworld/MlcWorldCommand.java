package com.mlc.mlc.mlcmain.mlcworld;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * {@code /mlcworld [info|tp|refresh|reload]} 命令。
 */
public final class MlcWorldCommand implements CommandExecutor, TabCompleter {
    private static final DateTimeFormatter UPDATED_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        MlcWorldService service = MlcWorldService.instance();
        if (service == null) {
            sender.sendMessage(Component.text("mlcworld 服务尚未初始化。", NamedTextColor.RED));
            return true;
        }

        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);
        return switch (sub) {
            case "info", "status" -> {
                sendInfo(sender, service);
                yield true;
            }
            case "tp" -> {
                if (!sender.hasPermission("mlc.op")) {
                    sender.sendMessage(Component.text("你没有权限执行此命令。", NamedTextColor.RED));
                    yield true;
                }
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("该子命令仅限玩家执行。", NamedTextColor.RED));
                    yield true;
                }
                World target = service.world();
                if (target == null) {
                    sender.sendMessage(Component.text("mlcworld 世界当前不可用。", NamedTextColor.RED));
                    yield true;
                }
                player.teleport(target.getSpawnLocation());
                sender.sendMessage(Component.text("已传送至 " + target.getName() + "。", NamedTextColor.GREEN));
                yield true;
            }
            case "refresh" -> {
                if (!sender.hasPermission("mlc.op")) {
                    sender.sendMessage(Component.text("你没有权限执行此命令。", NamedTextColor.RED));
                    yield true;
                }
                if (!service.config().weatherEnabled()) {
                    sender.sendMessage(Component.text("现实天气同步当前已关闭。", NamedTextColor.YELLOW));
                    yield true;
                }
                boolean started = service.refreshWeatherAsync();
                sender.sendMessage(Component.text(
                        started ? "已触发异步天气刷新，稍后查看 /mlcworld。" : "天气刷新正在进行中，请稍候。",
                        started ? NamedTextColor.GREEN : NamedTextColor.YELLOW
                ));
                yield true;
            }
            case "reload" -> {
                if (!sender.hasPermission("mlc.op")) {
                    sender.sendMessage(Component.text("你没有权限执行此命令。", NamedTextColor.RED));
                    yield true;
                }
                boolean ok = service.reload();
                sender.sendMessage(Component.text(
                        ok ? "mlcworld.yml 已重载。" : "mlcworld.yml 重载失败，请查看控制台。",
                        ok ? NamedTextColor.GREEN : NamedTextColor.RED
                ));
                yield true;
            }
            default -> false;
        };
    }

    private void sendInfo(CommandSender sender, MlcWorldService service) {
        MlcWorldConfig cfg = service.config();
        MlcCalendar.CalendarSnapshot cal = service.currentCalendar();
        WeatherState weather = service.currentWeather();
        World target = service.world();

        sender.sendMessage(Component.text("=== " + cfg.worldName() + " 状态 ===", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("世界状态: " + (target != null ? "已加载" : "未加载")
                + "  |  同步世界: " + String.join(", ", service.managedWorlds().stream().map(World::getName).toList()),
                NamedTextColor.GRAY));
        if (cal != null) {
            sender.sendMessage(Component.text("游戏历法: " + cal.formattedGameDate()
                    + "（每季 " + cal.daysPerSeason() + " 天，年度第 " + cal.dayOfYear() + " 天）", NamedTextColor.AQUA));
            sender.sendMessage(Component.text("现实时间: " + cal.formattedRealDate() + " " + cal.formattedRealTime()
                    + " (" + cfg.timezone().getId() + ")  |  MC Tick: " + cal.worldTick(), NamedTextColor.WHITE));
        }
        if (cfg.weatherEnabled()) {
            String temp = weather.temperatureC() != null
                    ? String.format(Locale.ROOT, "%.1f°C", weather.temperatureC())
                    : "N/A";
            String hum = weather.humidity() != null ? weather.humidity() + "%" : "N/A";
            String updated = weather.fetched()
                    ? UPDATED_FORMAT.format(weather.updatedAt().atZone(cfg.timezone()))
                    : "尚未同步";
            sender.sendMessage(Component.text("现实天气(" + cfg.locationName() + "): "
                    + weather.description() + " [" + weather.condition().displayName() + "]"
                    + "  |  气温: " + temp + "  |  湿度: " + hum
                    + "  |  更新: " + updated, NamedTextColor.GREEN));
        } else {
            sender.sendMessage(Component.text("现实天气同步: 已关闭（使用原版随机天气）", NamedTextColor.GRAY));
        }
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String alias, @NotNull String[] args) {
        List<String> options = sender.hasPermission("mlc.op")
                ? List.of("info", "tp", "refresh", "reload")
                : List.of("info");
        if (args.length == 0) {
            return options;
        }
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.startsWith(prefix)).toList();
    }
}
