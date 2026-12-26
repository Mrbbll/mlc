package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.ClientHandshake;
import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.mlcworld.MlcCalendar;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.Season;
import com.mlc.mlc.mlcmain.mlcworld.WeatherState;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmPlot;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * {@code mlcworld} 自定义作物核心服务：种植校验、浇水、每日生长结算、天气联动与采收。
 */
public final class CropService {
    private static CropService instance;

    private final JavaPlugin plugin;
    private final FarmService farmService;
    private final CropRegistry registry;
    private final CropItemFactory itemFactory;
    private final CropDatabase database;
    private final CropMarketService marketService;
    private final ClientBridgeCropRenderer renderer;
    private final CropPreview preview;
    private final java.util.function.Consumer<Player> connectListener;

    private CropService(JavaPlugin plugin, FarmService farmService) throws SQLException {
        this.plugin = plugin;
        this.farmService = farmService;
        this.registry = new CropRegistry();
        this.registry.reload(plugin);
        this.itemFactory = new CropItemFactory(plugin);
        this.database = new CropDatabase(new File(plugin.getDataFolder(), "farm/farm_data.db"));
        this.marketService = new CropMarketService(database, registry);
        this.renderer = new ClientBridgeCropRenderer(plugin, farmService, itemFactory, database, registry);
        this.preview = new CropPreview(itemFactory, registry);
        this.connectListener = player -> {
            if (this.farmService.isFarmWorld(player.getWorld())) {
                syncAllTo(player);
            }
        };
        if (plugin instanceof Mlc mlc && mlc.clientHandshake() != null) {
            mlc.clientHandshake().addConnectListener(connectListener);
        }
    }

