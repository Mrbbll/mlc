package com.mlc.mlc.mlcmain.mlcworld;

import com.mlc.mlc.mlcmain.lobby.LobbyWorld;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import com.mlc.mlc.mlcmain.mlcworld.farm.quest.FarmQuestService;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService;
import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * {@code mlcworld} 世界创建/加载、现实时间与日期同步、现实天气同步服务。
 */
public final class MlcWorldService {
    private static MlcWorldService instance;

    private final JavaPlugin plugin;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean weatherFetching = new AtomicBoolean(false);

    private volatile MlcWorldConfig config;
    private volatile MlcCalendar calendar;
    private volatile WeatherFetcher weatherFetcher;
    private volatile World world;
    private volatile MlcCalendar.CalendarSnapshot lastSnapshot;
    private volatile WeatherState currentWeather = WeatherState.defaultClear();

    private BukkitTask timeSyncTask;
    private BukkitTask weatherTask;

    private MlcWorldService(JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public static MlcWorldService init(JavaPlugin plugin) {
        shutdown();
        MlcWorldService service = new MlcWorldService(plugin);
        service.start();
        instance = service;
        return service;
    }

    public static MlcWorldService instance() {
        return instance;
    }

    public static boolean isManagedWorld(World world) {
        MlcWorldService service = instance;
        if (service == null || world == null) {
            return false;
        }
        MlcWorldConfig cfg = service.config;
        if (cfg == null) {
            return false;
        }
        if (cfg.worldName().equalsIgnoreCase(world.getName())) {
            return true;
        }
        return cfg.syncLobby() && LobbyWorld.lobbyworld != null
                && LobbyWorld.lobbyworld.getUID().equals(world.getUID());
    }

    public static void shutdown() {
        MlcWorldService service = instance;
        if (service != null) {
            service.stop();
            instance = null;
        }
    }

    private void start() {
        this.config = MlcWorldConfig.load(plugin);
        this.calendar = new MlcCalendar(config.timezone(), config.epochDate(), config.daysPerSeason());
        this.weatherFetcher = new WeatherFetcher(config);
        this.world = loadOrCreateWorld(config);

        if (this.world == null) {
            plugin.getLogger().severe("[mlcworld] 创建/加载世界 \"" + config.worldName() + "\" 失败！");
            return;
        }

        this.lastSnapshot = this.calendar.now();
        for (World target : managedWorlds()) {
            applyGameRules(target, this.config);
            applyTime(target, this.lastSnapshot.worldTick());
        }

        FarmService.init(plugin, this, this.config);
        SeasonalFishingService.init(plugin, this);
        FarmQuestService.init(plugin, this);
        scheduleTasks();
        plugin.getLogger().info("[mlcworld] 已加载世界 \"" + this.world.getName()
                + "\"（同步目标：" + String.join(", ", managedWorlds().stream().map(World::getName).toList())
                + "），当前历法：" + this.lastSnapshot.formattedGameDate()
                + "，现实时间：" + this.lastSnapshot.formattedRealDate() + " " + this.lastSnapshot.formattedRealTime()
                + " (" + this.config.timezone().getId() + ")");
    }

    private void stop() {
        closed.set(true);
        cancelTasks();
        FarmQuestService.shutdown();
        SeasonalFishingService.shutdown();
        FarmService.shutdown();
    }

    public synchronized boolean reload() {
        if (closed.get()) {
            return false;
        }
        try {
            MlcWorldConfig previousConfig = this.config;
            MlcWorldConfig newConfig = MlcWorldConfig.load(plugin);

            if (previousConfig != null && !previousConfig.worldName().equalsIgnoreCase(newConfig.worldName())) {
                plugin.getLogger().warning("[mlcworld] world.name 已从 \"" + previousConfig.worldName()
                        + "\" 改为 \"" + newConfig.worldName() + "\"，修改世界名需重启服务器后生效。");
                newConfig = new MlcWorldConfig(
                        previousConfig.worldName(),
                        newConfig.environment(),
                        newConfig.worldType(),
                        newConfig.generateStructures(),
                        newConfig.seed(),
                        newConfig.syncLobby(),
                        newConfig.timezone(),
                        newConfig.epochDate(),
                        newConfig.daysPerSeason(),
                        newConfig.syncIntervalTicks(),
                        newConfig.weatherEnabled(),
                        newConfig.locationName(),
                        newConfig.latitude(),
                        newConfig.longitude(),
                        newConfig.weatherRefreshMinutes(),
                        newConfig.requestTimeoutSeconds(),
                        newConfig.endpointTemplate(),
                        newConfig.farm()
                );
            }

            this.config = newConfig;
            this.calendar = new MlcCalendar(newConfig.timezone(), newConfig.epochDate(), newConfig.daysPerSeason());
            this.weatherFetcher = new WeatherFetcher(newConfig);
            FarmService farmService = FarmService.instance();
            if (farmService != null) {
                farmService.reload(newConfig);
            }
            SeasonalFishingService fishingService = SeasonalFishingService.instance();
            if (fishingService != null) {
                fishingService.reload();
            }

            for (World target : managedWorlds()) {
                applyGameRules(target, newConfig);
            }
            syncTimeAndCalendar();
            if (newConfig.weatherEnabled() && this.currentWeather.fetched()) {
                for (World target : managedWorlds()) {
                    applyWeather(target, this.currentWeather, newConfig);
                }
            }

            cancelTasks();
            scheduleTasks();
            return true;
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "[mlcworld] 重载配置失败", e);
            return false;
        }
    }

