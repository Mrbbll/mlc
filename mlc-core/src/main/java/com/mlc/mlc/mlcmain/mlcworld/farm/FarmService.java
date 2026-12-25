package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.mlcmain.mlcworld.MlcWorldConfig;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.sk89q.worldedit.math.BlockVector3;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * 星露谷式个人地皮农场服务：分配 128x128 地皮、异步粘贴 FAWE 模板、信任协作、冒险模式切换与权限查询。
 */
public final class FarmService {
    private static FarmService instance;

    private final JavaPlugin plugin;
    private final MlcWorldService worldService;
    private final FarmDatabase database;
    private final NamespacedKey prevGameModeKey;
    private final Set<Integer> pastingPlots = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean warnedMissingTemplate = new AtomicBoolean(false);

    private volatile MlcWorldConfig.FarmConfig farmConfig;
    private volatile FarmGrid grid;
    private volatile String farmWorldName;
    private volatile boolean closed = false;

    private FarmService(JavaPlugin plugin, MlcWorldService worldService, MlcWorldConfig config) throws SQLException {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.worldService = Objects.requireNonNull(worldService, "worldService");
        this.farmWorldName = config.worldName();
        this.farmConfig = config.farm();
        this.grid = new FarmGrid(farmConfig.plotSize(), farmConfig.plotSpacing());
        this.prevGameModeKey = new NamespacedKey(plugin, "farm_prev_gamemode");
        this.database = new FarmDatabase(new File(plugin.getDataFolder(), "farm/farm_data.db"));
    }

