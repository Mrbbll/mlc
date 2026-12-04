package com.mlc.mlc.mlcmain.items.itemfunc.superhopper;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.items.itemfunc.superhopper.SuperHopperData.BlockPos;
import com.mlc.mlc.mlcmain.items.itemfunc.superhopper.SuperHopperData.Entry;
import com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems;
import com.mlc.mlcdomain.api.DomainProtection;
import com.mlc.mlcdomain.dataManager.Databasemanager;
import com.mlc.mlcdomain.dataManager.DomainData;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.Hopper;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 超级漏斗核心管理器：基于事件 + 区块覆盖索引，并定时输出自身库存。
 */
public final class SuperHopperManager implements Listener {

    private static final long SWEEP_COOLDOWN_MS = 3000L;
    private static final long PERIODIC_SWEEP_TICKS = 40L;
    private static final int MAX_CHAIN_HOPS = 64;
    private static final int MAX_PULL_SLOTS_PER_TICK = 54;
    private static final BlockFace[] FEEDER_OFFSETS = {
            BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };
    private static final int RANGE_PREVIEW_TICKS = 60;
    private static final int RANGE_PREVIEW_INTERVAL_TICKS = 5;
    private static final Particle.DustOptions RANGE_BORDER_DUST =
            new Particle.DustOptions(Color.fromRGB(0x6E, 0xE7, 0xFF), 1.4f);
    private static final Particle.DustOptions RANGE_MID_BORDER_DUST =
            new Particle.DustOptions(Color.fromRGB(0xFF, 0xD1, 0x66), 1.6f);
    private static final Transformation EYE_TRANSFORMATION = new Transformation(
            new Vector3f(0f, 0f, 0f),
            new AxisAngle4f(0f, 0f, 0f, 1f),
            new Vector3f(0.38f, 0.38f, 0.38f),
            new AxisAngle4f(0f, 0f, 0f, 1f)
    );

    private final Map<BlockPos, Entry> byPos = new HashMap<>();
    private final Map<UUID, Map<Long, List<Entry>>> byWorldAndCoveredChunk = new HashMap<>();
    private final Map<UUID, Map<Long, Integer>> ownedCountByChunk = new HashMap<>();
    private final Map<BlockPos, ItemDisplay> eyeDisplays = new HashMap<>();
    private final Map<UUID, BukkitTask> rangePreviewTasks = new HashMap<>();
    private final SuperHopperMenu menu = new SuperHopperMenu(this);
    private int packedCount;
    private BukkitTask periodicSweepTask;
    private final Map<BlockPos, PendingTransfer> pendingTransfers = new HashMap<>();
    private record PendingTransfer(BukkitTask task, boolean retry) {}

    private enum TransferResult {
        DONE,
        CONTINUE,
        RETRY_LATER
    }

    enum PackOutputStatus {
        VALID,
        MISSING,
        UNLOADED
    }

    private record Candidate(Entry entry, boolean voidAction, int priority, double distSq) {
    }

    public SuperHopperMenu menu() {
        return menu;
    }

    public Entry getEntry(BlockPos pos) {
        return byPos.get(pos);
    }