    private World loadOrCreateWorld(MlcWorldConfig cfg) {
        World existing = Bukkit.getWorld(cfg.worldName());
        if (existing != null) {
            return existing;
        }
        WorldCreator creator = new WorldCreator(cfg.worldName())
                .environment(cfg.environment())
                .type(cfg.worldType())
                .generateStructures(cfg.generateStructures());
        if (cfg.seed() != null) {
            creator.seed(cfg.seed());
        }
        return Bukkit.createWorld(creator);
    }

    private World ensureWorld() {
        World current = this.world;
        if (current != null && Bukkit.getWorld(current.getUID()) != null) {
            return current;
        }
        MlcWorldConfig cfg = this.config;
        if (cfg == null) {
            return null;
        }
        World found = Bukkit.getWorld(cfg.worldName());
        this.world = found;
        return found;
    }

    public List<World> managedWorlds() {
        List<World> targets = new ArrayList<>(2);
        World main = ensureWorld();
        if (main != null) {
            targets.add(main);
        }
        MlcWorldConfig cfg = this.config;
        if (cfg != null && cfg.syncLobby() && LobbyWorld.lobbyworld != null) {
            boolean duplicate = main != null && main.getUID().equals(LobbyWorld.lobbyworld.getUID());
            if (!duplicate && Bukkit.getWorld(LobbyWorld.lobbyworld.getUID()) != null) {
                targets.add(LobbyWorld.lobbyworld);
            }
        }
        return targets;
    }

    private void applyGameRules(World target, MlcWorldConfig cfg) {
        target.setGameRule(GameRules.ADVANCE_TIME, false);
        if (cfg.weatherEnabled()) {
            target.setGameRule(GameRules.ADVANCE_WEATHER, false);
        } else {
            target.setGameRule(GameRules.ADVANCE_WEATHER, true);
        }
        if (cfg.worldName().equalsIgnoreCase(target.getName())) {
            target.setGameRule(GameRules.SPAWN_MOBS, false);
            target.setGameRule(GameRules.SPAWN_MONSTERS, false);
        }
    }

    private void scheduleTasks() {
        long syncInterval = this.config.syncIntervalTicks();
        this.timeSyncTask = Bukkit.getScheduler().runTaskTimer(plugin, this::syncTimeAndCalendar, syncInterval, syncInterval);

        if (this.config.weatherEnabled()) {
            long refreshTicks = this.config.weatherRefreshMinutes() * 60L * 20L;
            this.weatherTask = Bukkit.getScheduler().runTaskTimer(plugin, this::refreshWeatherAsync, 20L, refreshTicks);
        }
    }

