package com.mlc.network;

import it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap;
import net.minecraft.world.level.block.Block;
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
    static final byte VISIBLE = 0;
    static final byte SOLID = 1;
    static final byte LAVA = 2;
    private static final Map<BlockState, Boolean> OCCLUDES = new ConcurrentHashMap<>();
    private static volatile ByteCache cache;

    private record ByteCache(byte[] byId, Reference2ByteOpenHashMap<BlockState> byState, Set<Material> overrides) {}

    static void rebuildCache(Set<Material> overrides) {
        Set<Material> normalized = overrides == null ? Set.of() : Set.copyOf(overrides);
        ByteCache current = cache;
        if (current != null && current.overrides().equals(normalized)) return;

        int size = Block.BLOCK_STATE_REGISTRY.size();
        byte[] byId = new byte[size];
        Reference2ByteOpenHashMap<BlockState> byState = new Reference2ByteOpenHashMap<>(size);
        byState.defaultReturnValue(VISIBLE);
        for (int id = 0; id < size; id++) {
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
            if (state == null) continue;
            byte value = computeVisibility(state, normalized);
            byId[id] = value;
            if (value != VISIBLE) byState.put(state, value);
        }
        cache = new ByteCache(byId, byState, normalized);
    }

    static byte classifyStateId(int stateId) {
        ByteCache current = cache;
        if (current == null) {
            rebuildCache(Set.of());
            current = cache;
        }
        if (stateId < 0 || stateId >= current.byId().length) return VISIBLE;
        return current.byId()[stateId];
    }

    static byte classifyBlockState(BlockState state) {
        if (state == null) return VISIBLE;
        ByteCache current = cache;
        if (current == null) {
            rebuildCache(Set.of());
            current = cache;
        }
        return current.byState().getByte(state);
    }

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
                    if (visibility == SOLID) {
                        edge[start + y * 16 + side] = true;
                    } else if (visibility == LAVA && lava != null) {
                        lava[start + y * 16 + side] = true;
                    }
                }
            }
        }
    }

    private static byte visibility(BlockState state, Set<Material> overrides) {
        ByteCache current = cache;
        if (current != null && current.overrides().equals(overrides)) {
            return current.byState().getByte(state);
        }
        return computeVisibility(state, overrides);
    }

    private static byte computeVisibility(BlockState state, Set<Material> overrides) {
        if (state.getBlock() == Blocks.LAVA) return LAVA;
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