    public void init() {
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                scanChunk(chunk);
            }
        }
        if (periodicSweepTask != null) {
            periodicSweepTask.cancel();
        }
        if (Mlc.instance != null && Mlc.instance.isEnabled()) {
            periodicSweepTask = Bukkit.getScheduler().runTaskTimer(
                    Mlc.instance, this::periodicSweep, PERIODIC_SWEEP_TICKS, PERIODIC_SWEEP_TICKS);
        }
    }

    public void shutdown() {
        if (periodicSweepTask != null) {
            periodicSweepTask.cancel();
            periodicSweepTask = null;
        }
        for (PendingTransfer pending : pendingTransfers.values()) pending.task().cancel();
        pendingTransfers.clear();
        for (BukkitTask task : rangePreviewTasks.values()) {
            task.cancel();
        }
        rangePreviewTasks.clear();
        for (ItemDisplay display : eyeDisplays.values()) {
            if (display != null && display.isValid()) {
                display.remove();
            }
        }
        eyeDisplays.clear();
        for (Entry entry : byPos.values()) {
            flushBufferIfDirty(entry);
        }
        menu.closeAll();
        byPos.clear();
        byWorldAndCoveredChunk.clear();
        ownedCountByChunk.clear();
        packedCount = 0;
    }

    public void showRangeBorder(Player player, Entry entry) {
        if (player == null || entry == null || Mlc.instance == null || !Mlc.instance.isEnabled()) return;
        UUID playerUid = player.getUniqueId();
        BukkitTask prev = rangePreviewTasks.remove(playerUid);
        if (prev != null) {
            prev.cancel();
        }

        BlockPos pos = entry.pos;
        int totalRuns = RANGE_PREVIEW_TICKS / RANGE_PREVIEW_INTERVAL_TICKS;
        int[] remainingRuns = {totalRuns};

        BukkitTask task = Bukkit.getScheduler().runTaskTimer(Mlc.instance, () -> {
            if (!player.isOnline() || !player.getWorld().getUID().equals(pos.worldUid())) {
                cancelRangePreview(playerUid);
                return;
            }
            Entry current = byPos.get(pos);
            if (current == null) {
                cancelRangePreview(playerUid);
                return;
            }
            spawnRangeBorderParticles(player, current);
            if (--remainingRuns[0] <= 0) {
                cancelRangePreview(playerUid);
            }
        }, 0L, RANGE_PREVIEW_INTERVAL_TICKS);
        rangePreviewTasks.put(playerUid, task);
    }

    private void cancelRangePreview(UUID playerUid) {
        BukkitTask task = rangePreviewTasks.remove(playerUid);
        if (task != null) {
            task.cancel();
        }
    }

    private void spawnRangeBorderParticles(Player player, Entry entry) {
        World world = player.getWorld();
        int cx = entry.centerX();
        int cy = entry.centerY();
        int cz = entry.centerZ();
        int r = entry.radius;
        double minX = cx - r;
        double maxX = cx + r + 1.0;
        double minY = Math.max(world.getMinHeight(), cy - r);
        double maxY = Math.min(world.getMaxHeight(), cy + r + 1.0);
        double midY = cy + 0.5;
        double minZ = cz - r;
        double maxZ = cz + r + 1.0;

        double hStep = 0.75;
        double vStep = 1.0;

        // X 方向水平棱（底面、漏斗同高度中框、顶面）
        for (double x = minX; x <= maxX; x += hStep) {
            spawnBorderPoint(world, player, x, minY, minZ, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, x, minY, maxZ, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, x, midY, minZ, RANGE_MID_BORDER_DUST);
            spawnBorderPoint(world, player, x, midY, maxZ, RANGE_MID_BORDER_DUST);
            spawnBorderPoint(world, player, x, maxY, minZ, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, x, maxY, maxZ, RANGE_BORDER_DUST);
        }
        // Z 方向水平棱（底面、漏斗同高度中框、顶面）
        for (double z = minZ; z <= maxZ; z += hStep) {
            spawnBorderPoint(world, player, minX, minY, z, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, maxX, minY, z, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, minX, midY, z, RANGE_MID_BORDER_DUST);
            spawnBorderPoint(world, player, maxX, midY, z, RANGE_MID_BORDER_DUST);
            spawnBorderPoint(world, player, minX, maxY, z, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, maxX, maxY, z, RANGE_BORDER_DUST);
        }
        // Y 方向 4 条垂直棱
        for (double y = minY; y <= maxY; y += vStep) {
            spawnBorderPoint(world, player, minX, y, minZ, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, maxX, y, minZ, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, minX, y, maxZ, RANGE_BORDER_DUST);
            spawnBorderPoint(world, player, maxX, y, maxZ, RANGE_BORDER_DUST);
        }
    }

    private static void spawnBorderPoint(World world, Player player, double x, double y, double z, Particle.DustOptions dust) {
        Particle.DUST.builder()
                .location(world, x, y, z)
                .receivers(player)
                .count(1)
                .data(dust)
                .force(true)
                .spawn();
    }

    public void saveAndUpdate(Entry entry, boolean boundsChanged) {
        entry.clearCooldowns();
        if (boundsChanged) {
            unregisterCoveredChunks(entry);
            registerCoveredChunks(entry);
        }
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world != null && world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) {
            Block block = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
            if (block.getType() == Material.HOPPER && block.getState(false) instanceof Hopper hopper) {
                SuperHopperData.writeTo(hopper, entry);
            }
        }
        menu.refreshViewers(entry.pos);
    }

    public String describeTargetContainer(Entry entry) {
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) {
            return "未加载";
        }
        Block block = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
        if (block.getType() != Material.HOPPER) return "漏斗不存在";
        if (!(block.getBlockData() instanceof org.bukkit.block.data.type.Hopper hopperData)) return "未知方向";
        BlockFace facing = hopperData.getFacing();
        entry.facing = facing;
        Block target = block.getRelative(facing);
        if (!world.isChunkLoaded(target.getX() >> 4, target.getZ() >> 4)) return "目标区块未加载";
        Entry targetEntry = findLoadedEntryAt(world, target);
        if (targetEntry != null) {
            if (entry.shulkerPackMode && targetEntry.shulkerPackMode) {
                return "超级漏斗 · 打包节点 (无法再装入满盒)";
            }
            return (targetEntry.shulkerPackMode ? "超级漏斗 · 打包节点" : "超级漏斗 · 联动节点")
                    + " (" + facingName(facing) + ")";
        }
        BlockState state = target.getState(false);
        if (isSupportedTargetContainer(state)) {
            if (entry.shulkerPackMode && state instanceof ShulkerBox) {
                return target.getType().name() + " (潜影盒无法再装入满盒)";
            }
            return target.getType().name() + " (" + facingName(facing) + ")";
        }
        return entry.shulkerPackMode
                ? "无目标容器（打包模式需指向箱子/木桶）"
                : "无通用容器（将直接存入漏斗自身）";
    }

    public int countEmptyShulkerBoxes(Entry entry) {
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) {
            return 0;
        }
        Block block = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
        if (block.getType() == Material.HOPPER && block.getState(false) instanceof Hopper hopper) {
            return SuperHopperData.countEmptyShulkerBoxes(hopper.getInventory());
        }
        return 0;
    }

    public void toggleShulkerPackMode(Player player, Entry entry) {
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) {
            player.sendMessage(miniMessage.deserialize("<!i><#ff8a80>漏斗所在区块未加载。"));
            return;
        }
        Block block = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
        if (block.getType() != Material.HOPPER || !(block.getState(false) instanceof Hopper hopper)) {
            player.sendMessage(miniMessage.deserialize("<!i><#ff8a80>超级漏斗方块不存在。"));
            return;
        }

        if (entry.shulkerPackMode) {
            entry.shulkerPackMode = false;
            packedCount = Math.max(0, packedCount - 1);
            applyHopperLock(block, false);
            scheduleTransfer(entry, false);
            notifyUpstreamFeeders(world, block, true);
            saveAndUpdate(entry, false);
            player.sendMessage(miniMessage.deserialize("<!i><#ffd166>已关闭潜影盒打包模式。"));
            if (!entry.packBuffer.isEmpty()) {
                player.sendMessage(miniMessage.deserialize("<!i><#aab8b0>提示：漏斗内仍有未满盒缓存物品，可点击「提取未满盒缓存」取出。"));
            }
            return;
        }

        entry.shulkerPackMode = true;
        packedCount++;
        applyHopperLock(block, false);
        scheduleTransfer(entry, false);
        notifyUpstreamFeeders(world, block, true);
        saveAndUpdate(entry, false);
        player.sendMessage(miniMessage.deserialize("<!i><#c77dff>已开启潜影盒打包模式 <#aab8b0>· 空潜影盒将保留在漏斗内。"));
    }

    public void extractPackBuffer(Player player, Entry entry) {
        if (entry.packBuffer.isEmpty()) {
            player.sendMessage(miniMessage.deserialize("<!i><#aab8b0>当前没有可提取的未满盒缓存。"));
            return;
        }
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) {
            return;
        }
        Block hopperBlock = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
        Inventory targetInv = resolveTargetInventory(entry, world, hopperBlock, false);

        int extractedTotal = 0;
        Iterator<Map.Entry<Material, Integer>> it = entry.packBuffer.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Material, Integer> bufEntry = it.next();
            Material mat = bufEntry.getKey();
            int remaining = bufEntry.getValue();
            int maxStack = mat.getMaxStackSize();

            while (remaining > 0) {
                int batchSize = Math.min(remaining, maxStack);
                ItemStack stack = new ItemStack(mat, batchSize);
                int leftoverAmount = batchSize;

                if (targetInv != null) {
                    Map<Integer, ItemStack> left = targetInv.addItem(stack);
                    notifyInventoryUpdated(targetInv, false);
                    leftoverAmount = left.isEmpty() ? 0 : left.get(0).getAmount();
                    extractedTotal += (batchSize - leftoverAmount);
                }

                if (leftoverAmount > 0) {
                    ItemStack toPlayer = new ItemStack(mat, leftoverAmount);
                    Map<Integer, ItemStack> left = player.getInventory().addItem(toPlayer);
                    int playerLeft = left.isEmpty() ? 0 : left.get(0).getAmount();
                    extractedTotal += (leftoverAmount - playerLeft);
                    leftoverAmount = playerLeft;
                }

                if (leftoverAmount == batchSize) {
                    break;
                }
                remaining -= (batchSize - leftoverAmount);
            }

            if (remaining <= 0) {
                it.remove();
            } else {
                bufEntry.setValue(remaining);
            }
        }

        if (extractedTotal > 0) {
            saveAndUpdate(entry, false);
            player.sendMessage(miniMessage.deserialize("<!i><#b8ffde>已提取 <#ffd166>" + extractedTotal + " <#b8ffde>个缓存物品。"));
        } else {
            player.sendMessage(miniMessage.deserialize("<!i><#ff8a80>目标容器与你的背包均已满，无法提取缓存。"));
        }
    }

    public void sweepOnce(Player player, Entry entry) {
        if (!entry.enabled) {
            player.sendMessage(miniMessage.deserialize("<!i><#ffd166>当前吸收状态已暂停，请先开启吸收后再清扫。"));
            return;
        }
        long now = System.currentTimeMillis();
        if (now - entry.lastSweepMillis < SWEEP_COOLDOWN_MS) {
            long waitSec = Math.max(1L, (SWEEP_COOLDOWN_MS - (now - entry.lastSweepMillis) + 999L) / 1000L);
            player.sendMessage(miniMessage.deserialize("<!i><#ffd166>请等待 " + waitSec + " 秒后再清扫。"));
            return;
        }
        entry.lastSweepMillis = now;
        int collectedStacks = sweepNow(entry);
        player.sendMessage(miniMessage.deserialize("<!i><#b8ffde>清扫完成，处理了 <#ffd166>" + collectedStacks + " <#b8ffde>堆掉落物。"));
        menu.refreshViewers(entry.pos);
    }

    static int adjustOffset(int current, int delta, int maxOffset) {
        return Math.max(-maxOffset, Math.min(maxOffset, current + delta));
    }

    static int nextOption(int current, int[] options) {
        for (int i = 0; i < options.length; i++) {
            if (options[i] == current) {
                return options[(i + 1) % options.length];
            }
        }
        return options[0];
    }

    public int sweepNow(Entry entry) {
        if (!entry.enabled) return 0;
        entry.clearCooldowns();
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null) return 0;
        long now = System.currentTimeMillis();
        Location center = new Location(world, entry.centerX() + 0.5, entry.centerY() + 0.5, entry.centerZ() + 0.5);
        double extent = entry.radius + 0.5;
        int collectedStacks = 0;
        for (Entity entity : world.getNearbyEntities(center, extent, extent, extent,
                e -> e instanceof Item)) {
            Item item = (Item) entity;
            if (!item.isValid() || item.isDead()) continue;
            if (tryCollectSingle(entry, item, now)) {
                collectedStacks++;
            }
        }
        return collectedStacks;
    }

    private void periodicSweep() {
        if (byWorldAndCoveredChunk.isEmpty()) return;
        for (UUID worldUid : new ArrayList<>(byWorldAndCoveredChunk.keySet())) {
            boolean hasEnabled = false;
            for (Entry entry : byPos.values()) {
                if (entry.enabled && entry.pos.worldUid().equals(worldUid)) {
                    hasEnabled = true;
                    break;
                }
            }
            if (!hasEnabled) continue;
            World world = Bukkit.getWorld(worldUid);
            if (world == null) continue;
            for (Item item : world.getEntitiesByClass(Item.class)) {
                if (!item.isValid() || item.isDead()) continue;
                if (collectItem(item)) {
                    item.remove();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        scanChunk(event.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        UUID worldUid = event.getWorld().getUID();
        long ownKey = SuperHopperData.chunkKey(event.getChunk().getX(), event.getChunk().getZ());
        Map<Long, List<Entry>> chunkMap = byWorldAndCoveredChunk.get(worldUid);
        if (chunkMap == null) return;
        List<Entry> list = chunkMap.get(ownKey);
        if (list == null || list.isEmpty()) return;

        List<Entry> toRemove = null;
        for (Entry entry : list) {
            if (entry.pos.ownChunkKey() == ownKey) {
                if (toRemove == null) toRemove = new ArrayList<>(4);
                toRemove.add(entry);
            }
        }
        if (toRemove != null) {
            for (Entry entry : toRemove) {
                flushBufferIfDirty(entry);
                unregister(entry);
                menu.closeViewers(entry.pos);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack hand = event.getItemInHand();
        Block block = event.getBlockPlaced();
        if (!SuperHopperData.isSuperHopperItem(hand)) {
            if (!byPos.isEmpty() && block.getState(false) instanceof Container) {
                notifyBlockUpdated(block, true);
            }
            return;
        }

        if (block.getType() != Material.HOPPER) return;

        Player player = event.getPlayer();
        UUID worldUid = block.getWorld().getUID();
        long ownChunkKey = SuperHopperData.chunkKey(block.getX() >> 4, block.getZ() >> 4);
        int currentCount = ownedCountByChunk
                .getOrDefault(worldUid, Map.of())
                .getOrDefault(ownChunkKey, 0);

        if (currentCount >= SuperHopperData.MAX_PER_CHUNK && !player.hasPermission("mlc.op")) {
            event.setCancelled(true);
            player.sendMessage(miniMessage.deserialize("<!i><#ff8a80>每个区块最多放置 " + SuperHopperData.MAX_PER_CHUNK + " 个超级漏斗。"));
            return;
        }

        BlockPos pos = new BlockPos(worldUid, block.getX(), block.getY(), block.getZ());
        Entry entry = SuperHopperData.createDefault(pos, block.getWorld().getName(), player.getUniqueId());
        if (block.getBlockData() instanceof org.bukkit.block.data.type.Hopper hopperData) {
            entry.facing = hopperData.getFacing();
        }
        if (block.getState(false) instanceof Hopper hopper) {
            SuperHopperData.writeTo(hopper, entry);
        }
        register(entry);
        notifyUpstreamFeeders(block.getWorld(), block, true);
        player.sendMessage(miniMessage.deserialize("<!i><#b8ffde>已放置超级漏斗 <#aab8b0>· 潜行 + 右键可打开过滤与范围设置。"));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (block.getType() != Material.HOPPER) return;

        Entry entry = findOrLoadAt(block);
        if (entry == null) return;

        unregister(entry);
        menu.closeViewers(entry.pos);

        if (!event.isDropItems() || event.getPlayer().getGameMode() == GameMode.CREATIVE) {
            if (block.getState(false) instanceof Hopper hopper) {
                hopper.getInventory().clear();
            }
            return;
        }

        event.setDropItems(false);
        dropContentsAndSelf(block, entry);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        handleExplosion(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        handleExplosion(event.blockList());
    }

    private void handleExplosion(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block block = it.next();
            if (block.getType() != Material.HOPPER) continue;
            Entry entry = findOrLoadAt(block);
            if (entry == null) continue;

            it.remove();
            unregister(entry);
            menu.closeViewers(entry.pos);
            dropContentsAndSelf(block, entry);
            block.setType(Material.AIR);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPhysics(BlockPhysicsEvent event) {
        if (byPos.isEmpty()) return;
        Block block = event.getBlock();
        if (block.getType() != Material.HOPPER) return;
        Entry entry = byPos.get(new BlockPos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()));
        if (entry == null) return;
        if (!isRedstonePowered(block)) {
            scheduleTransfer(entry, false);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryPickupItem(InventoryPickupItemEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Hopper hopper)) return;
        Block block = hopper.getBlock();
        Entry entry = byPos.get(new BlockPos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()));
        if (entry == null) return;
        event.setCancelled(true);
        if (isHopperLocked(block)) return;
        collectSingleItem(entry, event.getItem(), System.currentTimeMillis(), false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryMove(InventoryMoveItemEvent event) {
        if (isPackedInventory(event.getSource())) {
            event.setCancelled(true);
            return;
        }
        if (isPackedInventory(event.getDestination()) && !acceptsPackInput(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterInventoryMove(InventoryMoveItemEvent event) {
        notifyInventoryUpdated(event.getSource(), true);
        notifyInventoryUpdated(event.getDestination(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterInventoryClick(InventoryClickEvent event) {
        notifyInventoryUpdated(event.getView().getTopInventory(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterInventoryDrag(InventoryDragEvent event) {
        notifyInventoryUpdated(event.getView().getTopInventory(), true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterInventoryPickup(InventoryPickupItemEvent event) {
        notifyInventoryUpdated(event.getInventory(), false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPackedInventoryClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isPackedInventory(top)) return;
        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) return;
        ItemStack incoming = null;
        if (event.getRawSlot() >= 0 && event.getRawSlot() < top.getSize()) {
            incoming = switch (event.getAction()) {
                case HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> event.getWhoClicked() instanceof Player player
                    ? (event.getHotbarButton() >= 0 ? player.getInventory().getItem(event.getHotbarButton())
                        : player.getInventory().getItemInOffHand()) : null;
                case SWAP_WITH_CURSOR, PLACE_ALL, PLACE_ONE, PLACE_SOME -> event.getCursor();
                default -> null;
            };
        } else if (event.isShiftClick()) incoming = event.getCurrentItem();
        if (incoming != null && !incoming.getType().isAir() && !acceptsPackInput(incoming)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPackedInventoryDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!isPackedInventory(top) || acceptsPackInput(event.getOldCursor())) return;
        if (event.getRawSlots().stream().anyMatch(slot -> slot < top.getSize())) event.setCancelled(true);
    }

    private boolean isPackedInventory(Inventory inventory) {
        if (packedCount == 0 || !(inventory.getHolder(false) instanceof Hopper hopper)) return false;
        Entry entry = byPos.get(new BlockPos(hopper.getWorld().getUID(), hopper.getX(), hopper.getY(), hopper.getZ()));
        return entry != null && entry.shulkerPackMode;
    }

    private static boolean acceptsPackInput(ItemStack item) {
        return SuperHopperData.isVanillaEmptyShulkerBox(item) || SuperHopperData.isPlainStackable(item);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        if (!player.isSneaking()) return;

        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.HOPPER) return;

        Entry entry = findOrLoadAt(block);
        if (entry == null) return;

        event.setCancelled(true);
        if (!player.hasPermission("mlc.op") && !DomainProtection.canBreak(player, block)) {
            player.sendMessage(miniMessage.deserialize("<!i><#ff8a80>你没有权限配置该领地内的超级漏斗。"));
            return;
        }
        menu.open(player, entry);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (byWorldAndCoveredChunk.isEmpty()) return;
        Item item = event.getEntity();
        if (item.getThrower() != null) {
            // 玩家丢弃的物品（例如在箱子界面按 Ctrl+Q 丢弃）不能在 ItemSpawnEvent 中同步写回容器，
            // 否则当超级漏斗指向玩家正打开的容器时，会与 AbstractContainerMenu.doClick 形成无限循环。
            if (hasCoveringHopper(item) && Mlc.instance != null && Mlc.instance.isEnabled()) {
                Bukkit.getScheduler().runTask(Mlc.instance, () -> {
                    if (!item.isValid() || item.isDead()) return;
                    if (collectItem(item)) {
                        item.remove();
                    }
                });
            }
            return;
        }
        if (collectItem(item)) {
            event.setCancelled(true);
        }
    }

    private boolean hasCoveringHopper(Item itemEntity) {
        Map<Long, List<Entry>> worldMap = byWorldAndCoveredChunk.get(itemEntity.getWorld().getUID());
        if (worldMap == null) return false;
        int ix = Location.locToBlock(itemEntity.getX());
        int iz = Location.locToBlock(itemEntity.getZ());
        List<Entry> chunkEntries = worldMap.get(SuperHopperData.chunkKey(ix >> 4, iz >> 4));
        return chunkEntries != null && !chunkEntries.isEmpty();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemMerge(ItemMergeEvent event) {
        if (byWorldAndCoveredChunk.isEmpty()) return;
        // 只吸收即将被合并消失的源掉落物，避免与 target 合并产生双份物品。
        if (collectItem(event.getEntity())) {
            event.setCancelled(true);
            event.getEntity().remove();
        }
    }

    private void scanChunk(Chunk chunk) {
        for (BlockState state : chunk.getTileEntities(false)) {
            if (state instanceof Hopper hopper) {
                Entry entry = SuperHopperData.readFrom(hopper);
                if (entry != null) {
                    register(entry);
                    if (entry.shulkerPackMode) applyHopperLock(hopper.getBlock(), false);
                }
            }
        }
    }

    private Entry findOrLoadAt(Block block) {
        BlockPos pos = new BlockPos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        Entry cached = byPos.get(pos);
        if (cached != null) return cached;
        if (block.getState(false) instanceof Hopper hopper) {
            Entry loaded = SuperHopperData.readFrom(hopper);
            if (loaded != null) {
                register(loaded);
                if (loaded.shulkerPackMode) applyHopperLock(block, false);
                return loaded;
            }
        }
        return null;
    }

    private void dropContentsAndSelf(Block block, Entry entry) {
        Location dropLoc = block.getLocation().add(0.5, 0.5, 0.5);
        World world = block.getWorld();
        if (block.getState(false) instanceof Hopper hopper) {
            Inventory inv = hopper.getInventory();
            for (ItemStack content : inv.getContents()) {
                if (content != null && !content.getType().isAir()) {
                    world.dropItemNaturally(dropLoc, content.clone());
                }
            }
            inv.clear();
        }
        if (entry != null && !entry.packBuffer.isEmpty()) {
            for (var bufEntry : entry.packBuffer.entrySet()) {
                Material mat = bufEntry.getKey();
                int count = bufEntry.getValue();
                int maxStack = mat.getMaxStackSize();
                while (count > 0) {
                    int batch = Math.min(count, maxStack);
                    world.dropItemNaturally(dropLoc, new ItemStack(mat, batch));
                    count -= batch;
                }
            }
            entry.packBuffer.clear();
            entry.bufferDirty = false;
        }
        if (Mlcitems.superHopper != null) {
            world.dropItemNaturally(dropLoc, Mlcitems.superHopper.clone());
        }
    }

    private void register(Entry entry) {
        Entry old = byPos.put(entry.pos, entry);
        if (old != null) {
            if (old.shulkerPackMode) packedCount = Math.max(0, packedCount - 1);
            unregisterCoveredChunks(old);
        } else {
            ownedCountByChunk
                    .computeIfAbsent(entry.pos.worldUid(), k -> new HashMap<>())
                    .merge(entry.pos.ownChunkKey(), 1, Integer::sum);
        }
        if (entry.shulkerPackMode) packedCount++;
        registerCoveredChunks(entry);
        ensureEyeDisplay(entry);
        scheduleTransfer(entry, false);
    }

    private void unregister(Entry entry) {
        Entry removed = byPos.remove(entry.pos);
        if (removed == null) return;
        PendingTransfer pending = pendingTransfers.remove(entry.pos);
        if (pending != null) pending.task().cancel();
        if (removed.shulkerPackMode) packedCount = Math.max(0, packedCount - 1);
        removeEyeDisplay(removed.pos);
        unregisterCoveredChunks(removed);

        Map<Long, Integer> counts = ownedCountByChunk.get(removed.pos.worldUid());
        if (counts != null) {
            long ownKey = removed.pos.ownChunkKey();
            Integer cur = counts.get(ownKey);
            if (cur != null) {
                if (cur <= 1) counts.remove(ownKey);
                else counts.put(ownKey, cur - 1);
            }
            if (counts.isEmpty()) ownedCountByChunk.remove(removed.pos.worldUid());
        }
    }

    private void ensureEyeDisplay(Entry entry) {
        ItemDisplay existing = eyeDisplays.get(entry.pos);
        if (existing != null && existing.isValid()) return;

        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) return;

        Location loc = new Location(world, entry.pos.x() + 0.5, entry.pos.y() + 0.88, entry.pos.z() + 0.5);
        ItemDisplay display = world.spawn(loc, ItemDisplay.class, entity -> {
            entity.setItemStack(ItemStack.of(Material.ENDER_EYE));
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setTransformation(EYE_TRANSFORMATION);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setShadowRadius(0f);
            entity.setShadowStrength(0f);
            entity.setViewRange(0.5f);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
        });
        eyeDisplays.put(entry.pos, display);
    }

    private void removeEyeDisplay(BlockPos pos) {
        ItemDisplay display = eyeDisplays.remove(pos);
        if (display != null && display.isValid()) {
            display.remove();
        }
    }

    private void registerCoveredChunks(Entry entry) {
        int centerX = entry.centerX();
        int centerZ = entry.centerZ();
        int minCx = (centerX - entry.radius) >> 4;
        int maxCx = (centerX + entry.radius) >> 4;
        int minCz = (centerZ - entry.radius) >> 4;
        int maxCz = (centerZ + entry.radius) >> 4;
        long[] keys = new long[(maxCx - minCx + 1) * (maxCz - minCz + 1)];
        int idx = 0;

        Map<Long, List<Entry>> worldMap = byWorldAndCoveredChunk.computeIfAbsent(entry.pos.worldUid(), k -> new HashMap<>());
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                long key = SuperHopperData.chunkKey(cx, cz);
                keys[idx++] = key;
                worldMap.computeIfAbsent(key, k -> new ArrayList<>(2)).add(entry);
            }
        }
        entry.registeredChunks = keys;
    }

    private void unregisterCoveredChunks(Entry entry) {
        Map<Long, List<Entry>> worldMap = byWorldAndCoveredChunk.get(entry.pos.worldUid());
        if (worldMap == null) return;
        for (long key : entry.registeredChunks) {
            List<Entry> list = worldMap.get(key);
            if (list != null) {
                list.remove(entry);
                if (list.isEmpty()) worldMap.remove(key);
            }
        }
        entry.registeredChunks = new long[0];
        if (worldMap.isEmpty()) byWorldAndCoveredChunk.remove(entry.pos.worldUid());
    }

    private boolean collectItem(Item itemEntity) {
        World world = itemEntity.getWorld();
        Map<Long, List<Entry>> worldMap = byWorldAndCoveredChunk.get(world.getUID());
        if (worldMap == null) return false;

        double ex = itemEntity.getX();
        double ey = itemEntity.getY();
        double ez = itemEntity.getZ();
        int ix = Location.locToBlock(ex);
        int iy = Location.locToBlock(ey);
        int iz = Location.locToBlock(ez);
        List<Entry> chunkEntries = worldMap.get(SuperHopperData.chunkKey(ix >> 4, iz >> 4));
        if (chunkEntries == null || chunkEntries.isEmpty()) return false;

        boolean hasThrower = itemEntity.getThrower() != null;
        ItemStack stack = null;
        Material material = null;
        long now = 0L;
        boolean domainChecked = false;
        UUID itemDomainOwner = null;

        Candidate singleCandidate = null;
        List<Candidate> candidates = null;
        for (int i = 0; i < chunkEntries.size(); i++) {
            Entry entry = chunkEntries.get(i);
            if (!entry.enabled) continue;
            if (!entry.contains(ix, iy, iz)) continue;
            if (entry.ignorePlayerDrop && hasThrower) continue;

            if (!domainChecked) {
                domainChecked = true;
                DomainData itemDomain = Databasemanager.getDomainAt(world.getName(), ix >> 4, iz >> 4);
                itemDomainOwner = (itemDomain != null && itemDomain.getLevel() > 0) ? itemDomain.getPlayerUuid() : null;
            }
            if (!canCollectInDomain(entry, itemDomainOwner)) continue;

            if (stack == null) {
                stack = itemEntity.getItemStack();
                material = stack.getType();
                if (material.isAir() || stack.getAmount() <= 0) return false;
                now = System.currentTimeMillis();
            }

            Candidate candidate = evaluateFilter(entry, material, ex, ey, ez, now);
            if (candidate != null) {
                if (!candidate.voidAction() && entry.shulkerPackMode && !acceptsPackInput(stack)) continue;
                if (candidates != null) {
                    candidates.add(candidate);
                } else if (singleCandidate == null) {
                    singleCandidate = candidate;
                } else {
                    candidates = new ArrayList<>(4);
                    candidates.add(singleCandidate);
                    candidates.add(candidate);
                    singleCandidate = null;
                }
            }
        }
        if (singleCandidate == null && candidates == null) return false;

        if (singleCandidate != null) {
            if (singleCandidate.voidAction()) return true;
            Entry entry = singleCandidate.entry();
            int originalAmount = stack.getAmount();
            ItemStack remaining = insertIntoSuperHopper(entry, stack, false, now);
            if (remaining == null || remaining.getAmount() <= 0) return true;
            if (remaining.getAmount() == originalAmount) {
                entry.markFull(material, now);
            }
            if (canVoidOverflow(entry, material)) return true;
            if (remaining.getAmount() < originalAmount) {
                itemEntity.setItemStack(remaining);
            }
            return false;
        }

        candidates.sort((a, b) -> {
            int cmp = Integer.compare(a.priority(), b.priority());
            return cmp != 0 ? cmp : Double.compare(a.distSq(), b.distSq());
        });

        ItemStack remaining = stack;
        boolean canMutate = false;
        int originalAmount = stack.getAmount();
        boolean fullyHandled = false;

        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            if (candidate.voidAction()) {
                fullyHandled = true;
                break;
            }
            Entry entry = candidate.entry();
            int before = remaining.getAmount();
            ItemStack next = insertIntoSuperHopper(entry, remaining, canMutate, now);
            if (next != remaining) {
                remaining = next;
                canMutate = true;
            }
            if (remaining == null || remaining.getAmount() <= 0) {
                fullyHandled = true;
                break;
            }
            if (remaining.getAmount() == before) {
                entry.markFull(material, now);
            }
            if (canVoidOverflow(entry, material)) {
                fullyHandled = true;
                break;
            }
        }

        if (fullyHandled) return true;

        if (remaining != null && remaining.getAmount() < originalAmount) {
            itemEntity.setItemStack(remaining);
        }
        return false;
    }

    private boolean tryCollectSingle(Entry entry, Item itemEntity, long now) {
        return collectSingleItem(entry, itemEntity, now, true);
    }

    private boolean collectSingleItem(Entry entry, Item itemEntity, long now, boolean requireEnabledAndRange) {
        if (requireEnabledAndRange && !entry.enabled) return false;
        ItemStack stack = itemEntity.getItemStack();
        Material material = stack.getType();
        if (material.isAir() || stack.getAmount() <= 0) return false;

        double ex = itemEntity.getX();
        double ey = itemEntity.getY();
        double ez = itemEntity.getZ();
        int ix = Location.locToBlock(ex);
        int iy = Location.locToBlock(ey);
        int iz = Location.locToBlock(ez);
        if (requireEnabledAndRange && !entry.contains(ix, iy, iz)) return false;
        if (requireEnabledAndRange && entry.ignorePlayerDrop && itemEntity.getThrower() != null) return false;

        World world = itemEntity.getWorld();
        DomainData itemDomain = Databasemanager.getDomainAt(world.getName(), ix >> 4, iz >> 4);
        UUID itemDomainOwner = (itemDomain != null && itemDomain.getLevel() > 0) ? itemDomain.getPlayerUuid() : null;
        if (!canCollectInDomain(entry, itemDomainOwner)) return false;

        Candidate candidate = evaluateFilter(entry, material, ex, ey, ez, now);
        if (candidate == null) return false;
        if (candidate.voidAction()) {
            itemEntity.remove();
            return true;
        }
        if (entry.shulkerPackMode && !acceptsPackInput(stack)) return false;

        int before = stack.getAmount();
        ItemStack remaining = insertIntoSuperHopper(entry, stack, false, now);
        if (remaining != null && remaining.getAmount() == before) {
            entry.markFull(material, now);
        }
        if (remaining == null || remaining.getAmount() <= 0 || canVoidOverflow(entry, material)) {
            itemEntity.remove();
            return true;
        }
        if (remaining.getAmount() < before) {
            itemEntity.setItemStack(remaining);
            return true;
        }
        return false;
    }

    private static boolean canCollectInDomain(Entry entry, UUID itemDomainOwner) {
        if (itemDomainOwner == null) return true;
        if (itemDomainOwner.equals(entry.ownerUuid)) return true;
        DomainData hopperDomain = Databasemanager.getDomainAt(entry.worldName, entry.pos.x() >> 4, entry.pos.z() >> 4);
        return hopperDomain != null && hopperDomain.getLevel() > 0 && itemDomainOwner.equals(hopperDomain.getPlayerUuid());
    }

    private static Candidate evaluateFilter(Entry entry, Material material, double x, double y, double z, long now) {
        boolean inList = entry.filterMaterials.contains(material);
        boolean voidAction = false;
        int priority;

        switch (entry.filterMode) {
            case WHITELIST -> {
                if (!inList) return null;
                priority = 0;
            }
            case BLACKLIST_IGNORE -> {
                if (inList) return null;
                priority = 1;
            }
            case BLACKLIST_VOID -> {
                if (inList) {
                    voidAction = true;
                    priority = 2;
                } else {
                    priority = 1;
                }
            }
            case OFF -> priority = 1;
            default -> priority = 1;
        }

        if (!voidAction && entry.isCoolingDown(material, now)) {
            if (!canVoidOverflow(entry, material)) return null;
            voidAction = true;
            priority = 3;
        }
        double distSq = entry.distanceSquared(x, y, z);
        return new Candidate(entry, voidAction, priority, distSq);
    }

    static boolean canVoidOverflow(boolean voidOverflow, boolean shulkerPackMode, boolean isShulkerBox) {
        return voidOverflow && !(shulkerPackMode && isShulkerBox);
    }

    static boolean shouldEarlyVoidPackInput(boolean voidOverflow, boolean hasEmptyBox, PackOutputStatus outputStatus) {
        return voidOverflow && (!hasEmptyBox || outputStatus == PackOutputStatus.MISSING);
    }

    private static boolean canVoidOverflow(Entry entry, Material material) {
        return canVoidOverflow(entry.voidOverflow, entry.shulkerPackMode,
                material != null && Tag.SHULKER_BOXES.isTagged(material));
    }

    private PackOutputStatus checkPackOutput(World world, Block hopperBlock, BlockFace facing) {
        if (facing == null) return PackOutputStatus.MISSING;
        Block target = hopperBlock.getRelative(facing);
        if (!world.isChunkLoaded(target.getX() >> 4, target.getZ() >> 4)) {
            return PackOutputStatus.UNLOADED;
        }
        Entry targetEntry = findLoadedEntryAt(world, target);
        if (targetEntry != null) {
            return targetEntry.shulkerPackMode ? PackOutputStatus.MISSING : PackOutputStatus.VALID;
        }
        BlockState state = target.getState(false);
        if (!isSupportedTargetContainer(state) || state instanceof ShulkerBox) {
            return PackOutputStatus.MISSING;
        }
        return PackOutputStatus.VALID;
    }

    static boolean acceptsLinkedTransfer(boolean shulkerPackMode, boolean isEmptyShulkerBox, boolean isPlainStackable) {
        return !shulkerPackMode || isEmptyShulkerBox || isPlainStackable;
    }

    private static boolean acceptsLinkedTransfer(Entry entry, ItemStack stack) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
            return false;
        }
        return acceptsLinkedTransfer(
                entry.shulkerPackMode,
                SuperHopperData.isVanillaEmptyShulkerBox(stack),
                SuperHopperData.isPlainStackable(stack)
        );
    }

    private ItemStack insertIntoSuperHopper(Entry entry, ItemStack stack, boolean canMutate, long now) {
        return insertIntoSuperHopper(entry, stack, canMutate, now, null, new HashSet<>());
    }

    private ItemStack insertIntoSuperHopper(Entry entry, ItemStack stack, boolean canMutate, long now,
                                            Inventory originInventory, Set<BlockPos> visited) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) return null;
        if (visited.size() >= MAX_CHAIN_HOPS || !visited.add(entry.pos)) return stack;

        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) {
            return stack;
        }
        Block hopperBlock = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
        if (hopperBlock.getType() != Material.HOPPER) {
            unregister(entry);
            menu.closeViewers(entry.pos);
            return stack;
        }

        boolean locked = isHopperLocked(hopperBlock);

        if (entry.shulkerPackMode) {
            if (SuperHopperData.isPlainStackable(stack)) {
                if (locked) {
                    if (hopperBlock.getState(false) instanceof Hopper hopper) {
                        ItemStack toInsert = canMutate ? stack : stack.clone();
                        int before = toInsert.getAmount();
                        Map<Integer, ItemStack> leftover = hopper.getInventory().addItem(toInsert);
                        ItemStack rem = leftover.isEmpty() ? null : leftover.get(0);
                        if (rem == null || rem.getAmount() < before) {
                            scheduleTransfer(entry, true);
                        }
                        return rem;
                    }
                    return stack;
                }
                return insertWithShulkerPacking(entry, world, hopperBlock, stack, now, originInventory, visited);
            }
            if (SuperHopperData.isVanillaEmptyShulkerBox(stack) && hopperBlock.getState(false) instanceof Hopper hopper) {
                ItemStack toInsert = canMutate ? stack : stack.clone();
                int before = toInsert.getAmount();
                Map<Integer, ItemStack> leftover = hopper.getInventory().addItem(toInsert);
                ItemStack rem = leftover.isEmpty() ? null : leftover.get(0);
                if (rem == null || rem.getAmount() < before) {
                    if (!locked) {
                        entry.clearCooldowns();
                        scheduleTransfer(entry, false);
                        notifyUpstreamFeeders(world, hopperBlock, true);
                    }
                    menu.refreshViewers(entry.pos);
                }
                return rem;
            }
            return stack;
        }

        ItemStack remaining = canMutate ? stack : stack.clone();

        // 1. 优先沿漏斗链高速向下方分流节点或朝向目标推送
        if (!locked) {
            remaining = deliverFromNormalHopper(entry, world, hopperBlock, remaining, now, originInventory, visited);
            if (remaining == null || remaining.getAmount() <= 0) {
                return null;
            }
        }

        // 2. 目标容器满了或无通用容器时，再存入超级漏斗自身的 5 格库存
        if (hopperBlock.getState(false) instanceof Hopper hopper) {
            int before = remaining.getAmount();
            Map<Integer, ItemStack> leftover = hopper.getInventory().addItem(remaining);
            ItemStack rem = leftover.isEmpty() ? null : leftover.get(0);
            if (rem == null || rem.getAmount() < before) {
                scheduleTransfer(entry, false);
            }
            remaining = rem;
        }

        return remaining;
    }

    private ItemStack deliverFromNormalHopper(Entry entry, World world, Block hopperBlock, ItemStack remaining,
                                              long now, Inventory originInventory, Set<BlockPos> visited) {
        BlockFace facing = resolveFacing(entry, hopperBlock);
        if (facing != null && facing != BlockFace.DOWN) {
            Block belowBlock = hopperBlock.getRelative(BlockFace.DOWN);
            Entry belowEntry = findLoadedEntryAt(world, belowBlock);
            if (belowEntry != null && !visited.contains(belowEntry.pos) && !isHopperLocked(belowBlock)) {
                remaining = insertIntoSuperHopper(belowEntry, remaining, true, now, originInventory, visited);
                if (remaining == null || remaining.getAmount() <= 0) {
                    return null;
                }
            }
        }
        if (facing != null) {
            remaining = deliverToFacingTarget(entry, world, hopperBlock, facing, remaining, now,
                    originInventory, visited, false);
        }
        return remaining;
    }

    private ItemStack deliverToFacingTarget(Entry entry, World world, Block hopperBlock, BlockFace facing,
                                            ItemStack stack, long now, Inventory originInventory,
                                            Set<BlockPos> visited, boolean rejectShulkerBox) {
        Block target = hopperBlock.getRelative(facing);
        if (!world.isChunkLoaded(target.getX() >> 4, target.getZ() >> 4)) return stack;

        Entry targetEntry = findLoadedEntryAt(world, target);
        if (targetEntry != null) {
            if (rejectShulkerBox && targetEntry.shulkerPackMode) return stack;
            return insertIntoSuperHopper(targetEntry, stack, true, now, originInventory, visited);
        }

        BlockState targetState = target.getState(false);
        if (!isSupportedTargetContainer(targetState)) return stack;
        if (rejectShulkerBox && targetState instanceof ShulkerBox) return stack;
        if (!canStoreInto(targetState, stack)) return stack;

        Inventory targetInv = ((Container) targetState).getInventory();
        if (originInventory != null && isSameInventory(targetInv, originInventory)) return stack;

        int before = stack.getAmount();
        Map<Integer, ItemStack> leftover = targetInv.addItem(stack);
        ItemStack rem = leftover.isEmpty() ? null : leftover.get(0);
        if (rem == null || rem.getAmount() < before) {
            notifyInventoryUpdated(targetInv, false);
        }
        return rem;
    }

    private ItemStack insertWithShulkerPacking(Entry entry, World world, Block hopperBlock, ItemStack stack, long now,
                                               Inventory originInventory, Set<BlockPos> visited) {
        if (!(hopperBlock.getState(false) instanceof Hopper hopper)) {
            return stack;
        }
        Material mat = stack.getType();
        BlockFace facing = resolveFacing(entry, hopperBlock);
        Inventory hopperInv = hopper.getInventory();
        boolean hasEmptyBox = findEmptyShulkerSlot(hopperInv) >= 0;
        PackOutputStatus outputStatus = checkPackOutput(world, hopperBlock, facing);

        if (shouldEarlyVoidPackInput(entry.voidOverflow, hasEmptyBox, outputStatus)) {
            entry.markFull(mat, now);
            return null;
        }

        int current = entry.packBuffer.getOrDefault(mat, 0);
        if (current == 0 && entry.packBuffer.size() >= SuperHopperData.MAX_BUFFER_TYPES) {
            if (outputStatus == PackOutputStatus.VALID) {
                ItemStack left = deliverToFacingTarget(entry, world, hopperBlock, facing, stack.clone(), now,
                        originInventory, new HashSet<>(visited), false);
                if (left == null || left.getAmount() <= 0) return null;
                if (left.getAmount() == stack.getAmount()) {
                    entry.markFull(mat, now);
                }
                return entry.voidOverflow ? null : left;
            }
            entry.markFull(mat, now);
            return (entry.voidOverflow && outputStatus == PackOutputStatus.MISSING) ? null : stack;
        }

        int maxStack = mat.getMaxStackSize();
        int boxCapacity = maxStack * 27;
        int total = current + stack.getAmount();

        if (total < boxCapacity) {
            entry.packBuffer.put(mat, total);
            entry.bufferDirty = true;
            return null;
        }

        if (outputStatus != PackOutputStatus.VALID) {
            entry.markFull(mat, now);
            return (entry.voidOverflow && outputStatus == PackOutputStatus.MISSING) ? null : stack;
        }

        int packedBoxes = 0;

        while (total >= boxCapacity) {
            int boxSlot = findEmptyShulkerSlot(hopperInv);
            if (boxSlot < 0) break;

            ItemStack template = hopperInv.getItem(boxSlot);
            ItemStack packedBox = buildPackedShulkerBox(template, mat, maxStack);
            if (packedBox == null) break;

            ItemStack leftover = deliverToFacingTarget(entry, world, hopperBlock, facing, packedBox, now,
                    originInventory, new HashSet<>(visited), true);
            if (leftover != null && leftover.getAmount() > 0) {
                break;
            }

            if (template.getAmount() <= 1) {
                hopperInv.setItem(boxSlot, null);
            } else {
                template.setAmount(template.getAmount() - 1);
            }
            total -= boxCapacity;
            packedBoxes++;
        }

        if (packedBoxes > 0) {
            if (total <= 0) {
                entry.packBuffer.remove(mat);
            } else if (total < boxCapacity) {
                entry.packBuffer.put(mat, total);
            } else {
                // 已至少打包了 1 盒，但后续因目标满箱或空盒不足无法继续：记录满箱冷却并截断余数
                entry.packBuffer.put(mat, boxCapacity - 1);
                entry.markFull(mat, now);
                if (!entry.voidOverflow) {
                    int unabsorbed = total - (boxCapacity - 1);
                    SuperHopperData.writeTo(hopper, entry);
                    notifyUpstreamFeeders(world, hopperBlock, false);
                    scheduleTransfer(entry, false);
                    menu.refreshViewers(entry.pos);
                    return new ItemStack(mat, Math.min(unabsorbed, stack.getAmount()));
                }
            }
            SuperHopperData.writeTo(hopper, entry);
            notifyUpstreamFeeders(world, hopperBlock, false);
            scheduleTransfer(entry, false);
            menu.refreshViewers(entry.pos);
            return null;
        }

        // 一盒都没能打包出去（无空盒或目标容器已满/不合法）：记录满箱冷却
        entry.markFull(mat, now);
        return entry.voidOverflow ? null : stack;
    }

    private boolean flushPackBufferIfReady(Entry entry, World world, Block hopperBlock, Hopper hopper, long now) {
        if (entry.packBuffer.isEmpty()) return false;
        BlockFace facing = resolveFacing(entry, hopperBlock);
        if (facing == null) return false;

        Inventory hopperInv = hopper.getInventory();
        boolean madeProgress = false;
        Iterator<Map.Entry<Material, Integer>> it = entry.packBuffer.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Material, Integer> bufEntry = it.next();
            Material mat = bufEntry.getKey();
            int remaining = bufEntry.getValue();
            int maxStack = mat.getMaxStackSize();
            int boxCapacity = maxStack * 27;
            if (remaining < boxCapacity || entry.isCoolingDown(mat, now)) continue;

            int packed = 0;
            while (remaining >= boxCapacity) {
                int boxSlot = findEmptyShulkerSlot(hopperInv);
                if (boxSlot < 0) break;
                ItemStack template = hopperInv.getItem(boxSlot);
                ItemStack packedBox = buildPackedShulkerBox(template, mat, maxStack);
                if (packedBox == null) break;

                ItemStack leftover = deliverToFacingTarget(entry, world, hopperBlock, facing, packedBox, now,
                        null, new HashSet<>(Set.of(entry.pos)), true);
                if (leftover != null && leftover.getAmount() > 0) {
                    break;
                }

                if (template.getAmount() <= 1) {
                    hopperInv.setItem(boxSlot, null);
                } else {
                    template.setAmount(template.getAmount() - 1);
                }
                remaining -= boxCapacity;
                packed++;
            }

            if (packed > 0) {
                madeProgress = true;
                if (remaining <= 0) {
                    it.remove();
                } else {
                    bufEntry.setValue(remaining);
                }
            } else {
                entry.markFull(mat, now);
            }
        }

        if (madeProgress) {
            SuperHopperData.writeTo(hopper, entry);
            notifyUpstreamFeeders(world, hopperBlock, false);
            menu.refreshViewers(entry.pos);
        }
        return madeProgress;
    }

    private static int findEmptyShulkerSlot(Inventory hopperInv) {
        for (int slot = 0; slot < hopperInv.getSize(); slot++) {
            if (SuperHopperData.isVanillaEmptyShulkerBox(hopperInv.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    private static ItemStack buildPackedShulkerBox(ItemStack emptyBox, Material contentMat, int maxStack) {
        ItemStack packed = new ItemStack(emptyBox.getType(), 1);
        if (!(packed.getItemMeta() instanceof BlockStateMeta meta)) return null;
        if (!(meta.getBlockState() instanceof ShulkerBox shulkerBox)) return null;
        ItemStack[] contents = new ItemStack[27];
        for (int i = 0; i < 27; i++) {
            contents[i] = new ItemStack(contentMat, maxStack);
        }
        shulkerBox.getInventory().setContents(contents);
        meta.setBlockState(shulkerBox);
        packed.setItemMeta(meta);
        return packed;
    }

    private static BlockFace resolveFacing(Entry entry, Block hopperBlock) {
        if (entry.facing != null) {
            return entry.facing;
        }
        if (hopperBlock.getBlockData() instanceof org.bukkit.block.data.type.Hopper hopperData) {
            entry.facing = hopperData.getFacing();
            return entry.facing;
        }
        return null;
    }

    private Inventory resolveTargetInventory(Entry entry, World world, Block hopperBlock, boolean rejectShulkerBox) {
        BlockFace facing = resolveFacing(entry, hopperBlock);
        if (facing == null) return null;
        Block target = hopperBlock.getRelative(facing);
        if (!world.isChunkLoaded(target.getX() >> 4, target.getZ() >> 4)) return null;
        BlockState targetState = target.getState(false);
        if (!isSupportedTargetContainer(targetState)) return null;
        if (rejectShulkerBox && targetState instanceof ShulkerBox) return null;
        return ((Container) targetState).getInventory();
    }

    private void scheduleTransfer(Entry entry, boolean retry) {
        PendingTransfer pending = pendingTransfers.get(entry.pos);
        if (pending != null) {
            if (retry || !pending.retry()) return;
            pending.task().cancel();
        }
        BukkitTask task = Bukkit.getScheduler().runTaskLater(Mlc.instance, () -> {
            pendingTransfers.remove(entry.pos);
            Entry current = byPos.get(entry.pos);
            if (current == null) return;
            TransferResult result = transferStoredItems(current);
            if (result == TransferResult.CONTINUE) {
                scheduleTransfer(current, false);
            } else if (result == TransferResult.RETRY_LATER) {
                scheduleTransfer(current, true);
            }
        }, retry ? 40L : 1L);
        pendingTransfers.put(entry.pos, new PendingTransfer(task, retry));
    }

    private TransferResult transferStoredItems(Entry entry) {
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) {
            return TransferResult.DONE;
        }
        Block block = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
        if (block.getType() != Material.HOPPER || !(block.getState(false) instanceof Hopper hopper)) {
            return TransferResult.DONE;
        }

        Inventory source = hopper.getInventory();
        long now = System.currentTimeMillis();
        boolean locked = isHopperLocked(block);
        boolean madeProgress = false;
        boolean hasBlockedWork = false;
        boolean hitBudget = false;

        // 1. 处理自身 5 格库存（打包模式下直接入仓打包，普通模式下向后继节点/容器推送）
        if (entry.shulkerPackMode) {
            if (!locked && flushPackBufferIfReady(entry, world, block, hopper, now)) {
                madeProgress = true;
            }
            for (int slot = 0; slot < source.getSize(); slot++) {
                ItemStack item = source.getItem(slot);
                if (!SuperHopperData.isPlainStackable(item)) continue;
                if (locked || (!entry.voidOverflow && entry.isCoolingDown(item.getType(), now))) {
                    hasBlockedWork = true;
                    continue;
                }
                ItemStack remaining = insertWithShulkerPacking(entry, world, block, item.clone(), now,
                        null, new HashSet<>(Set.of(entry.pos)));
                if (remaining == null || remaining.getAmount() != item.getAmount()) {
                    source.setItem(slot, remaining);
                    madeProgress = true;
                }
                if (remaining != null && remaining.getAmount() > 0) {
                    hasBlockedWork = true;
                }
            }
        } else if (!source.isEmpty()) {
            if (locked) {
                hasBlockedWork = true;
            } else {
                for (int slot = 0; slot < source.getSize(); slot++) {
                    ItemStack item = source.getItem(slot);
                    if (item == null || item.getType().isAir()) continue;
                    ItemStack remaining = deliverFromNormalHopper(entry, world, block, item.clone(), now,
                            null, new HashSet<>(Set.of(entry.pos)));
                    if (remaining == null || remaining.getAmount() != item.getAmount()) {
                        source.setItem(slot, remaining);
                        madeProgress = true;
                    }
                    if (remaining != null && remaining.getAmount() > 0) {
                        hasBlockedWork = true;
                    }
                }
            }
        }

        // 2. 高速拉取正上方容器中的物品并沿漏斗链传输/打包（正上方若也是超级漏斗，由它主动向下推进）
        if (!locked) {
            Block aboveBlock = block.getRelative(BlockFace.UP);
            if (world.isChunkLoaded(aboveBlock.getX() >> 4, aboveBlock.getZ() >> 4)
                    && findLoadedEntryAt(world, aboveBlock) == null) {
                BlockState aboveState = aboveBlock.getState(false);
                if (isSupportedTargetContainer(aboveState)) {
                    Inventory aboveInv = ((Container) aboveState).getInventory();
                    int pulledStacks = 0;
                    boolean pulledFromAbove = false;
                    for (int slot = 0; slot < aboveInv.getSize(); slot++) {
                        ItemStack item = aboveInv.getItem(slot);
                        if (item == null || item.getType().isAir()) continue;
                        if (pulledStacks >= MAX_PULL_SLOTS_PER_TICK) {
                            hitBudget = true;
                            break;
                        }
                        if (!acceptsLinkedTransfer(entry, item)) continue;

                        if (entry.shulkerPackMode) {
                            if (SuperHopperData.isVanillaEmptyShulkerBox(item)) {
                                if (source.firstEmpty() == -1) continue;
                                Map<Integer, ItemStack> left = source.addItem(item.clone());
                                ItemStack rem = left.isEmpty() ? null : left.get(0);
                                if (rem == null || rem.getAmount() != item.getAmount()) {
                                    aboveInv.setItem(slot, rem);
                                    pulledFromAbove = true;
                                    madeProgress = true;
                                    pulledStacks++;
                                    entry.clearCooldowns();
                                }
                            } else if (SuperHopperData.isPlainStackable(item)) {
                                if (!entry.voidOverflow && entry.isCoolingDown(item.getType(), now)) {
                                    hasBlockedWork = true;
                                    continue;
                                }
                                ItemStack rem = insertWithShulkerPacking(entry, world, block, item.clone(), now,
                                        aboveInv, new HashSet<>(Set.of(entry.pos)));
                                if (rem == null || rem.getAmount() != item.getAmount()) {
                                    aboveInv.setItem(slot, rem);
                                    pulledFromAbove = true;
                                    madeProgress = true;
                                    pulledStacks++;
                                }
                                if (rem != null && rem.getAmount() > 0) {
                                    hasBlockedWork = true;
                                }
                            }
                        } else {
                            ItemStack rem = deliverFromNormalHopper(entry, world, block, item.clone(), now,
                                    aboveInv, new HashSet<>(Set.of(entry.pos)));
                            if (rem != null && rem.getAmount() > 0) {
                                Map<Integer, ItemStack> selfLeft = source.addItem(rem);
                                rem = selfLeft.isEmpty() ? null : selfLeft.get(0);
                            }
                            if (rem == null || rem.getAmount() != item.getAmount()) {
                                aboveInv.setItem(slot, rem);
                                pulledFromAbove = true;
                                madeProgress = true;
                                pulledStacks++;
                            }
                            if (rem != null && rem.getAmount() > 0) {
                                hasBlockedWork = true;
                            }
                        }
                    }
                    if (pulledFromAbove) {
                        notifyUpstreamFeeders(world, aboveBlock, true);
                    }
                }
            }
        }

        if (madeProgress) {
            entry.clearCooldowns();
            notifyUpstreamFeeders(world, block, true);
            if (entry.shulkerPackMode) {
                menu.refreshViewers(entry.pos);
            }
        }

        if (hitBudget) return TransferResult.CONTINUE;
        return hasBlockedWork ? TransferResult.RETRY_LATER : TransferResult.DONE;
    }

    private Entry findLoadedEntryAt(World world, Block block) {
        if (world == null || block == null) return null;
        if (!world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) return null;
        return byPos.get(new BlockPos(world.getUID(), block.getX(), block.getY(), block.getZ()));
    }

    private static boolean isHopperLocked(Block block) {
        return isRedstonePowered(block)
                || (block.getBlockData() instanceof org.bukkit.block.data.type.Hopper data && !data.isEnabled());
    }

    private static boolean isRedstonePowered(Block block) {
        return block.isBlockPowered() || block.isBlockIndirectlyPowered();
    }

    private static boolean isSameInventory(Inventory a, Inventory b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        Location locA = a.getLocation();
        Location locB = b.getLocation();
        if (locA != null && locB != null) {
            return locA.equals(locB);
        }
        return a.equals(b);
    }

    private void notifyInventoryUpdated(Inventory inventory, boolean spaceMayHaveOpened) {
        if (inventory == null || byPos.isEmpty()) return;
        InventoryHolder holder = inventory.getHolder(false);
        if (holder instanceof Hopper hopper) {
            Block block = hopper.getBlock();
            Entry entry = byPos.get(new BlockPos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()));
            if (entry != null) {
                if (spaceMayHaveOpened) entry.clearCooldowns();
                scheduleTransfer(entry, false);
            }
            if (spaceMayHaveOpened) {
                notifyUpstreamFeeders(block.getWorld(), block, true);
            }
            return;
        }
        if (holder instanceof DoubleChest doubleChest) {
            if (doubleChest.getLeftSide(false) instanceof BlockState left) {
                notifyBlockUpdated(left.getBlock(), spaceMayHaveOpened);
            }
            if (doubleChest.getRightSide(false) instanceof BlockState right) {
                notifyBlockUpdated(right.getBlock(), spaceMayHaveOpened);
            }
            return;
        }
        if (holder instanceof BlockState state) {
            notifyBlockUpdated(state.getBlock(), spaceMayHaveOpened);
        }
    }

    private void notifyBlockUpdated(Block block, boolean wakeUpstream) {
        World world = block.getWorld();
        Entry below = findLoadedEntryAt(world, block.getRelative(BlockFace.DOWN));
        if (below != null) {
            below.clearCooldowns();
            scheduleTransfer(below, false);
        }
        if (wakeUpstream) {
            notifyUpstreamFeeders(world, block, true);
        }
    }

    private void notifyUpstreamFeeders(World world, Block targetBlock, boolean clearCooldowns) {
        if (world == null || targetBlock == null || byPos.isEmpty()) return;
        for (BlockFace offset : FEEDER_OFFSETS) {
            Block neighbor = targetBlock.getRelative(offset);
            Entry feeder = findLoadedEntryAt(world, neighbor);
            if (feeder == null) continue;
            BlockFace facing = resolveFacing(feeder, neighbor);
            boolean feedsTarget = (facing != null && neighbor.getRelative(facing).equals(targetBlock))
                    || (offset == BlockFace.UP && !feeder.shulkerPackMode);
            if (!feedsTarget) continue;
            if (clearCooldowns) {
                feeder.clearCooldowns();
            }
            scheduleTransfer(feeder, false);
        }
    }

    private void applyHopperLock(Block block, boolean locked) {
        if (!(block.getBlockData() instanceof org.bukkit.block.data.type.Hopper hopperData)) return;
        boolean desiredEnabled = locked ? false : (!block.isBlockPowered() && !block.isBlockIndirectlyPowered());
        if (hopperData.isEnabled() != desiredEnabled) {
            hopperData.setEnabled(desiredEnabled);
            block.setBlockData(hopperData, false);
        }
    }

    private void flushBufferIfDirty(Entry entry) {
        if (!entry.bufferDirty) return;
        World world = Bukkit.getWorld(entry.pos.worldUid());
        if (world == null || !world.isChunkLoaded(entry.pos.x() >> 4, entry.pos.z() >> 4)) return;
        Block block = world.getBlockAt(entry.pos.x(), entry.pos.y(), entry.pos.z());
        if (block.getType() == Material.HOPPER && block.getState(false) instanceof Hopper hopper) {
            SuperHopperData.writeTo(hopper, entry);
        }
    }

    private static boolean isSupportedTargetContainer(BlockState state) {
        if (!(state instanceof Container container)) return false;
        Inventory inv = container.getInventory();
        return !(inv instanceof FurnaceInventory) && !(inv instanceof BrewerInventory);
    }

    private boolean canStoreInto(BlockState targetState, ItemStack stack) {
        if (targetState instanceof Hopper hopper && isPackedInventory(hopper.getInventory()) && !acceptsPackInput(stack)) {
            return false;
        }
        if (targetState instanceof ShulkerBox && Tag.SHULKER_BOXES.isTagged(stack.getType())) {
            return false;
        }
        return true;
    }

    private static String facingName(BlockFace face) {
        return switch (face) {
            case DOWN -> "朝下";
            case UP -> "朝上";
            case NORTH -> "朝北";
            case SOUTH -> "朝南";
            case WEST -> "朝西";
            case EAST -> "朝东";
            default -> face.name();
        };
    }
}
