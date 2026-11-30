package com.mlc.mlc.mlcmain.enchantments.moreenchants;

import com.mlc.mlcdomain.api.DomainProtection;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.mlc.mlc.Mlc.instance;

public class VeinMine implements Listener {
    private static final int BLOCKS_PER_TICK = 6;
    public static Enchantment VEINMINE;
    private final Set<UUID> mining = new HashSet<>();
    private final Map<UUID, BukkitTask> activeTasks = new HashMap<>();

    public VeinMine() {
        VEINMINE = RegistryAccess.registryAccess()
                .getRegistry(RegistryKey.ENCHANTMENT)
                .getOrThrow(EnchantmentKeys.VEINMINE);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        BukkitTask task = activeTasks.remove(event.getPlayer().getUniqueId());
        if (task != null) task.cancel();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockbreak(BlockBreakEvent event){
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (mining.contains(playerId) || player.isSneaking()) return;

        ItemStack tool = player.getInventory().getItemInMainHand();
        int level = tool.getEnchantmentLevel(VEINMINE);
        if (level == 0 || !tool.hasData(DataComponentTypes.MAX_DAMAGE)) return;

        Material ore = event.getBlock().getType();
        int limit = level * 8;    // 等级越高挖越多
        if (limit <= 1) return;

        BukkitTask previous = activeTasks.remove(playerId);
        if (previous != null) previous.cancel();

        breakVeinBatched(event.getBlock(), ore, limit, player);
    }

    private void breakVeinBatched(Block start, Material ore, int limit, Player player) {
        UUID playerId = player.getUniqueId();
        World world = start.getWorld();
        int minHeight = world.getMinHeight();
        int maxHeight = world.getMaxHeight();

        Deque<Block> queue = new ArrayDeque<>();
        Set<Block> visited = new HashSet<>();
        visited.add(start);
        enqueueNeighbors(start, ore, world, minHeight, maxHeight, visited, queue);
        if (queue.isEmpty()) return;

        // 起点已由原始 BlockBreakEvent 破坏，后续按每 tick 最多 BLOCKS_PER_TICK 个分批破坏以削平尖峰。
        final int[] broken = {1};
        BukkitTask[] holder = new BukkitTask[1];
        holder[0] = Bukkit.getScheduler().runTaskTimer(instance, () -> {
            if (!player.isOnline() || !player.getWorld().equals(world)) {
                cancelTask(playerId, holder[0]);
                return;
            }
            ItemStack currentTool = player.getInventory().getItemInMainHand();
            if (currentTool.getAmount() <= 0 || currentTool.getType() == Material.AIR
                    || currentTool.getEnchantmentLevel(VEINMINE) == 0) {
                cancelTask(playerId, holder[0]);
                return;
            }

            int processed = 0;
            while (!queue.isEmpty() && broken[0] < limit && processed < BLOCKS_PER_TICK) {
                Block b = queue.poll();
                if (!world.isChunkLoaded(b.getX() >> 4, b.getZ() >> 4) || b.getType() != ore
                        || !DomainProtection.canBreak(player, b)) {
                    continue;
                }
                boolean ok;
                mining.add(playerId);
                try {
                    ok = player.breakBlock(b);
                } finally {
                    mining.remove(playerId);
                }
                if (!ok) continue;

                broken[0]++;
                processed++;
                currentTool = player.getInventory().getItemInMainHand();
                if (broken[0] >= limit || currentTool.getAmount() <= 0 || currentTool.getType() == Material.AIR) {
                    cancelTask(playerId, holder[0]);
                    return;
                }
                enqueueNeighbors(b, ore, world, minHeight, maxHeight, visited, queue);
            }
            if (queue.isEmpty() || broken[0] >= limit) {
                cancelTask(playerId, holder[0]);
            }
        }, 1L, 1L);
        activeTasks.put(playerId, holder[0]);
    }

    private void cancelTask(UUID playerId, BukkitTask task) {
        activeTasks.remove(playerId, task);
        task.cancel();
    }

    private static void enqueueNeighbors(Block center, Material ore, World world, int minHeight, int maxHeight,
                                         Set<Block> visited, Deque<Block> queue) {
        int x = center.getX(), y = center.getY(), z = center.getZ();
        int chunkX = x >> 4, chunkZ = z >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                int ny = y + dy;
                if (ny < minHeight || ny >= maxHeight) continue;
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    int nx = x + dx, nz = z + dz;
                    if (((nx >> 4) != chunkX || (nz >> 4) != chunkZ)
                            && !world.isChunkLoaded(nx >> 4, nz >> 4)) continue;
                    Block neighbor = world.getBlockAt(nx, ny, nz);
                    if (visited.add(neighbor) && neighbor.getType() == ore) queue.add(neighbor);
                }
            }
        }
    }
}
