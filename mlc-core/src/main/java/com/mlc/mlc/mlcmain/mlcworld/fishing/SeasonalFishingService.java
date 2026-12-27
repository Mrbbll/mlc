package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.MlcCalendar;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * {@code mlcworld} 与大厅世界专属的季节性钓鱼服务（与旧生存钓鱼完全独立）。
 */
public final class SeasonalFishingService {
    private static SeasonalFishingService instance;

    public static final double HOT_FISH_MULTIPLIER = 1.35;

    private final JavaPlugin plugin;
    private final MlcWorldService worldService;
    private final SeasonalFishItemFactory itemFactory;
    private final FishingGearItemFactory gearItemFactory;
    private final SeasonalFishDatabase database;
    private final Map<UUID, Map<String, SeasonalFishDatabase.CodexEntry>> codexCache = new ConcurrentHashMap<>();
    private final Map<String, SeasonalFishDatabase.ServerRecord> serverRecords = new ConcurrentHashMap<>();

    private volatile SeasonalFishRegistry registry;
    private volatile FishingGearConfig gearConfig;
    private SeasonalFishingListener listener;
    private SeasonalFishCodexMenu codexMenuListener;
    private SeasonalFishingTackleMenu tackleMenuListener;
    private SeasonalFishingShopMenu shopMenuListener;
    private SeasonalFishRecordsMenu recordsMenuListener;

    private SeasonalFishingService(JavaPlugin plugin, MlcWorldService worldService) {
        this.plugin = plugin;
        this.worldService = worldService;
        this.itemFactory = new SeasonalFishItemFactory(plugin);
        this.gearItemFactory = new FishingGearItemFactory(plugin);
        this.database = new SeasonalFishDatabase(
                new File(plugin.getDataFolder(), "farm/fishing_data.db"),
                plugin.getLogger());
    }

    public static SeasonalFishingService init(JavaPlugin plugin, MlcWorldService worldService) {
        shutdown();
        SeasonalFishingService service = new SeasonalFishingService(plugin, worldService);
        service.start();
        instance = service;
        return service;
    }

    public static SeasonalFishingService instance() {
        return instance;
    }

    public static void shutdown() {
        SeasonalFishingService service = instance;
        if (service != null) {
            service.stop();
            instance = null;
        }
    }

