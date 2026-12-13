package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.navigation.SpawnSafety;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.bukkit.Chunk;
import org.bukkit.Location;

/** Poll async chunk loads on the main thread. Never spawn from a completion callback. */
final class AiRestoreQueue {
    private final SequencedSet<String> pending = new LinkedHashSet<>();
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2};
    private record Offset(int x, int y, int z) {}
    private static final List<Offset> OFFSETS = offsets();
    private String active;
    private Location saved, origin;
    private CompletableFuture<Chunk> loading;
    private int cursor, waited;
    private boolean fallback;

    private static List<Offset> offsets() {
        var result = new java.util.ArrayList<Offset>();
        for (int r = 0; r <= 8; r++) for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
            for (int y : HEIGHTS) result.add(new Offset(x, y, z));
        }
        return List.copyOf(result);
    }

    void offer(String key) {
        if (!key.equals(active)) pending.add(key);
    }

    boolean hasWork() { return active != null || !pending.isEmpty(); }

    void remove(String key) {
        pending.remove(key);
        if (key.equals(active)) finish();
    }

    void clear() {
        pending.clear();
        finish();
    }

    private void finish() {
        active = null;
        saved = origin = null;
        loading = null;
    }

    private void load(Location at) {
        origin = at;
        cursor = waited = 0;
        loading = at.getWorld().getChunkAtAsync(at);
    }

    void tick(Function<String, Location> resolve, BiConsumer<String, Location> spawn) {
        try {
            if (active == null) {
                if (pending.isEmpty()) return;
                active = pending.removeFirst();
                saved = resolve.apply(active);
                if (saved == null) { finish(); return; }
                fallback = false;
                load(saved);
            }
            if (!loading.isDone()) {
                if (++waited > 600) finish();
                return;
            }
            if (loading.join() == null || !origin.isChunkLoaded() || !saved.equals(resolve.apply(active))) {
                finish();
                return;
            }
            int limit = fallback ? OFFSETS.size() : 11 * 11 * HEIGHTS.length;
            for (int budget = 64; budget > 0 && cursor < limit; budget--) {
                Offset offset = OFFSETS.get(cursor++);
                Location at = origin.clone().add(offset.x, offset.y, offset.z);
                if (!at.isChunkLoaded() || !SpawnSafety.canSpawn(at)) continue;
                String key = active;
                finish();
                spawn.accept(key, at);
                return;
            }
            if (cursor == limit) {
                if (fallback) finish();
                else {
                    fallback = true;
                    load(saved.getWorld().getSpawnLocation());
                }
            }
        } catch (RuntimeException failure) {
            finish();
            throw failure;
        }
    }
}
