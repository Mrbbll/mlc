package com.mlc.client;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.SectionPos;

/** Merge exact contiguous runs; never dirty a gap between two changed sections. */
final class SectionRefresh {
    @FunctionalInterface
    interface Sink {
        void refresh(int x0, int y0, int z0, int x1, int y1, int z1);
    }

    private final LongSet dirty = new LongOpenHashSet();
    private final Bounds bounds = new Bounds();

    static final class Bounds {
        int x0, x1, z0, z1;

        void reset() {
            x0 = z0 = Integer.MAX_VALUE;
            x1 = z1 = Integer.MIN_VALUE;
        }

        void include(int minX, int maxX, int minZ, int maxZ) {
            x0 = Math.min(x0, minX);
            x1 = Math.max(x1, maxX);
            z0 = Math.min(z0, minZ);
            z1 = Math.max(z1, maxZ);
        }
    }

    @FunctionalInterface
    interface Occupied { boolean test(int x, int y, int z); }

    void compare(int bx, int by, int bz,
                 OcclusionVolume old, OcclusionVolume next, Occupied cells) {
        if (old != null && next != null && old.sameSection(next, bx, by, bz)) return;
        boolean floorChanged = old != null && next != null && !old.sameFloor(next);
        // One changed voxel per combination of interior/edge/corner is sufficient.
        int seen = 0;
        for (int y = by; y < by + 16; y++) {
            bounds.reset();
            if (old != null) old.includeLayer(y, bounds);
            if (next != null) next.includeLayer(y, bounds);
            int firstX = Math.max(bx, bounds.x0), lastX = Math.min(bx + 15, bounds.x1);
            if (firstX > lastX) continue;
            boolean partial = floorChanged && (old.partialRow(y) || next.partialRow(y));
            for (int z = Math.max(bz, bounds.z0); z <= Math.min(bz + 15, bounds.z1); z++) {
                int row = edge(y) * 9 + edge(z) * 3;
                if ((seen & (7 << row)) == (7 << row)) continue;
                for (int x = firstX; x <= lastX; x++) {
                    int bit = 1 << (row + edge(x));
                    if ((seen & bit) != 0) continue;
                    boolean was = old != null && old.contains(x, y, z);
                    boolean now = next != null && next.contains(x, y, z);
                    if (was == now && !(partial && was)) continue;
                    if (!cells.test(x, y, z)) continue;
                    changed(x, y, z);
                    seen |= bit;
                }
            }
        }
    }

    private static int edge(int coord) {
        return switch (coord & 15) { case 0 -> 0; case 15 -> 2; default -> 1; };
    }

    private void changed(int x, int y, int z) {
        // Include exposed faces and ambient occlusion samples across section boundaries.
        for (int sx = (x - 1) >> 4; sx <= (x + 1) >> 4; sx++)
            for (int sy = (y - 1) >> 4; sy <= (y + 1) >> 4; sy++)
                for (int sz = (z - 1) >> 4; sz <= (z + 1) >> 4; sz++)
                    dirty.add(SectionPos.asLong(sx, sy, sz));
    }

    void flush(Sink sink) {
        for (long key : dirty.toLongArray()) {
            if (!dirty.remove(key)) continue;
            int x = SectionPos.x(key), y = SectionPos.y(key), z = SectionPos.z(key);
            int low = y, high = y;
            while (dirty.remove(SectionPos.asLong(x, low - 1, z))) low--;
            while (dirty.remove(SectionPos.asLong(x, high + 1, z))) high++;
            int left = x, right = x;
            while (takeColumn(left - 1, low, high, z)) left--;
            while (takeColumn(right + 1, low, high, z)) right++;
            sink.refresh(left, low, z, right, high, z);
        }
    }

    private boolean takeColumn(int x, int low, int high, int z) {
        for (int y = low; y <= high; y++)
            if (!dirty.contains(SectionPos.asLong(x, y, z))) return false;
        for (int y = low; y <= high; y++) dirty.remove(SectionPos.asLong(x, y, z));
        return true;
    }
}