    private void cancelTasks() {
        if (timeSyncTask != null) {
            timeSyncTask.cancel();
            timeSyncTask = null;
        }
        if (weatherTask != null) {
            weatherTask.cancel();
            weatherTask = null;
        }
    }

    private void syncTimeAndCalendar() {
        if (closed.get()) {
            return;
        }
        MlcCalendar cal = this.calendar;
        if (cal == null) {
            return;
        }

        MlcCalendar.CalendarSnapshot current = cal.now();
        MlcCalendar.CalendarSnapshot previous = this.lastSnapshot;
        this.lastSnapshot = current;

        for (World target : managedWorlds()) {
            applyTime(target, current.worldTick());
        }

        if (previous != null && !previous.realDate().equals(current.realDate())) {
            Bukkit.getPluginManager().callEvent(new MlcDateChangeEvent(previous, current));
            if (previous.season() != current.season()) {
                plugin.getLogger().info("[mlcworld] 季节更替："
                        + previous.season().displayName() + " → " + current.season().displayName()
                        + "（" + current.formattedGameDate() + "）");
                Bukkit.getPluginManager().callEvent(new MlcSeasonChangeEvent(previous, current));
            }
        }
    }

    private void applyTime(World target, long tick) {
        if (target.getTime() != tick) {
            target.setTime(tick);
        }
    }

    /**
     * 异步触发一次现实天气刷新。若已有请求在执行或未启用天气同步则返回 {@code false}。
     */
    public boolean refreshWeatherAsync() {
        if (closed.get() || !this.config.weatherEnabled()) {
            return false;
        }
        if (!weatherFetching.compareAndSet(false, true)) {
            return false;
        }
        WeatherFetcher fetcher = this.weatherFetcher;
        MlcWorldConfig cfg = this.config;
        fetcher.fetchAsync().whenComplete((state, error) -> {
            weatherFetching.set(false);
            if (closed.get()) {
                return;
            }
            if (error != null) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                plugin.getLogger().warning("[mlcworld] 获取现实天气失败（保留上次状态："
                        + currentWeather.description() + "）：" + cause.getMessage());
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (closed.get() || !this.config.weatherEnabled()) {
                    return;
                }
                WeatherState previous = this.currentWeather;
                this.currentWeather = state;
                for (World target : managedWorlds()) {
                    applyWeather(target, state, cfg);
                }
                if (!previous.fetched() || previous.condition() != state.condition()
                        || !previous.description().equals(state.description())) {
                    String tempText = state.temperatureC() != null
                            ? String.format("%.1f°C", state.temperatureC())
                            : "N/A";
                    plugin.getLogger().info("[mlcworld] 现实天气已同步（" + cfg.locationName() + "）："
                            + state.description() + " [" + state.condition().displayName() + "]，" + tempText);
                }
            });
        });
        return true;
    }

    private void applyWeather(World target, WeatherState state, MlcWorldConfig cfg) {
        int durationTicks = (int) Math.min(Integer.MAX_VALUE, cfg.weatherRefreshMinutes() * 60L * 20L * 2L);
        if (state.isThundering()) {
            target.setStorm(true);
            target.setThundering(true);
            target.setWeatherDuration(durationTicks);
            target.setThunderDuration(durationTicks);
        } else if (state.isStorming()) {
            target.setStorm(true);
            target.setThundering(false);
            target.setWeatherDuration(durationTicks);
            target.setThunderDuration(0);
        } else {
            target.setThundering(false);
            target.setStorm(false);
            target.setClearWeatherDuration(durationTicks);
            target.setThunderDuration(0);
        }
    }

    public World world() {
        return ensureWorld();
    }

    public MlcWorldConfig config() {
        return config;
    }

    public MlcCalendar calendar() {
        return calendar;
    }

    public MlcCalendar.CalendarSnapshot currentCalendar() {
        MlcCalendar cal = this.calendar;
        return cal != null ? cal.now() : lastSnapshot;
    }

    public WeatherState currentWeather() {
        return currentWeather;
    }
}