    private void start() {
        this.registry = SeasonalFishRegistry.load(plugin);
        this.gearConfig = FishingGearConfig.load(plugin);
        try {
            this.database.init();
            this.serverRecords.clear();
            this.serverRecords.putAll(this.database.loadAllServerRecords());
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "[mlcworld-fish] 初始化钓鱼图鉴数据库失败", e);
        }
        this.listener = new SeasonalFishingListener(this);
        this.codexMenuListener = new SeasonalFishCodexMenu();
        this.tackleMenuListener = new SeasonalFishingTackleMenu();
        this.shopMenuListener = new SeasonalFishingShopMenu();
        this.recordsMenuListener = new SeasonalFishRecordsMenu();
        plugin.getServer().getPluginManager().registerEvents(this.listener, plugin);
        plugin.getServer().getPluginManager().registerEvents(this.codexMenuListener, plugin);
        plugin.getServer().getPluginManager().registerEvents(this.tackleMenuListener, plugin);
        plugin.getServer().getPluginManager().registerEvents(this.shopMenuListener, plugin);
        plugin.getServer().getPluginManager().registerEvents(this.recordsMenuListener, plugin);
        plugin.getLogger().info("[mlcworld-fish] 季节性钓鱼已启动，已加载 " + registry.all().size()
                + " 种原创季节鱼，" + gearConfig.allRods().size() + " 种鱼竿。");
    }

    private void stop() {
        SeasonalFishCodexMenu.closeAll();
        SeasonalFishingTackleMenu.closeAll();
        SeasonalFishingShopMenu.closeAll();
        SeasonalFishRecordsMenu.closeAll();
        if (listener != null) {
            HandlerList.unregisterAll(listener);
            listener = null;
        }
        if (codexMenuListener != null) {
            HandlerList.unregisterAll(codexMenuListener);
            codexMenuListener = null;
        }
        if (tackleMenuListener != null) {
            HandlerList.unregisterAll(tackleMenuListener);
            tackleMenuListener = null;
        }
        if (shopMenuListener != null) {
            HandlerList.unregisterAll(shopMenuListener);
            shopMenuListener = null;
        }
        if (recordsMenuListener != null) {
            HandlerList.unregisterAll(recordsMenuListener);
            recordsMenuListener = null;
        }
        codexCache.clear();
        serverRecords.clear();
        database.shutdown();
    }

    public void reload() {
        this.registry = SeasonalFishRegistry.load(plugin);
        this.gearConfig = FishingGearConfig.load(plugin);
        plugin.getLogger().info("[mlcworld-fish] 已重载 seasonal_fish.yml（" + registry.all().size()
                + " 种鱼）与 seasonal_fishing_gear.yml（" + gearConfig.allRods().size() + " 种鱼竿）。");
    }

    public SeasonalFishRegistry registry() {
        return registry;
    }

    public FishingGearConfig gearConfig() {
        return gearConfig;
    }

    public SeasonalFishItemFactory itemFactory() {
        return itemFactory;
    }

    public FishingGearItemFactory gearItemFactory() {
        return gearItemFactory;
    }

    public FishingGearConfig.TackleStats resolveStats(ItemStack rodItem) {
        if (rodItem == null || !gearItemFactory.isSeasonalRod(rodItem)) {
            return FishingGearConfig.TackleStats.EMPTY;
        }
        FishingGearItemFactory.EquippedTackle eq = gearItemFactory.readTackle(rodItem);
        if (eq == null) {
            return FishingGearConfig.TackleStats.EMPTY;
        }
        FishingGearConfig cfg = this.gearConfig;
        FishingGearConfig.RodDef rod = cfg.rod(eq.rodId());
        if (rod == null) {
            return FishingGearConfig.TackleStats.EMPTY;
        }
        FishingGearConfig.BobberDef bobber = rod.allowBobber() ? cfg.bobber(eq.bobberId()) : null;
        FishingGearConfig.HookDef hook = rod.allowHook() ? cfg.hook(eq.hookId()) : null;
        FishingGearConfig.BaitDef bait = (rod.allowBait() && eq.baitCount() > 0) ? cfg.bait(eq.baitId()) : null;
        return cfg.computeStats(rod, bobber, hook, bait);
    }

    public Season currentSeason() {
        MlcCalendar.CalendarSnapshot snap = worldService.currentCalendar();
        return snap != null ? snap.season() : Season.SPRING;
    }

    public int currentHour() {
        MlcCalendar.CalendarSnapshot snap = worldService.currentCalendar();
        return snap != null ? snap.realTime().getHour() : 12;
    }

    public WeatherState currentWeather() {
        WeatherState w = worldService.currentWeather();
        return w != null ? w : WeatherState.defaultClear();
    }

    public Map<String, SeasonalFishDatabase.CodexEntry> getPlayerCodex(UUID playerUuid) {
        return codexCache.computeIfAbsent(playerUuid, uuid -> {
            try {
                return new ConcurrentHashMap<>(database.loadPlayerCodex(uuid));
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "[mlcworld-fish] 读取玩家图鉴失败", e);
                return new ConcurrentHashMap<>();
            }
        });
    }

    public void evictCache(UUID playerUuid) {
        codexCache.remove(playerUuid);
    }

    /**
     * 处理在 {@code mlcworld} / 大厅世界钓起鱼类的完整结算（应用鱼竿/鱼漂/鱼钩/鱼饵综合加成）。
     */
    public void handleCatch(Player player, Location hookLocation, ItemStack rodItem) {
        Season season = currentSeason();
        int hour = currentHour();
        WeatherState weather = currentWeather();
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        FishingGearConfig.TackleStats stats = resolveStats(rodItem);

        SeasonalFishDefinition def = registry.roll(season, hour, weather, stats, rng);
        if (def == null) {
            return;
        }

        // 体长按 sizeBonus 向大体型倾斜
        double rawRoll = rng.nextDouble();
        double biased = stats.sizeBonus() > 0.001
                ? Math.pow(rawRoll, Math.max(0.35, 1.0 - stats.sizeBonus()))
                : rawRoll;
        double lengthCm = Math.round((def.minCm() + biased * (def.maxCm() - def.minCm())) * 10.0) / 10.0;
        String quality = rollQuality(rng, def.rarity(), stats.qualityBonus());
        ItemStack fishItem = itemFactory.createFish(def, quality, lengthCm, 1);

        // 消耗 1 个已装配鱼饵
        if (rodItem != null && gearItemFactory.isSeasonalRod(rodItem)) {
            FishingGearItemFactory.EquippedTackle eq = gearItemFactory.readTackle(rodItem);
            if (eq != null && eq.baitId() != null && eq.baitCount() > 0) {
                int remain = eq.baitCount() - 1;
                gearItemFactory.writeTackle(rodItem, eq.bobberId(), eq.hookId(),
                        remain > 0 ? eq.baitId() : null, remain, gearConfig);
                if (remain == 0) {
                    player.sendActionBar(miniMessage.deserialize("<#ffd166>鱼饵已用完，可在 /farm fish tackle 补充。"));
                }
            }
        }

        Map<Integer, ItemStack> overflow = player.getInventory().addItem(fishItem);
        if (!overflow.isEmpty()) {
            for (ItemStack leftover : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
            }
        }

        // 更新图鉴缓存与异步持久化
        long now = System.currentTimeMillis();
        Map<String, SeasonalFishDatabase.CodexEntry> codex = getPlayerCodex(player.getUniqueId());
        SeasonalFishDatabase.CodexEntry prev = codex.get(def.id());
        boolean firstCatch = (prev == null);
        boolean newRecord = (prev != null && lengthCm > prev.bestLengthCm());
        int nextCount = (prev == null ? 1 : prev.caughtCount() + 1);
        double nextBest = (prev == null ? lengthCm : Math.max(prev.bestLengthCm(), lengthCm));
        long firstAt = (prev == null ? now : prev.firstCaughtAt());
        codex.put(def.id(), new SeasonalFishDatabase.CodexEntry(def.id(), nextCount, nextBest, firstAt));
        database.recordCatchAsync(player.getUniqueId(), def.id(), lengthCm, now);

        // 全服最大体长纪录校验与喜报
        SeasonalFishDatabase.ServerRecord prevServer = serverRecords.get(def.id());
        boolean brokeServerRecord = (prevServer == null || lengthCm > prevServer.bestLengthCm());
        if (brokeServerRecord) {
            SeasonalFishDatabase.ServerRecord nextServer = new SeasonalFishDatabase.ServerRecord(
                    def.id(), player.getUniqueId().toString(), player.getName(), lengthCm, now);
            serverRecords.put(def.id(), nextServer);
            database.upsertServerRecordAsync(nextServer);
            if (prevServer != null || def.rarity() == SeasonalFishDefinition.Rarity.LEGENDARY) {
                var broadcast = miniMessage.deserialize(
                        "<#ffd166>♛ [全服渔获纪录] <#b8ffde>" + player.getName()
                                + " <#d8e3dc>钓起了 <" + def.colorHex() + "><b>" + def.displayName() + "</b>"
                                + " <#ffd166>(" + lengthCm + "cm)<#d8e3dc>，刷新全服体长纪录！");
                for (Player online : plugin.getServer().getOnlinePlayers()) {
                    if (MlcWorldService.isManagedWorld(online.getWorld())) {
                        online.sendMessage(broadcast);
                    }
                }
            }
        }

        // 视听反馈（含鱼漂特色粒子）
        Location fxLoc = hookLocation != null ? hookLocation : player.getLocation();
        player.getWorld().spawnParticle(Particle.SPLASH, fxLoc.clone().add(0, 0.25, 0), 18, 0.35, 0.2, 0.35, 0.15);
        if (stats.bobberParticle() != null && stats.bobberParticle() != Particle.SPLASH) {
            player.getWorld().spawnParticle(stats.bobberParticle(), fxLoc.clone().add(0, 0.35, 0), 10, 0.3, 0.25, 0.3, 0.03);
        }
        if (def.rarity() == SeasonalFishDefinition.Rarity.LEGENDARY) {
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.85f, 1.15f);
            player.getWorld().spawnParticle(Particle.END_ROD, fxLoc.clone().add(0, 0.5, 0), 16, 0.4, 0.4, 0.4, 0.05);
        } else if (def.rarity() == SeasonalFishDefinition.Rarity.RARE) {
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.35f);
        } else {
            player.playSound(player.getLocation(), Sound.ENTITY_FISHING_BOBBER_SPLASH, 0.8f, 1.15f);
        }

        String qualityPrefix = switch (quality) {
            case "GOLD" -> "<#ffd166>★ ";
            case "SILVER" -> "<#d8e3dc>☆ ";
            default -> "";
        };
        String suffix = firstCatch ? " <#b8ffde>[新图鉴！]" : (newRecord ? " <#ffd166>[破纪录！]" : "");
        player.sendMessage(miniMessage.deserialize(
                "<#71877a>[季节垂钓] <#d8e3dc>钓起了 " + qualityPrefix
                        + "<" + def.colorHex() + "><b>" + def.displayName() + "</b>"
                        + " <#aab8b0>(" + def.rarity().label() + " · " + lengthCm + "cm)" + suffix));
    }

    public long currentEpochDay() {
        MlcCalendar.CalendarSnapshot snap = worldService.currentCalendar();
        return snap != null ? snap.elapsedDays() : 0L;
    }

    /**
     * 确定性挑选每日 2 种当季热销渔获（收购价 ×1.35）。
     */
    public static java.util.Set<String> computeDailyHotFish(long epochDay, Season season, SeasonalFishRegistry reg) {
        if (reg == null) {
            return Collections.emptySet();
        }
        java.util.List<SeasonalFishDefinition> pool = new java.util.ArrayList<>(reg.bySeason(season));
        if (pool.isEmpty()) {
            return Collections.emptySet();
        }
        java.util.Collections.shuffle(pool, new java.util.Random(
                epochDay * 49_999L + (season != null ? season.ordinal() * 353L : 0L) + 0xF15AL));
        java.util.Set<String> result = new java.util.LinkedHashSet<>();
        for (int i = 0; i < Math.min(2, pool.size()); i++) {
            result.add(pool.get(i).id());
        }
        return Collections.unmodifiableSet(result);
    }

    public java.util.Set<String> todayHotFishIds() {
        return computeDailyHotFish(currentEpochDay(), currentSeason(), registry);
    }

    public Map<String, SeasonalFishDatabase.ServerRecord> allServerRecords() {
        return Collections.unmodifiableMap(serverRecords);
    }

    /**
     * 供收购箱结算季节鱼价格（含今日热销渔获 ×1.35 加成）；非本系统季节鱼返回 -1。
     */
    public double priceForItem(ItemStack item) {
        String id = itemFactory.fishId(item);
        if (id == null) {
            return -1.0;
        }
        SeasonalFishDefinition def = registry.get(id);
        if (def == null) {
            return -1.0;
        }
        String quality = itemFactory.quality(item);
        double length = itemFactory.lengthCm(item, def);
        double base = def.computePrice(quality, length);
        if (todayHotFishIds().contains(def.id())) {
            return Math.round(base * HOT_FISH_MULTIPLIER * 100.0) / 100.0;
        }
        return base;
    }

    public Map<String, SeasonalFishDatabase.CodexEntry> readOnlyCodex(UUID playerUuid) {
        return Collections.unmodifiableMap(getPlayerCodex(playerUuid));
    }

    private static String rollQuality(ThreadLocalRandom rng, SeasonalFishDefinition.Rarity rarity, double qualityBonus) {
        double bonus = Math.max(0.0, qualityBonus);
        double goldBase = switch (rarity) {
            case LEGENDARY -> 0.30;
            case RARE -> 0.18;
            case UNCOMMON -> 0.12;
            case COMMON -> 0.08;
        };
        double goldChance = Math.min(0.75, goldBase + bonus * 0.65);
        double silverChance = Math.min(0.95 - goldChance, 0.25 + bonus * 0.35);
        double r = rng.nextDouble();
        if (r < goldChance) {
            return "GOLD";
        }
        if (r < goldChance + silverChance) {
            return "SILVER";
        }
        return "NORMAL";
    }
}
