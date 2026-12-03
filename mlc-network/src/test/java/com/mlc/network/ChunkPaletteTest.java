package com.mlc.network;

import com.github.retrooper.packetevents.protocol.world.chunk.palette.DataPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.GlobalPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.ListPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.SingletonPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.storage.BitStorage;
import com.github.retrooper.packetevents.protocol.stream.NetStreamOutput;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.BitSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkPaletteTest {
    @Test
    void packsAnEntireUniformSectionIntoASingleState() {
        int[] states = new int[4096];
        Arrays.fill(states, 503);
        var result = ChunkOptimizer.compact(states, 0, DataPalette.createForChunk());
        assertInstanceOf(SingletonPalette.class, result.palette);
        assertEquals(503, result.get(15, 15, 15));
    }

    @Test
    void preservesBlockPositionsAcrossPaletteAndSectionBoundaries() {
        int[] states = new int[8192];
        for (int i = 0; i < 4096; i++) states[4096 + i] = 20000 + i % 17;
        var result = ChunkOptimizer.compact(states, 4096, DataPalette.createForChunk());
        assertEquals(5, result.storage.getBitsPerEntry());
        assertStates(states, 4096, result);
    }

    @Test
    void writesGlobalIdsWhenTheLocalPaletteCannotHoldTheSection() {
        int[] states = new int[4096];
        for (int i = 0; i < states.length; i++) states[i] = 20000 + i % 257;
        var result = ChunkOptimizer.compact(states, 0, DataPalette.createForChunk());
        assertInstanceOf(GlobalPalette.class, result.palette);
        assertStates(states, 0, result);
    }

    @Test
    void readsLocalPaletteOncePerStateAndPreservesSectionCoordinates() {
        int[] section = new int[4096];
        for (int i = 0; i < section.length; i++) section[i] = 100 + i % 17;
        var data = ChunkOptimizer.compact(section, 0, DataPalette.createForChunk());
        int[] states = new int[8192];
        boolean[] opaque = new boolean[8192];
        var calls = new AtomicInteger();

        ChunkOptimizer.readSection(data, 4096, states, opaque, id -> {
            calls.incrementAndGet();
            return (id & 1) == 0;
        });

        assertEquals(17, calls.get());
        for (int i = 0; i < section.length; i++) {
            assertEquals(data.get(i & 15, i >>> 8, (i >>> 4) & 15), states[4096 + i]);
            assertEquals((section[i] & 1) == 0, opaque[4096 + i]);
        }
    }

    @Test
    void usesMostCommonVisibleStateWithoutEnhancedAntiXray() {
        int[] states = new int[4096];
        Arrays.fill(states, 7);
        states[0] = 13;
        states[1] = 8;
        BitSet hidden = new BitSet();
        hidden.set(0);
        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, false, DataPalette.createForChunk());
        assertEquals(7, result.get(0, 0, 0));
        assertEquals(8, result.get(1, 0, 0));
        assertEquals(4, result.storage.getBitsPerEntry());
        assertEquals(1, hidden.cardinality());
    }

    @Test
    void enhancedAntiXrayDoesNotIncreasePaletteWidth() {
        int[] states = new int[4096];
        for (int i = 0; i < states.length; i++) states[i] = i % 16;
        states[0] = 99;
        BitSet hidden = new BitSet();
        hidden.set(0);
        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, DataPalette.createForChunk());
        assertEquals(4, result.storage.getBitsPerEntry());
        assertEquals(16, result.palette.size());
    }

    @Test
    void enhancedAntiXrayAddsStateWhenPaletteHasRoom() {
        int[] states = new int[4096];
        for (int i = 0; i < states.length; i++) states[i] = i % 15;
        states[0] = 99;
        BitSet hidden = new BitSet();
        hidden.set(0);
        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, DataPalette.createForChunk());
        assertEquals(42, result.get(0, 0, 0));
        assertEquals(4, result.storage.getBitsPerEntry());
    }

    @Test
    void doesNotTrackBlocksThatAlreadyMatchTheReplacement() {
        int[] states = new int[4096];
        Arrays.fill(states, 7);
        BitSet hidden = new BitSet();
        var original = ChunkOptimizer.compact(states, 0, DataPalette.createForChunk());
        hidden.set(0);
        assertNull(ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, original));
        assertEquals(0, hidden.cardinality());
    }

    @Test
    void compactsAVisibleSectionWithoutCreatingFakeBlocks() {
        int[] states = new int[4096];
        Arrays.fill(states, 8);
        states[0] = 7;
        int[] palette = java.util.stream.IntStream.range(7, 24).toArray();
        var oldStorage = new BitStorage(5, 4096);
        for (int i = 1; i < 4096; i++) oldStorage.set(i, 1);
        var original = new DataPalette(new ListPalette(5, palette), oldStorage, DataPalette.createForChunk().paletteType);
        BitSet hidden = new BitSet();

        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, original);

        assertEquals(4, result.storage.getBitsPerEntry());
        assertEquals(42, result.palette.idToState(0));
        assertEquals(0, hidden.cardinality());
        assertStates(states, 0, result);
        assertNull(ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, result));
    }

    @Test
    void localPalettePlacesFrequentVisibleStatesInLowSlots() {
        int[] states = new int[4096];
        Arrays.fill(states, 8);
        states[0] = 99;
        states[1] = 12;
        BitSet hidden = new BitSet();
        hidden.set(0);
        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, DataPalette.createForChunk());
        assertEquals(42, result.palette.idToState(0));
        assertEquals(8, result.palette.idToState(1));
        assertEquals(12, result.palette.idToState(2));
        assertEquals(0, result.storage.get(0));
        assertEquals(2, result.storage.get(1));
    }

    @Test
    void partiallyHiddenGlobalPaletteKeepsVisibleRegistryIds() {
        int[] states = new int[4096];
        for (int i = 0; i < states.length; i++) states[i] = 20000 + i % 257;
        var original = ChunkOptimizer.compact(states, 0, DataPalette.createForChunk());
        BitSet hidden = new BitSet();
        hidden.set(0, 2);
        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, original);
        assertInstanceOf(GlobalPalette.class, result.palette);
        assertEquals(0, result.get(0, 0, 0));
        assertEquals(0, result.get(1, 0, 0));
        assertEquals(20002, result.get(2, 0, 0));
        assertEquals(original.storage.getBitsPerEntry(), result.storage.getBitsPerEntry());
    }

    @Test
    void serializesEsuLocalPaletteFixture() {
        int[] states = new int[4096];
        Arrays.fill(states, 8);
        states[0] = 99;
        states[1] = 7;
        var original = ChunkOptimizer.compact(states, 0, DataPalette.createForChunk());
        BitSet hidden = new BitSet();
        hidden.set(0);
        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, original);

        // ESU gives index 0 to the fake state, index 1 to the most frequent visible state,
        // and index 2 to the other visible state. Paper 26.3 doesn't prefix storage with its length.
        ByteBuffer expected = ByteBuffer.allocate(5 + 256 * Long.BYTES);
        expected.put(new byte[]{4, 3, 42, 8, 7});
        expected.putLong(0x1111111111111120L);
        for (int word = 1; word < 256; word++) expected.putLong(0x1111111111111111L);
        assertArrayEquals(expected.array(), serialize(result));
    }

    @Test
    void serializesEsuFullyHiddenSectionAsASingleState() {
        int[] states = new int[4096];
        for (int i = 0; i < states.length; i++) states[i] = i % 17;
        var original = ChunkOptimizer.compact(states, 0, DataPalette.createForChunk());
        BitSet hidden = new BitSet();
        hidden.set(0, 4096);
        var result = ChunkOptimizer.compactHidden(states, 0, hidden, 42, true, original);

        assertArrayEquals(new byte[]{0, 42}, serialize(result));
    }

    private static byte[] serialize(DataPalette palette) {
        var buffer = new ByteArrayOutputStream();
        DataPalette.write(new NetStreamOutput(buffer), palette, false);
        return buffer.toByteArray();
    }

    @Test
    void checksWorldFloorAndAssumedNetherRoofWithoutReadingOutsideTheChunk() {
        boolean[] opaque = new boolean[8192];
        Arrays.fill(opaque, true);
        boolean[][] edges = new boolean[4][32 * 16];
        int floor = 5 + 5 * 16;
        assertFalse(ChunkOptimizer.surrounded(opaque, edges, floor, 5, 0, 5, false, false));
        assertTrue(ChunkOptimizer.surrounded(opaque, edges, floor, 5, 0, 5, true, false));
        int roof = 5 + 5 * 16 + 31 * 256;
        assertFalse(ChunkOptimizer.surrounded(opaque, edges, roof, 5, 31, 5, false, false));
        assertTrue(ChunkOptimizer.surrounded(opaque, edges, roof, 5, 31, 5, false, true));
    }

    @Test
    void edgeBlocksRequireTheCorrectLoadedNeighbor() {
        boolean[] opaque = new boolean[8192];
        Arrays.fill(opaque, true);
        boolean[][] edges = new boolean[4][32 * 16];
        int index = 256 + 5 * 16;
        assertFalse(ChunkOptimizer.surrounded(opaque, edges, index, 0, 1, 5, false, false));
        edges[0][16 + 5] = true;
        assertTrue(ChunkOptimizer.surrounded(opaque, edges, index, 0, 1, 5, false, false));
        opaque[index + 1] = false;
        assertFalse(ChunkOptimizer.surrounded(opaque, edges, index, 0, 1, 5, false, false));
    }

    @Test
    void changesNearChunkBordersAlsoRevealNeighboringMasks() {
        Set<Long> masks = Set.of(Chunk.getChunkKey(-1, 0));
        assertTrue(ChunkOptimizer.touchesMaskedChunk(masks, 0, 4, 2));
        assertFalse(ChunkOptimizer.touchesMaskedChunk(masks, 3, 4, 2));
    }

    @Test
    void sealedSingleBlockCanHideTheSurroundingWall() {
        boolean[] opaque = new boolean[4096];
        Arrays.fill(opaque, true);
        boolean[][] edges = new boolean[4][16 * 16];
        for (boolean[] edge : edges) Arrays.fill(edge, true);
        int hole = 8 + 8 * 16 + 8 * 256;
        opaque[hole] = false;
        BitSet baseline = ChunkOptimizer.findInvisible(opaque, edges, new BitSet(), 0, true, false, false);
        BitSet enhanced = ChunkOptimizer.findInvisible(opaque, edges, new BitSet(), 0, true, false, true);
        assertTrue(baseline.get(hole));
        assertFalse(baseline.get(hole + 1));
        assertTrue(enhanced.get(hole + 1));
        assertFalse(opaque[hole]);
    }

    @Test
    void singleBlockRuleLeavesTheWallVisibleWhenItOpensToTheCeiling() {
        boolean[] opaque = new boolean[4096];
        Arrays.fill(opaque, true);
        boolean[][] edges = new boolean[4][256];
        int hole = 8 + 8 * 16 + 8 * 256;
        opaque[hole] = false;
        opaque[hole + 512] = false;
        BitSet enhanced = ChunkOptimizer.findInvisible(opaque, edges, new BitSet(), 0, true, false, true);
        assertTrue(enhanced.get(hole));
        assertFalse(enhanced.get(hole + 1));
    }

    @Test
    void coveredLavaRequiresAContinuousPoolAcrossTheChunkEdge() {
        boolean[] opaque = new boolean[4096];
        Arrays.fill(opaque, true);
        boolean[][] edges = new boolean[4][256];
        boolean[][] lavaEdges = new boolean[4][256];
        int center = 8 * 16 + 8 * 256;
        int edge = 8 * 16 + 8;
        BitSet lava = new BitSet();
        lava.set(center);
        lava.set(center + 256);
        opaque[center] = false;
        opaque[center + 256] = false;
        lavaEdges[0][edge] = true;
        BitSet hidden = new BitSet();

        ChunkOptimizer.addCoveredLava(hidden, new BitSet(), opaque, edges, lava, lavaEdges, false);
        assertFalse(hidden.get(center));
        lavaEdges[0][edge + 16] = true;
        ChunkOptimizer.addCoveredLava(hidden, new BitSet(), opaque, edges, lava, lavaEdges, false);
        assertTrue(hidden.get(center));
        assertFalse(hidden.get(center + 256));
    }

    @Test
    void lavaCanHideSolidPoolFloorWithoutHidingExposedOrProtectedBlocks() {
        boolean[] opaque = new boolean[4096];
        Arrays.fill(opaque, true);
        boolean[][] edges = new boolean[4][256];
        int floor = 8 + 8 * 16 + 8 * 256;
        BitSet lava = new BitSet();
        lava.set(floor + 256, floor + 258);
        opaque[floor + 256] = false;
        opaque[floor + 257] = false;
        BitSet protectedBlocks = new BitSet();
        protectedBlocks.set(floor + 1);
        BitSet hidden = new BitSet();

        ChunkOptimizer.addCoveredLava(hidden, protectedBlocks, opaque, edges, lava, edges, false);
        assertTrue(hidden.get(floor));
        assertFalse(hidden.get(floor + 1));
        assertFalse(hidden.get(floor + 256));

        hidden.clear();
        opaque[floor - 1] = false;
        ChunkOptimizer.addCoveredLava(hidden, protectedBlocks, opaque, edges, lava, edges, false);
        assertFalse(hidden.get(floor));
    }

    private void assertStates(int[] expected, int start, DataPalette actual) {
        for (int i = 0; i < 4096; i++) {
            assertEquals(expected[start + i], actual.get(i & 15, i >>> 8, (i >>> 4) & 15));
        }
    }
}
