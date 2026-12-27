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
    private final FarmStamina stamina;
    final StructureService structures;
    private final java.util.Map<Long, List<CropDatabase.SprinklerRecord>> pendingPlates = new java.util.HashMap<>();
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
        this.stamina = new FarmStamina(plugin, farmService);
        this.structures = new StructureService(plugin, farmService, this, stamina);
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
            service.preparePlateCleanup();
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
            com.mlc.mlc.mlcmain.mlcworld.farm.FarmToolUpgradeMenu.closeAll();
            com.mlc.mlc.mlcmain.mlcworld.farm.FarmSellMenu.closeAll();
            if (service.plugin instanceof Mlc mlc && mlc.clientHandshake() != null) {
                mlc.clientHandshake().removeConnectListener(service.connectListener);
            }
            service.structures.close();
            service.stamina.close();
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
        stamina.sync(player, true);
        preview.clear(player, false);
        if (!renderer.isClientConnected(player)) {
            player.sendMessage(Component.text(
                    "检测到你未安装 MLC 客户端 Mod，已启用兼容发包显示（安装客户端 Mod 可获得俯视视角、高亮描边与 0ms 浇水体验）。",
                    NamedTextColor.YELLOW));
        }
        renderer.syncAllTo(player, database.all(), database.wateredFarmlandPositions(), registry);
    }

    public void clearFor(Player player) {
        stamina.sync(player, true);
        preview.clear(player, false);
        renderer.clearFor(player);
    }

    public void forgetViewer(Player player) {
        if (player != null) {
            stamina.forget(player);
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
        if (occupied(farmlandBlock.getRelative(BlockFace.UP))) return false;
        if (database.get(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ()) != null) {
            return false;
        }

        int cost = farmService.config().stamina().plant();
        if (!stamina.canWork(player, cost)) return false;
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
        stamina.finish(player, cost, Component.text("已种下 " + def.displayName() + (watered ? "（已湿润）" : "（记得浇水）"), NamedTextColor.GREEN));
        return true;
    }

    public boolean till(Player player, Block block) {
        return till(player, block, null);
    }

    public boolean till(Player player, Block block, ItemStack hoeItem) {
        if (player.isSneaking() || block.getType() == Material.FARMLAND) return false;
        if (!farmService.isFarmWorld(block.getWorld()) || !farmService.canEdit(player, block.getLocation())) {
            return false;
        }
        int cost = farmService.config().stamina().till();
        if (!stamina.canWork(player, cost)) return false;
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
            if (!target.getRelative(BlockFace.UP).getType().isAir() || occupied(target.getRelative(BlockFace.UP))) {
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
        stamina.finish(player, cost, tilled > 1 ? Component.text(
                "已范围开垦 " + tilled + " 格耕地（" + tier.areaLabel() + "）", NamedTextColor.GREEN) : null);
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
        int cost = farmService.config().stamina().till();
        if (!stamina.canWork(player, cost)) return false;
        farmlandBlock.setType(Material.DIRT);
        try {
            if (database.removeWateredFarmland(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ())) {
                renderer.forgetWateredSoil(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ());
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 清理已浇水空耕地记录失败", e);
        }
        Location fx = farmlandBlock.getLocation().add(0.5, 1.0, 0.5);
        farmlandBlock.getWorld().spawnParticle(Particle.BLOCK, fx, 8, 0.25, 0.05, 0.25, 0.02,
                Material.DIRT.createBlockData());
        farmlandBlock.getWorld().playSound(fx, Sound.ITEM_SHOVEL_FLATTEN, 0.8f, 0.95f);
        stamina.finish(player, cost, Component.text("已还原为普通泥土。", NamedTextColor.GRAY));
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
        int cost = farmService.config().stamina().water();
        if (!stamina.canWork(player, cost)) return false;
        FarmToolTier tier = itemFactory.toolTier(canItem);
        List<Block> targets = tier.affectedBlocks(farmlandBlock, player.getFacing());
        int wateredCount = 0;
        for (Block target : targets) {
            if (target.getType() != Material.FARMLAND || !farmService.canEdit(player, target.getLocation())) {
                continue;
            }
            CropInstance crop = database.get(target.getX(), target.getY(), target.getZ());
            try {
                if (crop != null) {
                    if (crop.watered()) continue;
                    CropInstance updated = crop.withWatered(true);
                    database.upsert(updated);
                    CropDefinition def = registry.get(crop.cropId());
                    if (def != null) renderer.spawnOrUpdate(target.getWorld(), updated, def);
                } else {
                    if (!database.addWateredFarmland(target.getX(), target.getY(), target.getZ())) continue;
                    renderer.upsertWatered(target.getX(), target.getY(), target.getZ());
                }
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 更新浇水状态失败", e);
                continue;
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
        stamina.finish(player, cost, Component.text("已浇水（剩余 " + nextLevel + "/" + tier.canCapacity() + rangeTip + "）", NamedTextColor.AQUA));
        return true;
    }

    static int scarecrowBonus(CropDatabase db, String world, int x, int z, double roll) {
        return roll < 0.15 && db.hasScarecrowNear(world, x, z) ? 1 : 0;
    }

    public boolean interactCrop(Player player, Block farmlandBlock, CropInstance crop) {
        CropDefinition def = registry.get(crop.cropId());
        if (def == null) {
            return false;
        }
        boolean mature = def.isMature(crop.stage());
        var costs = farmService.config().stamina();
        int cost = holdingHoe(player.getInventory().getItemInMainHand()) ? costs.till() : (mature ? costs.harvest() : 0);
        if (!mature) {
            if (!stamina.canWork(player, cost)) return true;
            Season season = currentSeason();
            String state = !def.growsIn(season) ? "反季休眠" : (crop.watered() ? "已浇水" : "待浇水");
            stamina.finish(player, cost, Component.text(
                    def.displayName() + " [" + (crop.stage() + 1) + "/" + def.stages() + "] · " + state,
                    NamedTextColor.AQUA
            ));
            return true;
        }
        if (!farmService.canEdit(player, farmlandBlock.getLocation())) {
            player.sendActionBar(Component.text("你没有权限采收该农场的作物。", NamedTextColor.RED));
            return true;
        }

        if (!stamina.canWork(player, cost)) return true;
        int amount = ThreadLocalRandom.current().nextInt(def.harvestMin(), def.harvestMax() + 1);
        int bonus = scarecrowBonus(database, farmlandBlock.getWorld().getName(), crop.x(), crop.z(),
                ThreadLocalRandom.current().nextDouble());
        amount += bonus;
        FarmFertilizer fert = database.getFertilizer(crop.x(), crop.y(), crop.z());
        String quality = rollQuality(fert == FarmFertilizer.QUALITY);
        ItemStack produce = itemFactory.createProduce(def, amount, quality);
        Location dropLoc = farmlandBlock.getLocation().add(0.5, 1.15, 0.5);
        var leftover = player.getInventory().addItem(produce);
        leftover.values().forEach(rest -> farmlandBlock.getWorld().dropItemNaturally(dropLoc, rest));

        farmlandBlock.getWorld().playSound(dropLoc, Sound.ENTITY_ITEM_PICKUP, 0.8f, 1.2f);
        if ("GOLD".equals(quality)) {
            farmlandBlock.getWorld().spawnParticle(Particle.END_ROD, dropLoc.clone().add(0, 0.25, 0), 12, 0.3, 0.3, 0.3, 0.04);
            farmlandBlock.getWorld().playSound(dropLoc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.45f);
        } else if ("SILVER".equals(quality)) {
            farmlandBlock.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, dropLoc, 14, 0.3, 0.25, 0.3, 0.03);
        } else {
            farmlandBlock.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, dropLoc, 8, 0.25, 0.2, 0.25, 0.02);
        }

        try {
            if (def.isRegrowable()) {
                CropInstance regrown = crop.withStage(def.regrowStage(), isCurrentlyRaining(), currentElapsedDay());
                database.upsert(regrown);
                renderer.spawnOrUpdate(farmlandBlock.getWorld(), regrown, def);
            } else {
                database.remove(crop.x(), crop.y(), crop.z());
                database.removeFertilizer(crop.x(), crop.y(), crop.z());
                renderer.remove(farmlandBlock.getWorld(), crop.x(), crop.y(), crop.z());
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 更新采收记录失败", e);
        }

        var message = Component.text("收获了 " + def.displayName() + " ×" + amount, NamedTextColor.GREEN);
        if (bonus > 0) {
            message = message.append(Component.text("（稻草人守护 +1）", NamedTextColor.GOLD));
            player.spawnParticle(Particle.WAX_ON, dropLoc, 2, 0.15, 0.1, 0.15, 0.0);
        }
        stamina.finish(player, cost, message);
        return true;
    }

    public boolean uproot(Player player, Block farmlandBlock, CropInstance crop) {
        if (!farmService.canEdit(player, farmlandBlock.getLocation())) {
            player.sendActionBar(Component.text("你没有权限铲除该作物。", NamedTextColor.RED));
            return false;
        }
        int cost = farmService.config().stamina().till();
        if (!stamina.canWork(player, cost)) return false;
        try {
            database.remove(crop.x(), crop.y(), crop.z());
            database.removeFertilizer(crop.x(), crop.y(), crop.z());
            renderer.remove(farmlandBlock.getWorld(), crop.x(), crop.y(), crop.z());
            farmlandBlock.getWorld().playSound(farmlandBlock.getLocation().add(0.5, 1.0, 0.5), Sound.BLOCK_GRASS_BREAK, 0.8f, 1.0f);
            stamina.finish(player, cost, Component.text("已铲除作物。", NamedTextColor.YELLOW));
            return true;
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "[mlcworld-crop] 铲除作物失败", e);
            return false;
        }
    }

    public boolean applyFertilizer(Player player, Block farmlandBlock, ItemStack fertItem) {
        if (!farmService.isFarmWorld(farmlandBlock.getWorld()) || !farmService.canEdit(player, farmlandBlock.getLocation())) {
            player.sendActionBar(Component.text("你没有权限在此处施肥。", NamedTextColor.RED));
            return false;
        }
        if (farmlandBlock.getType() != Material.FARMLAND) {
            return false;
        }
        FarmFertilizer fert = itemFactory.fertilizer(fertItem);
        if (fert == null) {
            return false;
        }
        FarmFertilizer existing = database.getFertilizer(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ());
        if (existing == fert) {
            player.sendActionBar(Component.text("这块耕地已经施过 " + fert.displayName() + " 了。", NamedTextColor.YELLOW));
            return true;
        }
        database.setFertilizer(farmlandBlock.getX(), farmlandBlock.getY(), farmlandBlock.getZ(), fert);
        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE) {
            fertItem.setAmount(fertItem.getAmount() - 1);
        }
        Location fx = farmlandBlock.getLocation().add(0.5, 1.08, 0.5);
        farmlandBlock.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, fx, 12, 0.3, 0.1, 0.3, 0.03);
        farmlandBlock.getWorld().playSound(fx, Sound.ITEM_BONE_MEAL_USE, 0.8f, 1.15f);
        player.sendActionBar(Component.text("已施撒 " + fert.displayName() + "！", NamedTextColor.GREEN));
        return true;
    }

    boolean inFarmWorld(Player player) {
        return farmService.isFarmWorld(player.getWorld());
    }

    CropDatabase.Decoration decorationAt(Block block) {
        return database.decorationAt(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    static boolean mayDecorate(FarmService farms, Player player, Block block) {
        return farms.isFarmWorld(block.getWorld())
                && farms.isMember(farms.plotAt(block.getLocation()), player.getUniqueId());
    }

    void placeDecoration(Player player, Block base, FarmDecoration type, ItemStack item) {
        World world = base.getWorld();
        if (!mayDecorate(farmService, player, base)) {
            player.sendActionBar(Component.text("只能在自己的农场或受信任的农场摆放。", NamedTextColor.RED));
            return;
        }
        if (!base.isSolid() || base.getY() + type.height() >= world.getMaxHeight()
                || database.getSprinkler(base.getX(), base.getY(), base.getZ()) != null) {
            player.sendActionBar(Component.text("请选一块有足够空间的坚实地面。", NamedTextColor.YELLOW));
            return;
        }
        for (int i = 1; i <= type.height(); i++) {
            Block cell = base.getRelative(BlockFace.UP, i);
            if (!cell.getType().isAir() && (!cell.isReplaceable() || cell.isLiquid())) {
                player.sendActionBar(Component.text("地面上方需要空出 " + type.height() + " 格。", NamedTextColor.YELLOW));
                return;
            }
        }
        CropDatabase.Decoration rec = new CropDatabase.Decoration(world.getName(), base.getX(), base.getY() + 1,
                base.getZ(), type, player.getUniqueId(), System.currentTimeMillis());
        if (!database.addDecoration(rec)) {
            player.sendActionBar(Component.text("这里无法摆放，请检查是否已有作物或设施。", NamedTextColor.YELLOW));
            return;
        }
        item.setAmount(item.getAmount() - 1);
        player.getInventory().setItemInMainHand(item);
        renderer.upsertStaticModel(rec.x(), rec.y(), rec.z(), type.placedModel());
        if (type == FarmDecoration.SCARECROW) {
            showSquareBorder(player, rec.x(), rec.y(), rec.z(), FarmDecoration.SCARECROW_RADIUS,
                    Particle.HAPPY_VILLAGER);
        }
    }

    private static void showSquareBorder(Player player, int x, int y, int z, int radius, Particle particle) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (onSquareBorder(dx, dz, radius)) {
                    player.spawnParticle(particle, x + dx + 0.5, y + 0.15, z + dz + 0.5, 1, 0, 0, 0, 0);
                }
            }
        }
    }

    static boolean onSquareBorder(int dx, int dz, int radius) {
        return Math.max(Math.abs(dx), Math.abs(dz)) == radius;
    }

    private boolean holdingHoe(ItemStack hand) {
        return CropItemFactory.TOOL_HOE.equals(itemFactory.toolId(hand));
    }

    private int hoeCost(ItemStack hand) {
        return holdingHoe(hand) ? farmService.config().stamina().till() : 0;
    }

    boolean canCast(Player player) {
        return stamina.canWork(player, farmService.config().stamina().cast());
    }

    void finishCast(Player player) {
        stamina.finish(player, farmService.config().stamina().cast(), null);
    }

    void interactDecoration(Player player, CropDatabase.Decoration rec, ItemStack hand) {
        World world = player.getWorld();
        if (!world.getName().equals(rec.world())
                || !mayDecorate(farmService, player, world.getBlockAt(rec.x(), rec.y(), rec.z()))) return;
        if (hand != null && !hand.getType().isAir() && !player.isSneaking()) return;
        ItemStack back = itemFactory.createDecoration(rec.type());
        var inventory = player.getInventory();
        if (inventory.firstEmpty() < 0 && java.util.Arrays.stream(inventory.getStorageContents())
                .noneMatch(stack -> stack != null && stack.isSimilar(back) && stack.getAmount() < stack.getMaxStackSize())) {
            player.sendActionBar(Component.text("背包已满，请先腾出一个空位。", NamedTextColor.YELLOW));
            return;
        }
        int cost = hoeCost(hand);
        if (!stamina.canWork(player, cost)) return;
        if (database.removeDecoration(rec)) {
            stamina.finish(player, cost, null);
            inventory.addItem(back);
            renderer.removeStaticModel(world, rec.x(), rec.y(), rec.z());
        }
    }

    static void refillCan(Player player, CropItemFactory factory, ItemStack can) {
        int cap = fillAndSync(player, factory, can);
        player.playSound(player.getLocation(), Sound.ITEM_BUCKET_FILL, 0.7f, 1.2f);
        player.sendActionBar(Component.text("水壶已装满（" + cap + "/" + cap + "）。", NamedTextColor.AQUA));
    }

    static int fillAndSync(Player player, CropItemFactory factory, ItemStack can) {
        int cap = factory.canCapacity(can);
        factory.setWaterLevel(can, cap);
        player.getInventory().setItemInMainHand(can);
        player.updateInventory();
        return cap;
    }

    // Migrate existing installations without loading dormant chunks.
    private void preparePlateCleanup() {
        World world = farmService.farmWorld();
        for (var rec : database.allSprinklers()) {
            int cx = rec.x() >> 4, cz = rec.z() >> 4;
            if (world != null && world.isChunkLoaded(cx, cz)) {
                clearLegacyPlate(world.getBlockAt(rec.x(), rec.y(), rec.z()), rec);
            } else {
                pendingPlates.computeIfAbsent(org.bukkit.Chunk.getChunkKey(cx, cz),
                        ignored -> new java.util.ArrayList<>()).add(rec);
            }
        }
    }

    void onChunkLoad(org.bukkit.Chunk chunk) {
        if (pendingPlates.isEmpty() || !farmService.isFarmWorld(chunk.getWorld())) return;
        var records = pendingPlates.remove(chunk.getChunkKey());
        if (records == null) return;
        for (var rec : records) {
            if (rec.equals(database.getSprinkler(rec.x(), rec.y(), rec.z()))) {
                clearLegacyPlate(chunk.getBlock(rec.x() & 15, rec.y(), rec.z() & 15), rec);
            }
        }
    }

    static void clearLegacyPlate(Block block, CropDatabase.SprinklerRecord rec) {
        if (block.getType() == rec.tier().legacyPlate()) block.setType(Material.AIR);
    }

    boolean sprinklerAt(Block cell) {
        return farmService.isFarmWorld(cell.getWorld())
                && database.getSprinkler(cell.getX(), cell.getY(), cell.getZ()) != null;
    }

    boolean structureAt(Block b) {
        return database.structures.at(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()) != null;
    }

    boolean occupied(Block cell) {
        return structureAt(cell) || decorationAt(cell) != null || sprinklerAt(cell);
    }

    public boolean placeSprinkler(Player player, Block baseBlock, ItemStack sprinklerItem) {
        if (!farmService.isFarmWorld(baseBlock.getWorld()) || !farmService.canEdit(player, baseBlock.getLocation())) {
            player.sendActionBar(Component.text("你没有权限在此处放置洒水器。", NamedTextColor.RED));
            return false;
        }
        FarmSprinklerTier tier = itemFactory.sprinklerTier(sprinklerItem);
        if (tier == null) {
            return false;
        }
        Block placeBlock = baseBlock.getRelative(BlockFace.UP);
        if (occupied(placeBlock) || !placeBlock.getType().isAir()) {
            player.sendActionBar(Component.text("目标方块上方必须为空才能放置洒水器。", NamedTextColor.YELLOW));
            return false;
        }
        if (database.get(baseBlock.getX(), baseBlock.getY(), baseBlock.getZ()) != null) {
            player.sendActionBar(Component.text("不能把洒水器直接压在作物上。", NamedTextColor.YELLOW));
            return false;
        }
        if (database.getSprinkler(placeBlock.getX(), placeBlock.getY(), placeBlock.getZ()) != null) {
            return false;
        }
        FarmPlot plot = farmService.plotAt(placeBlock.getLocation());
        int plotIndex = plot != null ? plot.plotIndex() : -1;
        CropDatabase.SprinklerRecord rec = new CropDatabase.SprinklerRecord(
                placeBlock.getX(), placeBlock.getY(), placeBlock.getZ(), plotIndex, tier);
        int cost = farmService.config().stamina().sprinkler();
        if (!stamina.canWork(player, cost)) return true;
        database.upsertSprinkler(rec);
        renderer.spawnOrUpdateSprinkler(baseBlock.getWorld(), rec);
        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE) {
            sprinklerItem.setAmount(sprinklerItem.getAmount() - 1);
        }
        int watered = runSprinkler(baseBlock.getWorld(), rec);
        showSquareBorder(player, rec.x(), rec.y(), rec.z(), tier.radius(), Particle.SPLASH);
        Location fx = placeBlock.getLocation().add(0.5, 0.3, 0.5);
        baseBlock.getWorld().playSound(fx, Sound.BLOCK_COPPER_PLACE, 0.9f, 1.1f);
        stamina.finish(player, cost, Component.text("已放置 " + tier.displayName() + "（" + tier.areaLabel()
                + "，已自动浇灌 " + watered + " 格）", NamedTextColor.AQUA));
        return true;
    }

    public boolean pickupSprinkler(Player player, Block cell) {
        CropDatabase.SprinklerRecord rec = database.getSprinkler(cell.getX(), cell.getY(), cell.getZ());
        if (rec == null || !farmService.isFarmWorld(cell.getWorld())) {
            return false;
        }
        if (!farmService.canEdit(player, cell.getLocation())) {
            player.sendActionBar(Component.text("你没有权限回收此洒水器。", NamedTextColor.RED));
            return true;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!player.isSneaking() || !holdingHoe(hand)) {
            int cost = hoeCost(hand);
            if (!stamina.canWork(player, cost)) return true;
            stamina.finish(player, cost, Component.text(rec.tier().displayName() + "（" + rec.tier().areaLabel()
                    + "，每日自动浇水 · 手持农场锄头潜行左键或右键回收）", NamedTextColor.AQUA));
            return true;
        }
        int cost = farmService.config().stamina().sprinkler();
        if (!stamina.canWork(player, cost)) return true;
        if (database.removeSprinkler(rec.x(), rec.y(), rec.z()) == null) return true;
        renderer.removeStaticModel(cell.getWorld(), rec.x(), rec.y(), rec.z());
        ItemStack back = itemFactory.createSprinkler(rec.tier(), 1);
        var overflow = player.getInventory().addItem(back);
        overflow.values().forEach(rest -> cell.getWorld().dropItemNaturally(cell.getLocation().add(0.5, 0.5, 0.5), rest));
        cell.getWorld().playSound(cell.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_COPPER_BREAK, 0.8f, 1.15f);
        stamina.finish(player, cost, Component.text("已回收 " + rec.tier().displayName() + "。", NamedTextColor.YELLOW));
        return true;
    }

    private int runSprinkler(World world, CropDatabase.SprinklerRecord rec) {
        if (world == null) {
            return 0;
        }
        int r = rec.tier().radius();
        int groundY = rec.y() - 1;
        int count = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                int tx = rec.x() + dx;
                int tz = rec.z() + dz;
                CropInstance crop = database.get(tx, groundY, tz);
                if (crop != null) {
                    if (!crop.watered()) {
                        CropInstance updated = crop.withWatered(true);
                        try {
                            database.upsert(updated);
                        } catch (SQLException ignored) {
                        }
                        CropDefinition def = registry.get(crop.cropId());
                        if (def != null) {
                            renderer.spawnOrUpdate(world, updated, def);
                        }
                    }
                    count++;
                } else if (world.getBlockAt(tx, groundY, tz).getType() == Material.FARMLAND) {
                    try {
                        if (database.addWateredFarmland(tx, groundY, tz)) {
                            renderer.upsertWatered(tx, groundY, tz);
                        }
                    } catch (SQLException ignored) {
                    }
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 现实跨天时推进所有已浇水（或正在下雨）且当季适宜的作物，并自动触发所有洒水器与保湿肥效果。
     */
    public void processDailyGrowth(long newDay, Season season) {
        boolean raining = isCurrentlyRaining();
        int grown = 0;
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        for (CropInstance crop : database.all()) {
            CropDefinition def = registry.get(crop.cropId());
            if (def == null) {
                continue;
            }
            FarmFertilizer fert = database.getFertilizer(crop.x(), crop.y(), crop.z());
            boolean canGrow = def.growsIn(season) && (crop.watered() || raining) && !def.isMature(crop.stage());
            int step = 1;
            if (canGrow && fert == FarmFertilizer.GROWTH && rng.nextDouble() < 0.50) {
                step = 2;
            }
            int nextStage = canGrow ? Math.min(def.maxStage(), crop.stage() + step) : crop.stage();
            boolean keepWatered = raining || (fert == FarmFertilizer.RETAIN && rng.nextDouble() < 0.65);
            CropInstance updated = crop.withStage(nextStage, keepWatered, newDay);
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

        // 自动洒水器为新的一天湿润周围耕地与作物
        World farmWorld = MlcWorldService.instance() != null ? MlcWorldService.instance().world() : null;
        int sprinklerWatered = 0;
        if (farmWorld != null) {
            for (CropDatabase.SprinklerRecord rec : database.allSprinklers()) {
                sprinklerWatered += runSprinkler(farmWorld, rec);
            }
        }

        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            if (farmService.isFarmWorld(player.getWorld())) {
                renderer.syncAllTo(player, database.all(), database.wateredFarmlandPositions(), registry);
            }
        }
        structures.workshop.daily(newDay);
        CropMarketService.MarketSnapshot market = marketService.currentMarket(newDay, season);
        plugin.getLogger().info("[mlcworld-crop] 跨天生长结算完成：推进 " + grown + " 株作物（降雨：" + raining
                + "，洒水器自动浇灌：" + sprinklerWatered + " 格，滞销：" + market.oversuppliedCropIds().size()
                + " 种，热销：" + market.hotCropIds().size() + " 种）。");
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

    private String rollQuality(boolean qualityFertilized) {
        double r = ThreadLocalRandom.current().nextDouble();
        double gold = qualityFertilized ? 0.35 : 0.10;
        double silver = qualityFertilized ? 0.40 : 0.25;
        if (r < gold) {
            return "GOLD";
        }
        if (r < gold + silver) {
            return "SILVER";
        }
        return "NORMAL";
    }
}
