package com.mlc.mlcbot.management.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Furnace;

/** Main-thread index of loaded workstations. Cached entries never hold chunk or world references. */
final class AiFacilities {
    private AiFacilities() {}
    private record Key(UUID world, int x, int z) {}
    private record Pos(int x, int y, int z) {}
    private record Tiles(int tick, List<Pos> positions) {}
    private static final Map<Key, Tiles> cache = new LinkedHashMap<>();

    private static List<Pos> tiles(org.bukkit.World world, int x, int z) {
        var key = new Key(world.getUID(), x, z);
        var saved = cache.get(key);
        int now = Bukkit.getCurrentTick();
        if (saved != null && now - saved.tick < 10) return saved.positions;
        var positions = new ArrayList<Pos>();
        for (var tile : world.getChunkAt(x, z).getTileEntities(block -> {
            Material type = block.getType();
            return type == Material.FURNACE || type == Material.BLAST_FURNACE || type == Material.SMOKER
                    || type == Material.BARREL || type == Material.CHEST || type == Material.TRAPPED_CHEST
                    || Tag.SHULKER_BOXES.isTagged(type) || Tag.BEDS.isTagged(type);
        }, false)) {
            positions.add(new Pos(tile.getX(), tile.getY(), tile.getZ()));
        }
        if (cache.size() >= 256) cache.remove(cache.keySet().iterator().next());
        cache.put(key, new Tiles(now, positions));
        return positions;
    }

    static Block findNearestFurnace(Location center, int radius) {
        return nearestTile(center, radius, block -> block.getType() == Material.FURNACE
                || block.getType() == Material.BLAST_FURNACE || block.getType() == Material.SMOKER);
    }

    static Block forSmelting(Location center, int radius, Material input) {
        return nearestTile(center, radius, block -> AiCookingRecipes.lookup(input, block.getType()) != null
                && block.getState(false) instanceof Furnace furnace && AiSmelting.available(furnace));
    }

    static Block findNearestContainer(Location center, int radius) {
        return nearestTile(center, radius, b -> {
            Material type = b.getType();
            return type == Material.CHEST || type == Material.TRAPPED_CHEST || type == Material.BARREL
                    || Tag.SHULKER_BOXES.isTagged(type);
        });
    }

    static Block findNearestBed(Location center, int radius) {
        return nearestTile(center, radius, b -> Tag.BEDS.isTagged(b.getType()));
    }

    private static Block nearestTile(Location center, int radius, Predicate<Block> matches) {
        var world = center.getWorld();
        int x = center.getBlockX(), z = center.getBlockZ();
        Block best = null;
        double distance = radius * radius;
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) continue;
                for (var pos : tiles(world, cx, cz)) {
                    if (Math.abs(pos.y - center.getBlockY()) > 5) continue;
                    var block = world.getBlockAt(pos.x, pos.y, pos.z);
                    double d = center.distanceSquared(block.getLocation().add(.5, .5, .5));
                    if (d > distance || !matches.test(block) || !AiBlockAccess.usable(block)) continue;
                    if (d <= 9 && !AiBlockAccess.reachable(center.clone().add(0, 1.62, 0), block)) continue;
                    best = block;
                    distance = d;
                }
            }
        }
        return best;
    }

    /** Crafting tables have no block entity. Search at most 256 positions per tick per goal. */
    static final class Tables {
        private Location origin;
        private Block best;
        private int cursor, lastTick;
        private double distance;
        private boolean scanning;
        private final Map<Key, Boolean> chunks = new java.util.HashMap<>();

        boolean ready(Location center, Location placed) {
            if (placed != null && center.getWorld().equals(placed.getWorld()) && placed.isChunkLoaded()
                    && placed.distanceSquared(center) <= 100 && placed.getBlock().getType() == Material.CRAFTING_TABLE
                    && accessible(center, placed.getBlock())) {
                best = placed.getBlock();
                origin = null;
                return true;
            }
            int now = Bukkit.getCurrentTick();
            if (origin == null || !center.getWorld().equals(origin.getWorld()) || center.distanceSquared(origin) > 1
                    || (!scanning && (now - lastTick >= 20 || (best != null && !valid(best))))) {
                origin = center.clone();
                chunks.clear();
                cursor = 0;
                distance = 100;
                best = null;
                scanning = true;
                lastTick = now - 1;
            }
            if (!scanning || lastTick == now) return !scanning;
            lastTick = now;
            var world = origin.getWorld();
            var data = Material.CRAFTING_TABLE.createBlockData();
            int end = Math.min(cursor + 256, 21 * 21 * 10);
            while (cursor < end) {
                int index = cursor++;
                int x = origin.getBlockX() + index / 210 - 10;
                int z = origin.getBlockZ() + index / 10 % 21 - 10;
                int y = origin.getBlockY() + index % 10 - 4;
                if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                Key key = new Key(world.getUID(), x >> 4, z >> 4);
                if (!chunks.computeIfAbsent(key, k -> world.getChunkAt(k.x, k.z).contains(data))) continue;
                var block = world.getBlockAt(x, y, z);
                if (block.getType() != Material.CRAFTING_TABLE) continue;
                double d = origin.distanceSquared(block.getLocation().add(.5,.5,.5));
                if (d <= distance && accessible(origin, block)) { distance = d; best = block; }
            }
            scanning = cursor < 21 * 21 * 10;
            if (!scanning && best != null && !valid(best)) best = null;
            return !scanning;
        }

        private static boolean valid(Block block) {
            return block.getLocation().isChunkLoaded() && block.getType() == Material.CRAFTING_TABLE;
        }

        private static boolean accessible(Location center, Block block) {
            var eye = center.clone().add(0, 1.62, 0);
            return eye.distanceSquared(block.getLocation().add(.5,.5,.5)) > 20.25
                    || AiBlockAccess.reachable(eye, block);
        }

        Block found() { return best; }
    }
}