    public static FarmService init(JavaPlugin plugin, MlcWorldService worldService, MlcWorldConfig config) {
        shutdown();
        try {
            FarmService service = new FarmService(plugin, worldService, config);
            instance = service;
            CropService.init(plugin, service);
            plugin.getLogger().info("[mlcworld-farm] 农场系统已启用（地皮 " + config.farm().plotSize() + "x"
                    + config.farm().plotSize() + "，间距 " + config.farm().plotSpacing()
                    + "，已加载地皮数：" + service.database.plotCount() + "）");
            return service;
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "[mlcworld-farm] 初始化农场数据库失败", e);
            return null;
        }
    }

    public static FarmService instance() {
        return instance;
    }

    public static void shutdown() {
        CropService.shutdown();
        FarmService service = instance;
        if (service != null) {
            service.closed = true;
            service.database.shutdown();
            instance = null;
        }
    }

    public void reload(MlcWorldConfig newConfig) {
        this.farmWorldName = newConfig.worldName();
        this.farmConfig = newConfig.farm();
        this.grid = new FarmGrid(farmConfig.plotSize(), farmConfig.plotSpacing());
        this.warnedMissingTemplate.set(false);
        CropService cropService = CropService.instance();
        if (cropService != null) {
            cropService.reload();
        }
    }

    public MlcWorldConfig.FarmConfig config() {
        return farmConfig;
    }

    public FarmGrid grid() {
        return grid;
    }

    public FarmDatabase database() {
        return database;
    }

    public boolean isEnabled() {
        return farmConfig.enabled();
    }

    /**
     * 仅匹配 {@code mlcworld}（不包含大厅 {@code mlc:lobbyworld}）。
     */
    public boolean isFarmWorld(World world) {
        return world != null && farmWorldName.equalsIgnoreCase(world.getName());
    }

    public World farmWorld() {
        return worldService.world();
    }

    public FarmPlot plotByOwner(UUID ownerUuid) {
        return database.findByOwner(ownerUuid);
    }

    public FarmPlot plotByOwnerName(String ownerName) {
        return database.findByOwnerName(ownerName);
    }

    public FarmPlot plotAt(Location location) {
        if (location == null || !isFarmWorld(location.getWorld())) {
            return null;
        }
        return plotAt(location.getBlockX(), location.getBlockZ());
    }

    public FarmPlot plotAt(int blockX, int blockZ) {
        FarmGrid.GridCoord coord = grid.gridAt(blockX, blockZ);
        if (coord == null) {
            return null;
        }
        return database.findByGrid(coord.x(), coord.z());
    }

    public FarmGrid.PlotBounds boundsOf(FarmPlot plot) {
        return grid.boundsOf(plot.gridX(), plot.gridZ());
    }

    public boolean isMember(FarmPlot plot, UUID playerUuid) {
        return plot != null && (plot.ownerUuid().equals(playerUuid) || database.isMember(plot.plotIndex(), playerUuid));
    }

    public Map<UUID, String> membersOf(FarmPlot plot) {
        return plot == null ? Map.of() : database.getMembers(plot.plotIndex());
    }

    /**
     * 判断玩家是否可在该位置使用农场工具 / 修改方块或交互实体。
     * 给后续自定义农场工具、作物种植、浇水壶等逻辑统一调用。
     */
    public boolean canEdit(Player player, Location location) {
        if (player == null || location == null) {
            return false;
        }
        if (player.hasPermission("mlc.op") && player.getGameMode() == GameMode.CREATIVE) {
            return true;
        }
        if (!isFarmWorld(location.getWorld())) {
            return true;
        }
        FarmPlot plot = plotAt(location.getBlockX(), location.getBlockZ());
        return plot != null && isMember(plot, player.getUniqueId());
    }

    public boolean canVisit(Player visitor, FarmPlot plot) {
        if (visitor == null || plot == null) {
            return false;
        }
        if (visitor.hasPermission("mlc.op") || isMember(plot, visitor.getUniqueId())) {
            return true;
        }
        return plot.allowVisit();
    }

    public Location spawnLocation(FarmPlot plot) {
        World target = farmWorld();
        if (target == null) {
            return null;
        }
        MlcWorldConfig.FarmConfig cfg = this.farmConfig;
        double x = grid.centerX(plot.gridX()) + cfg.spawnOffsetX();
        double y = cfg.baseY() + cfg.spawnOffsetY();
        double z = grid.centerZ(plot.gridZ()) + cfg.spawnOffsetZ();
        return new Location(target, x, y, z);
    }

    /**
     * 传送玩家回自己的农场（首次自动创建 128x128 地皮并在存在原理图时异步粘贴模板）。
     */
    public void teleportHome(Player player) {
        if (!farmConfig.enabled()) {
            player.sendMessage(Component.text("个人农场系统当前已关闭。", NamedTextColor.YELLOW));
            return;
        }
        World target = farmWorld();
        if (target == null) {
            player.sendMessage(Component.text("mlcworld 世界当前不可用。", NamedTextColor.RED));
            return;
        }

        UUID uuid = player.getUniqueId();
        String name = player.getName();
        boolean defaultVisit = farmConfig.defaultAllowVisit();

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            if (closed) {
                return;
            }
            FarmPlot plot;
            try {
                plot = database.getOrCreatePlot(uuid, name, defaultVisit);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.SEVERE, "[mlcworld-farm] 创建地皮失败: " + name, e);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        player.sendMessage(Component.text("分配农场失败，请稍后重试或联系管理员。", NamedTextColor.RED));
                    }
                });
                return;
            }

            if (!plot.templatePasted()) {
                pasteTemplateIfAvailable(target, plot, false, player);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> teleportPlayerToPlot(player, plot, true));
            }
        });
    }

    /**
     * 重新粘贴某块地皮的初始模板（管理员调试 {@code farm_template.schem} 用）。
     */
    public void repastePlot(CommandSender sender, FarmPlot plot) {
        World target = farmWorld();
        if (target == null) {
            sender.sendMessage(Component.text("mlcworld 世界当前不可用。", NamedTextColor.RED));
            return;
        }
        File schemFile = resolveTemplateFile();
        if (!schemFile.isFile()) {
            sender.sendMessage(Component.text("找不到模板文件：" + schemFile.getPath(), NamedTextColor.RED));
            return;
        }
        sender.sendMessage(Component.text("正在异步粘贴农场模板到 " + plot.ownerName() + " 的地皮……", NamedTextColor.YELLOW));
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> pasteTemplateIfAvailable(target, plot, true, sender));
    }

    private void pasteTemplateIfAvailable(World target, FarmPlot plot, boolean forceRepaste, CommandSender notifySender) {
        File schemFile = resolveTemplateFile();
        if (!schemFile.isFile()) {
            if (warnedMissingTemplate.compareAndSet(false, true)) {
                plugin.getLogger().warning("[mlcworld-farm] 未找到初始农场模板文件：" + schemFile.getAbsolutePath()
                        + "，当前将使用空白超平坦地皮。放入 .schem 文件后新地皮会自动粘贴，已有地皮可用 /farm repaste 补粘。");
            }
            if (!forceRepaste && notifySender instanceof Player player) {
                Bukkit.getScheduler().runTask(plugin, () -> teleportPlayerToPlot(player, plot, true));
            }
            return;
        }

        if (!pastingPlots.add(plot.plotIndex())) {
            Bukkit.getScheduler().runTask(plugin, () -> sendIfReachable(notifySender,
                    Component.text("该农场正在生成模板中，请稍候……", NamedTextColor.YELLOW)));
            return;
        }

        try {
            if (!forceRepaste) {
                Bukkit.getScheduler().runTask(plugin, () -> sendIfReachable(notifySender,
                        Component.text("正在为你初始化专属农场，请稍候……", NamedTextColor.AQUA)));
            }
            MlcWorldConfig.FarmConfig cfg = this.farmConfig;
            BlockVector3 origin = BlockVector3.at(
                    grid.centerX(plot.gridX()) + cfg.pasteOffsetX(),
                    cfg.baseY() + cfg.pasteOffsetY(),
                    grid.centerZ(plot.gridZ()) + cfg.pasteOffsetZ()
            );
            boolean pasted = FarmSchematicPaster.pasteIfPresent(target, schemFile, origin);
            if (pasted) {
                database.setTemplatePasted(plot.plotIndex(), true);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (forceRepaste) {
                    sendIfReachable(notifySender,
                            Component.text("已完成 " + plot.ownerName() + " 的农场模板粘贴。", NamedTextColor.GREEN));
                } else if (notifySender instanceof Player player) {
                    teleportPlayerToPlot(player, plot, true);
                }
            });
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "[mlcworld-farm] 粘贴农场模板失败: plot=" + plot.plotIndex(), e);
            Bukkit.getScheduler().runTask(plugin, () -> {
                sendIfReachable(notifySender,
                        Component.text("农场模板粘贴失败，已保留空白地面，请查看控制台。", NamedTextColor.RED));
                if (!forceRepaste && notifySender instanceof Player player) {
                    teleportPlayerToPlot(player, plot, true);
                }
            });
        } finally {
            pastingPlots.remove(plot.plotIndex());
        }
    }

    private void sendIfReachable(CommandSender sender, Component message) {
        if (sender instanceof Player player && !player.isOnline()) {
            return;
        }
        sender.sendMessage(message);
    }

    public boolean teleportToVisit(Player visitor, FarmPlot plot) {
        if (!canVisit(visitor, plot)) {
            visitor.sendMessage(Component.text(plot.ownerName() + " 的农场当前未开放参观。", NamedTextColor.RED));
            return false;
        }
        teleportPlayerToPlot(visitor, plot, false);
        return true;
    }

    private void teleportPlayerToPlot(Player player, FarmPlot plot, boolean isHome) {
        if (player == null || !player.isOnline()) {
            return;
        }
        Location spawn = spawnLocation(plot);
        if (spawn == null) {
            player.sendMessage(Component.text("mlcworld 世界当前不可用。", NamedTextColor.RED));
            return;
        }
        player.teleport(spawn);
        applyAdventureModeIfNeeded(player);
        if (isHome) {
            player.sendMessage(Component.text("已回到你的农场（#" + plot.plotIndex() + "）。", NamedTextColor.GREEN));
        } else {
            player.sendMessage(Component.text("已传送至 " + plot.ownerName() + " 的农场。", NamedTextColor.GREEN));
        }
    }

    public void applyAdventureModeIfNeeded(Player player) {
        if (!farmConfig.adventureMode()) {
            return;
        }
        GameMode current = player.getGameMode();
        if (current == GameMode.CREATIVE || current == GameMode.SPECTATOR || current == GameMode.ADVENTURE) {
            return;
        }
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (!pdc.has(prevGameModeKey, PersistentDataType.STRING)) {
            pdc.set(prevGameModeKey, PersistentDataType.STRING, current.name());
        }
        player.setGameMode(GameMode.ADVENTURE);
    }

    public void restoreGameModeIfNeeded(Player player) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        String saved = pdc.get(prevGameModeKey, PersistentDataType.STRING);
        if (saved == null) {
            return;
        }
        pdc.remove(prevGameModeKey);
        if (player.getGameMode() == GameMode.ADVENTURE) {
            GameMode restore;
            try {
                restore = GameMode.valueOf(saved);
            } catch (IllegalArgumentException e) {
                restore = GameMode.SURVIVAL;
            }
            player.setGameMode(restore);
        }
    }

    public File resolveTemplateFile() {
        String path = farmConfig.templateSchematic();
        if (path == null || path.isBlank()) {
            path = MlcWorldConfig.FarmConfig.DEFAULT_TEMPLATE;
        }
        return new File(plugin.getDataFolder(), path);
    }
}
