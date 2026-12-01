package com.mlc.mlcdomain.dataManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class Domaincache {
    private static final Map<String, Map<Long, DomainData>> byWorld = new HashMap<>();
    private static final Map<String, Set<Long>> protectedByWorld = new HashMap<>();
    private static int totalSize = 0;

    public static long chunkKey(int x, int z) {
        return (((long) x) << 32) | (z & 0xFFFFFFFFL);
    }

    public static void clearCache() {
        byWorld.clear();
        protectedByWorld.clear();
        totalSize = 0;
    }

    public static void put(String world, int x, int z, DomainData domainData) {
        if (world == null || domainData == null) return;
        long key = chunkKey(x, z);
        DomainData prev = byWorld.computeIfAbsent(world, k -> new HashMap<>()).put(key, domainData);
        if (prev == null) {
            totalSize++;
        }
        if (domainData.getLevel() >= 3) {
            protectedByWorld.computeIfAbsent(world, k -> new HashSet<>()).add(key);
        } else {
            removeProtectedKey(world, key);
        }
    }

    public static DomainData get(String world, int x, int z) {
        if (world == null) return null;
        Map<Long, DomainData> worldMap = byWorld.get(world);
        return worldMap == null ? null : worldMap.get(chunkKey(x, z));
    }

    public static boolean isProtected(String world, int x, int z) {
        if (world == null) return false;
        Set<Long> set = protectedByWorld.get(world);
        return set != null && set.contains(chunkKey(x, z));
    }

    public static void remove(String world, int x, int z) {
        if (world == null) return;
        long key = chunkKey(x, z);
        Map<Long, DomainData> worldMap = byWorld.get(world);
        if (worldMap != null && worldMap.remove(key) != null) {
            totalSize = Math.max(0, totalSize - 1);
            if (worldMap.isEmpty()) {
                byWorld.remove(world);
            }
        }
        removeProtectedKey(world, key);
    }

    private static void removeProtectedKey(String world, long key) {
        Set<Long> set = protectedByWorld.get(world);
        if (set != null && set.remove(key) && set.isEmpty()) {
            protectedByWorld.remove(world);
        }
    }

    public static int size() {
        return totalSize;
    }
}
