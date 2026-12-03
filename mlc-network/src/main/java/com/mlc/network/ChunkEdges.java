package com.mlc.network;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.SingleValuePalette;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.util.CraftMagicNumbers;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Reads only already-loaded neighboring sections; an unavailable edge remains visible. */
final class ChunkEdges {
    private static final byte VISIBLE = 0;
    private static final byte SOLID = 1;
    private static final byte LAVA = 2;
    private static final Map<BlockState, Boolean> OCCLUDES = new ConcurrentHashMap<>();

    static boolean[][] read(World world, int chunkX, int chunkZ, int height, Set<Material> overrides,
                            boolean[][] lavaEdges) {
        var level = ((CraftWorld) world).getHandle();
        boolean[][] edges = new boolean[4][height * 16];
        readEdge(level.getChunkIfLoaded(chunkX - 1, chunkZ), edges[0], lavaEdges == null ? null : lavaEdges[0], height, 15, -1, overrides);
        readEdge(level.getChunkIfLoaded(chunkX + 1, chunkZ), edges[1], lavaEdges == null ? null : lavaEdges[1], height, 0, -1, overrides);
        readEdge(level.getChunkIfLoaded(chunkX, chunkZ - 1), edges[2], lavaEdges == null ? null : lavaEdges[2], height, -1, 15, overrides);
        readEdge(level.getChunkIfLoaded(chunkX, chunkZ + 1), edges[3], lavaEdges == null ? null : lavaEdges[3], height, -1, 0, overrides);
        return edges;
    }

    private static void readEdge(LevelChunk chunk, boolean[] edge, boolean[] lava,
                                 int height, int fixedX, int fixedZ, Set<Material> overrides) {
        if (chunk == null) return;
        var sections = chunk.getSections();
        int offset = fixedX < 0 ? fixedZ << 4 : fixedX;
        int stride = fixedX < 0 ? 1 : 16;
        for (int index = 0; index < sections.length && index * 16 < height; index++) {
            var section = sections[index];
            if (section.hasOnlyAir()) continue;
            // Paper publishes storage and palette together when the palette grows.
            var data = section.getStates().data;
            var palette = data.palette();
            int start = index * 256;
            int rows = Math.min(16, height - index * 16);
            int end = start + rows * 16;
            if (palette instanceof SingleValuePalette<?>) {
                byte visibility = visibility(palette.valueFor(0), overrides);
                if (visibility == SOLID) Arrays.fill(edge, start, end, true);
                else if (visibility == LAVA && lava != null) Arrays.fill(lava, start, end, true);
                continue;
            }
            byte[] local = null;
            if (!(palette instanceof GlobalPalette<?>)) {
                local = new byte[palette.getSize()];
                for (int id = 0; id < local.length; id++) {
                    local[id] = visibility(palette.valueFor(id), overrides);
                }
            }
            var storage = data.storage();
            for (int y = 0; y < rows; y++) {
                for (int side = 0; side < 16; side++) {
                    int id = storage.get((y << 8) + offset + side * stride);
                    // A block change can append an entry after we copied this local palette.
                    byte visibility = local == null ? visibility(palette.valueFor(id), overrides)
                        : id < local.length ? local[id] : VISIBLE;
                    edge[start + y * 16 + side] = visibility != VISIBLE;
                }
            }
        }
    }

    private static byte visibility(BlockState state, Set<Material> overrides) {
        if (state.is(Blocks.LAVA)) return LAVA;
        if (blocksView(state) && (overrides.isEmpty() || !overrides.contains(CraftMagicNumbers.getMaterial(state.getBlock())))) {
            return SOLID;
        }
        return VISIBLE;
    }

    static boolean blocksView(BlockState state) {
        return OCCLUDES.computeIfAbsent(state, block -> {
            try {
                return block.canOcclude() && block.isCollisionShapeFullBlock(null, null);
            } catch (RuntimeException ignored) {
                // Context-dependent shapes cannot safely hide a neighboring block.
                return false;
            }
        });
    }
}
