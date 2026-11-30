package com.mlc.mlc.mlcmain.web.source;

import com.mlc.mlc.mlcmain.web.LeaderboardSnapshot;
import com.mlc.mlcbot.BotIdentity;
import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * 定期读取 PAPI 的累计时长。离线玩家首次全量采集后缓存在内存中，后续仅刷新在线玩家与刚离线的玩家，
 * 避免在主线程重复读取离线玩家磁盘 NBT/统计文件。
 */
public final class PapiPlaytimeSource implements Listener, AutoCloseable {
    private static final String EXPANSION = "statistic";
    private static final String PLACEHOLDER = "%statistic_seconds_played%";
    private static final int PLAYERS_PER_TICK = 8;
    private static final long REFRESH_TICKS = 20 * 60;

    private final JavaPlugin plugin;
    private final Map<UUID, LeaderboardSnapshot.PlayerTime> cachedEntries = new LinkedHashMap<>();
    private final Set<UUID> dirtyOffline = new HashSet<>();
    private boolean initialScanDone;
    private volatile LeaderboardSnapshot<LeaderboardSnapshot.PlayerTime> latest;
    private BukkitTask refreshTask;
    private BukkitTask batchTask;
    private String previousWarning;
    private volatile boolean closed;
    private long generation;

    public PapiPlaytimeSource(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        refreshTask = Bukkit.getScheduler().runTaskTimer(plugin, this::startRefresh, 1, REFRESH_TICKS);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (BotIdentity.isBot(player)) return;
        UUID uuid = player.getUniqueId();
        if (!PlaceholderAPI.isRegistered(EXPANSION) || !collectOne(player, uuid, player.getName())) {
            dirtyOffline.add(uuid);
        } else {
            dirtyOffline.remove(uuid);
        }
    }

    public LeaderboardSnapshot<LeaderboardSnapshot.PlayerTime> latest() {
        return latest;
    }

    private void startRefresh() {
        if (batchTask != null) {
            return;
        }
        long refreshGeneration = ++generation;
        try {
            if (!PlaceholderAPI.isRegistered(EXPANSION)) {
                unavailable("在线时长排行榜需要启用 PlaceholderAPI 的 Statistic 扩展。", null);
                return;
            }
            Map<UUID, OfflinePlayer> players = new LinkedHashMap<>();
            if (!initialScanDone) {
                for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
                    players.put(player.getUniqueId(), player);
                }
            } else {
                for (UUID uuid : dirtyOffline) {
                    players.put(uuid, Bukkit.getOfflinePlayer(uuid));
                }
                dirtyOffline.clear();
            }
            for (Player player : Bukkit.getOnlinePlayers()) {
                players.put(player.getUniqueId(), player);
            }
            if (players.isEmpty()) {
                if (!cachedEntries.isEmpty()) {
                    publishAsync(new ArrayList<>(cachedEntries.values()), refreshGeneration);
                }
                return;
            }
            batchTask = new Refresh(new ArrayList<>(players.values()), refreshGeneration).runTaskTimer(plugin, 1, 1);
        } catch (RuntimeException exception) {
            unavailable("准备在线时长排行榜失败。", exception);
        }
    }

    private final class Refresh extends BukkitRunnable {
        private final List<OfflinePlayer> players;
        private int cursor;
        private int invalidValues;
        private final long refreshGeneration;

        private Refresh(List<OfflinePlayer> players, long refreshGeneration) {
            this.players = players;
            this.refreshGeneration = refreshGeneration;
        }

        @Override
        public void run() {
            try {
                int end = Math.min(cursor + PLAYERS_PER_TICK, players.size());
                while (cursor < end) {
                    collect(players.get(cursor++));
                }
                if (cursor == players.size()) {
                    if (!PlaceholderAPI.isRegistered(EXPANSION) || (cachedEntries.isEmpty() && invalidValues > 0)) {
                        unavailable("PlaceholderAPI 在线时长变量未返回可用数据。", null);
                    } else {
                        initialScanDone = true;
                        publishAsync(new ArrayList<>(cachedEntries.values()), refreshGeneration);
                        if (invalidValues == 0) {
                            previousWarning = null;
                        } else {
                            warn("部分玩家的 " + PLACEHOLDER + " 返回值无效，已跳过。", null);
                        }
                    }
                    finish();
                }
            } catch (RuntimeException exception) {
                unavailable("采集在线时长排行榜失败。", exception);
                finish();
            }
        }

        private void collect(OfflinePlayer player) {
            UUID uuid = player.getUniqueId();
            Player online = Bukkit.getPlayer(uuid);
            if (online != null) {
                if (BotIdentity.isBot(online)) {
                    return;
                }
                player = online;
            } else if (player instanceof Player) {
                // 玩家可能在分批采集期间退出，此时通过离线对象读取已保存的数据。
                player = Bukkit.getOfflinePlayer(uuid);
            }
            if (!collectOne(player, uuid, player.getName())) {
                invalidValues++;
            }
        }

        private void finish() {
            cancel();
            batchTask = null;
        }
    }

    private boolean collectOne(OfflinePlayer player, UUID uuid, String rawName) {
        String name = (rawName == null || rawName.isBlank()) ? uuid.toString() : rawName;
        String value = PlaceholderAPI.setPlaceholders(player, PLACEHOLDER);
        try {
            long seconds = Long.parseLong(value);
            if (seconds >= 0) {
                cachedEntries.put(uuid, new LeaderboardSnapshot.PlayerTime(uuid.toString(), name, seconds));
                return true;
            }
        } catch (NumberFormatException ignored) {
            // PAPI 未解析变量时可能返回占位符原文，不能把它记作 0 秒。
        }
        return false;
    }

    private void publishAsync(List<LeaderboardSnapshot.PlayerTime> entries, long refreshGeneration) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                LeaderboardSnapshot<LeaderboardSnapshot.PlayerTime> snapshot = LeaderboardSnapshot.from(entries);
                if (closed) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!closed && generation == refreshGeneration) latest = snapshot;
                });
            } catch (RuntimeException exception) {
                if (!closed) {
                    plugin.getLogger().log(Level.WARNING, "生成在线时长排行榜失败。", exception);
                }
            }
        });
    }

    private void unavailable(String message, RuntimeException exception) {
        latest = null;
        warn(message, exception);
    }

    private void warn(String message, RuntimeException exception) {
        if (!message.equals(previousWarning)) {
            plugin.getLogger().log(Level.WARNING, message, exception);
            previousWarning = message;
        }
    }

    @Override
    public void close() {
        closed = true;
        generation++;
        HandlerList.unregisterAll(this);
        if (refreshTask != null) {
            refreshTask.cancel();
        }
        if (batchTask != null) {
            batchTask.cancel();
        }
        cachedEntries.clear();
        dirtyOffline.clear();
        latest = null;
    }
}