    public static CropService init(JavaPlugin plugin, FarmService farmService) {
        shutdown();
        try {
            CropService service = new CropService(plugin, farmService);
            instance = service;
            plugin.getLogger().info("[mlcworld-crop] 自定义作物系统已启用（已注册 " + service.registry.all().size()
                    + " 种作物，已种植 " + service.database.all().size() + " 株）");
            return service;
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "[mlcworld-crop] 初始化作物数据表失败", e);
            return null;
        }
    }

    public static CropService instance() {
        return instance;
    }

    public static void shutdown() {
        CropService service = instance;
        if (service != null) {
            com.mlc.mlc.mlcmain.mlcworld.farm.FarmSellMenu.closeAll();
            if (service.plugin instanceof Mlc mlc && mlc.clientHandshake() != null) {
                mlc.clientHandshake().removeConnectListener(service.connectListener);
            }
            service.preview.clearAll();
            service.renderer.shutdown();
            service.database.shutdown();
            instance = null;
        }
    }

    public int showPreview(Player player, Season filterOrNull) {
        return preview.show(player, filterOrNull);
    }

    public boolean clearPreview(Player player) {
        boolean cleared = preview.clear(player, true);
        if (cleared) {
            renderer.syncAllTo(player, database.all(), database.wateredFarmlandPositions(), registry);
        }
        return cleared;
    }

    public void syncAllTo(Player player) {
        preview.clear(player, false);
        if (!renderer.isClientConnected(player)) {
            player.sendMessage(Component.text(
                    "检测到你未安装 MLC 客户端 Mod，已启用兼容发包显示（安装客户端 Mod 可获得俯视视角、高亮描边与 0ms 浇水体验）。",
                    NamedTextColor.YELLOW));
        }
        renderer.syncAllTo(player, database.all(), database.wateredFarmlandPositions(), registry);
    }

    public void clearFor(Player player) {
        preview.clear(player, false);
        renderer.clearFor(player);
    }

    public void forgetViewer(Player player) {
        if (player != null) {
            preview.forget(player.getUniqueId());
            renderer.forgetViewer(player.getUniqueId());
        }
    }

    public boolean reload() {
        boolean ok = registry.reload(plugin);
        if (ok) {
            for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
                if (farmService.isFarmWorld(player.getWorld())) {
                    syncAllTo(player);
                }
            }
        }
        return ok;
    }

    public CropRegistry registry() {
        return registry;
    }

    public CropItemFactory itemFactory() {
        return itemFactory;
    }

    public CropDatabase database() {
        return database;
    }

    public CropMarketService market() {
        return marketService;
    }

    public CropRenderer renderer() {
        return renderer;
    }

    public Season currentSeason() {
        MlcWorldService ws = MlcWorldService.instance();
        MlcCalendar.CalendarSnapshot snap = ws != null ? ws.currentCalendar() : null;
        return snap != null ? snap.season() : Season.SPRING;
    }

    public long currentElapsedDay() {
        MlcWorldService ws = MlcWorldService.instance();
        MlcCalendar.CalendarSnapshot snap = ws != null ? ws.currentCalendar() : null;
        return snap != null ? snap.elapsedDays() : 0L;
    }

    public boolean isCurrentlyRaining() {
        MlcWorldService ws = MlcWorldService.instance();
        if (ws == null) {
            return false;
        }
        WeatherState weather = ws.currentWeather();
        return weather != null && weather.isStorming();
    }

    public boolean plant(Player player, Block farmlandBlock, ItemStack seedItem) {
        World world = farmlandBlock.getWorld();
        if (!farmService.isFarmWorld(world)) {
            player.sendActionBar(Component.text("该种子只能在 mlcworld 农场世界种植。", NamedTextColor.RED));
            return false;
        }
        if (!farmService.canEdit(player, farmlandBlock.getLocation())) {
            player.sendActionBar(Component.text("你没有权限在该农场区域种植。", NamedTextColor.RED));
            return false;
        }
        if (farmlandBlock.getType() != Material.FARMLAND) {
            player.sendActionBar(Component.text("请先用农场铁锄开垦耕地后再播种。", NamedTextColor.YELLOW));
            return false;
        }
        if (!farmlandBlock.getRelative(BlockFace.UP).getType().isAir()) {
            player.sendActionBar(Component.text("耕地上方必须为空才能播种。", NamedTextColor.YELLOW));
            return false;
        }

        String cropId = itemFactory.seedCropId(seedItem);
        CropDefinition def = registry.get(cropId);
        if (def == null) {
            player.sendActionBar(Component.text("未知的作物种子：" + cropId, NamedTextColor.RED));
            return false;
        }
        Season season = currentSeason();
        if (!def.growsIn(season)) {
            player.sendActionBar(Component.text(def.displayName() + " 只能在【" + def.seasonLabel() + "】种植（当前为 "
                    + season.displayName() + "）。", NamedTextColor.YELLOW));
            return false;
        }
        if (database.get(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ()) != null) {
            return false;
        }

        FarmPlot plot = farmService.plotAt(farmlandBlock.getLocation());
        int plotIndex = plot != null ? plot.plotIndex() : -1;
        long today = currentElapsedDay();
        boolean wasEmptyWatered = database.isWateredFarmland(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ());
        boolean watered = isCurrentlyRaining() || wasEmptyWatered;
        CropInstance crop = new CropInstance(
                farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ(),
                plotIndex, def.id(), 0, watered, today, today
        );
        try {
            database.upsert(crop);
            if (wasEmptyWatered) {
                database.removeWateredFarmland(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ());
                renderer.removeWatered(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ());
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 保存种植记录失败", e);
            return false;
        }

        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE) {
            seedItem.setAmount(seedItem.getAmount() - 1);
        }
        renderer.spawnOrUpdate(world, crop, def);
        world.playSound(farmlandBlock.getLocation().add(0.5, 1.0, 0.5), Sound.ITEM_CROP_PLANT, 0.8f, 1.0f);
        player.sendActionBar(Component.text("已种下 " + def.displayName() + (watered ? "（已湿润）" : "（记得浇水）"), NamedTextColor.GREEN));
        return true;
    }

    public boolean till(Player player, Block block) {
        return till(player, block, null);
    }

    public boolean till(Player player, Block block, ItemStack hoeItem) {
        if (!farmService.isFarmWorld(block.getWorld()) || !farmService.canEdit(player, block.getLocation())) {
            return false;
        }
        FarmToolTier tier = hoeItem != null ? itemFactory.toolTier(hoeItem) : FarmToolTier.IRON;
        List<Block> targets = tier.affectedBlocks(block, player.getFacing());
        int tilled = 0;
        for (Block target : targets) {
            if (!farmService.canEdit(player, target.getLocation())) {
                continue;
            }
            Material type = target.getType();
            if (type != Material.GRASS_BLOCK && type != Material.DIRT && type != Material.COARSE_DIRT && type != Material.ROOTED_DIRT) {
                continue;
            }
            if (!target.getRelative(BlockFace.UP).getType().isAir()) {
                continue;
            }
            target.setType(Material.FARMLAND);
            tilled++;
            if (tilled <= 15) {
                target.getWorld().spawnParticle(Particle.BLOCK, target.getLocation().add(0.5, 1.0, 0.5),
                        5, 0.2, 0.05, 0.2, 0.02, Material.DIRT.createBlockData());
            }
        }
        if (tilled == 0) {
            return false;
        }
        block.getWorld().playSound(block.getLocation().add(0.5, 1.0, 0.5), Sound.ITEM_HOE_TILL, 0.9f, 1.0f);
        if (tilled > 1) {
            player.sendActionBar(Component.text("已范围开垦 " + tilled + " 格耕地（" + tier.areaLabel() + "）", NamedTextColor.GREEN));
        }
        return true;
    }

    public boolean untill(Player player, Block farmlandBlock) {
        if (!farmService.isFarmWorld(farmlandBlock.getWorld()) || !farmService.canEdit(player, farmlandBlock.getLocation())) {
            return false;
        }
        if (farmlandBlock.getType() != Material.FARMLAND) {
            return false;
        }
        if (database.get(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ()) != null) {
            return false;
        }
        farmlandBlock.setType(Material.DIRT);
        try {
            if (database.removeWateredFarmland(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ())) {
                renderer.removeWatered(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ());
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 清理已浇水空耕地记录失败", e);
        }
        Location fx = farmlandBlock.getLocation().add(0.5, 1.0, 0.5);
        farmlandBlock.getWorld().spawnParticle(Particle.BLOCK, fx, 8, 0.25, 0.05, 0.25, 0.02,
                Material.DIRT.createBlockData());
        farmlandBlock.getWorld().playSound(fx, Sound.ITEM_SHOVEL_FLATTEN, 0.8f, 0.95f);
        player.sendActionBar(Component.text("已还原为普通泥土。", NamedTextColor.GRAY));
        return true;
    }

    public boolean water(Player player, Block farmlandBlock, ItemStack canItem) {
        if (!farmService.isFarmWorld(farmlandBlock.getWorld()) || !farmService.canEdit(player, farmlandBlock.getLocation())) {
            return false;
        }
        int level = itemFactory.getWaterLevel(canItem);
        if (level <= 0) {
            player.sendActionBar(Component.text("水壶空了，请右键水源补水。", NamedTextColor.YELLOW));
            return false;
        }
        if (farmlandBlock.getType() != Material.FARMLAND) {
            return false;
        }
        FarmToolTier tier = itemFactory.toolTier(canItem);
        List<Block> targets = tier.affectedBlocks(farmlandBlock, player.getFacing());
        int wateredCount = 0;
        for (Block target : targets) {
            if (target.getType() != Material.FARMLAND || !farmService.canEdit(player, target.getLocation())) {
                continue;
            }
            CropInstance crop = database.get(target.getX(), target.getY(), target.getZ());
            if (crop != null) {
                if (!crop.watered()) {
                    CropInstance updated = crop.withWatered(true);
                    try {
                        database.upsert(updated);
                    } catch (SQLException e) {
                        plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 更新浇水状态失败", e);
                    }
                    CropDefinition def = registry.get(crop.cropId());
                    if (def != null) {
                        renderer.spawnOrUpdate(target.getWorld(), updated, def);
                    }
                }
            } else {
                try {
                    if (database.addWateredFarmland(target.getX(), target.getY(), target.getZ())) {
                        renderer.upsertWatered(target.getX(), target.getY(), target.getZ());
                    }
                } catch (SQLException e) {
                    plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 保存已浇水空耕地失败", e);
                }
            }
            wateredCount++;
            Location tileFx = target.getLocation().add(0.5, 1.05, 0.5);
            target.getWorld().spawnParticle(Particle.SPLASH, tileFx, 8, 0.25, 0.08, 0.25, 0.05);
        }
        if (wateredCount == 0) {
            return false;
        }
        int nextLevel = level - 1;
        itemFactory.setWaterLevel(canItem, nextLevel);
        Location fx = farmlandBlock.getLocation().add(0.5, 1.05, 0.5);
        farmlandBlock.getWorld().playSound(fx, Sound.ITEM_BUCKET_EMPTY, 0.5f, 1.4f);
        String rangeTip = wateredCount > 1 ? (" · 覆盖 " + wateredCount + " 格") : "";
        player.sendActionBar(Component.text("已浇水（剩余 " + nextLevel + "/" + tier.canCapacity() + rangeTip + "）", NamedTextColor.AQUA));
        return true;
    }

    public boolean interactCrop(Player player, Block farmlandBlock, CropInstance crop) {
        CropDefinition def = registry.get(crop.cropId());
        if (def == null) {
            return false;
        }
        if (!def.isMature(crop.stage())) {
            Season season = currentSeason();
            String state = !def.growsIn(season) ? "反季休眠" : (crop.watered() ? "已浇水" : "待浇水");
            player.sendActionBar(Component.text(
                    def.displayName() + " [" + (crop.stage() + 1) + "/" + def.stages() + "] · " + state,
                    NamedTextColor.AQUA
            ));
            return true;
        }
        if (!farmService.canEdit(player, farmlandBlock.getLocation())) {
            player.sendActionBar(Component.text("你没有权限采收该农场的作物。", NamedTextColor.RED));
            return true;
        }

        int amount = ThreadLocalRandom.current().nextInt(def.harvestMin(), def.harvestMax() + 1);
        String quality = rollQuality();
        ItemStack produce = itemFactory.createProduce(def, amount, quality);
        Location dropLoc = farmlandBlock.getLocation().add(0.5, 1.15, 0.5);
        var leftover = player.getInventory().addItem(produce);
        leftover.values().forEach(rest -> farmlandBlock.getWorld().dropItemNaturally(dropLoc, rest));

        farmlandBlock.getWorld().playSound(dropLoc, Sound.ENTITY_ITEM_PICKUP, 0.8f, 1.2f);
        farmlandBlock.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, dropLoc, 8, 0.25, 0.2, 0.25, 0.02);

        try {
            if (def.isRegrowable()) {
                CropInstance regrown = crop.withStage(def.regrowStage(), isCurrentlyRaining(), currentElapsedDay());
                database.upsert(regrown);
                renderer.spawnOrUpdate(farmlandBlock.getWorld(), regrown, def);
            } else {
                database.remove(crop.x(), crop.y(), crop.z());
                renderer.remove(farmlandBlock.getWorld(), crop.x(), crop.y(), crop.z());
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 更新采收记录失败", e);
        }

        player.sendActionBar(Component.text("收获了 " + def.displayName() + " ×" + amount, NamedTextColor.GREEN));
        return true;
    }

    public boolean uproot(Player player, Block farmlandBlock, CropInstance crop) {
        if (!farmService.canEdit(player, farmlandBlock.getLocation())) {
            player.sendActionBar(Component.text("你没有权限铲除该作物。", NamedTextColor.RED));
            return false;
        }
        try {
            database.remove(crop.x(), crop.y(), crop.z());
            renderer.remove(farmlandBlock.getWorld(), crop.x(), crop.y(), crop.z());
            farmlandBlock.getWorld().playSound(farmlandBlock.getLocation().add(0.5, 1.0, 0.5), Sound.BLOCK_GRASS_BREAK, 0.8f, 1.0f);
            player.sendActionBar(Component.text("已铲除作物。", NamedTextColor.YELLOW));
            return true;
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 铲除作物失败", e);
            return false;
        }
    }

    /**
     * 现实跨天时推进所有已浇水（或正在下雨）且当季适宜的作物。
     */
    public void processDailyGrowth(long newDay, Season season) {
        boolean raining = isCurrentlyRaining();
        int grown = 0;

        for (CropInstance crop : database.all()) {
            CropDefinition def = registry.get(crop.cropId());
            if (def == null) {
                continue;
            }
            boolean canGrow = def.growsIn(season) && (crop.watered() || raining) && !def.isMature(crop.stage());
            int nextStage = canGrow ? Math.min(def.maxStage(), crop.stage() + 1) : crop.stage();
            CropInstance updated = crop.withStage(nextStage, raining, newDay);
            try {
                database.upsert(updated);
                if (canGrow) {
                    grown++;
                }
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 跨天结算失败: " + crop.posKey(), e);
            }
        }
        if (!raining) {
            try {
                database.clearWateredFarmland();
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 清空已浇水空耕地失败", e);
            }
        }
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            if (farmService.isFarmWorld(player.getWorld())) {
                renderer.syncAllTo(player, database.all(), database.wateredFarmlandPositions(), registry);
            }
        }
        CropMarketService.MarketSnapshot market = marketService.currentMarket(newDay, season);
        plugin.getLogger().info("[mlcworld-crop] 跨天生长结算完成：推进 " + grown + " 株作物（降雨自动浇水：" + raining
                + "，滞销：" + market.oversuppliedCropIds().size() + " 种，热销：" + market.hotCropIds().size() + " 种）。");
    }

    /**
     * 管理员调试用：立即让半径内的作物推进 1 个生长阶段。
     */
    public int forceGrowNear(Location center, int radius) {
        World world = center.getWorld();
        if (!farmService.isFarmWorld(world)) {
            return 0;
        }
        List<CropInstance> near = database.findNear(center.getBlockX(), center.getBlockY(), center.getBlockZ(), radius);
        int count = 0;
        long today = currentElapsedDay();
        for (CropInstance crop : near) {
            CropDefinition def = registry.get(crop.cropId());
            if (def == null || def.isMature(crop.stage())) {
                continue;
            }
            CropInstance updated = crop.withStage(crop.stage() + 1, crop.watered(), today);
            try {
                database.upsert(updated);
                renderer.spawnOrUpdate(world, updated, def);
                count++;
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 调试催熟失败: " + crop.posKey(), e);
            }
        }
        return count;
    }

    private String rollQuality() {
        double r = ThreadLocalRandom.current().nextDouble();
        if (r < 0.10) {
            return "GOLD";
        }
        if (r < 0.35) {
            return "SILVER";
        }
        return "NORMAL";
    }
}
