package com.mlc.network;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.chunk.BaseChunk;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.DataPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.GlobalPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.ListPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.SingletonPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.storage.BitStorage;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUnloadChunk;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.logging.Level;

final class ChunkOptimizer {
    private final Predicate<UUID> allowed;

    ChunkOptimizer(Predicate<UUID> allowed) {
        this.allowed = allowed;
    }

    private final Map<UUID, View> views = new ConcurrentHashMap<>();
    private final Map<ClientVersion, Map<Integer, Boolean>> occlusion = new ConcurrentHashMap<>();
    private volatile NetworkSettings.Chunks settings;
    private volatile Map<List<Material>, int[]> nativeFillCache = Map.of();
    private final LongAdder optimizedChunks = new LongAdder();
    private final LongAdder revealedBlocks = new LongAdder();
    private final LongAdder resentChunks = new LongAdder();
    private final ChunkResender resender = new ChunkResender();

    record Stats(long optimizedChunks, long revealedBlocks, long resentChunks) {}

    Stats stats() {
        return new Stats(optimizedChunks.sum(), revealedBlocks.sum(), resentChunks.sum());
    }

    private record Position(int x, int y, int z) {}
    private static final class Mask {
        private final int minimumY;
        private final BitSet hidden;
        private int revealed;

        Mask(int minimumY, BitSet hidden) {
            this.minimumY = minimumY;
            this.hidden = hidden;
        }

        int minimumY() { return minimumY; }
        BitSet hidden() { return hidden; }
    }

    private static final class View {
        final Map<Long, Mask> masks = new HashMap<>();
        final Set<Position> updates = new HashSet<>();
        final Map<Position, Mask> revealRetries = new HashMap<>();
        final Set<Long> fullChunks = new HashSet<>();
        final Map<Long, Mask> resendRetries = new HashMap<>();
        volatile boolean pending;
        boolean revealPosition;
        volatile UUID worldId;

        View(Player player) {
            this.worldId = player.getWorld().getUID();
        }
    }

    void configure(NetworkSettings.Chunks settings) {
        this.settings = settings;
        if (settings.enabled()) {
            ChunkEdges.rebuildCache(settings.nonInvisibleBlocks());
            Map<List<Material>, int[]> fillIds = new HashMap<>();
            cacheFills(fillIds, settings.overworld());
            cacheFills(fillIds, settings.nether());
            cacheFills(fillIds, settings.end());
            for (var entry : settings.worldFills().values()) {
                cacheFills(fillIds, entry);
            }
            nativeFillCache = Map.copyOf(fillIds);
        }
    }

    private static void cacheFills(Map<List<Material>, int[]> cache, List<Material> materials) {
        if (cache.containsKey(materials)) return;
        int[] ids = new int[materials.size()];
        for (int i = 0; i < materials.size(); i++) {
            var blockData = materials.get(i).createBlockData();
            ids[i] = net.minecraft.world.level.block.Block.getId(((CraftBlockData) blockData).getState());
        }
        cache.put(materials, ids);
    }

    void add(Player player) {
        UUID id = player.getUniqueId();
        // 登录和跨世界都会进入这里。没有视图时，区块包和后续方块更新都保持原样。
        if (!allowed.test(id)) {
            views.remove(id);
            return;
        }
        views.put(id, new View(player));
    }

    void onWorldChanged(Player player) {
        View view = views.get(player.getUniqueId());
        if (view == null) {
            add(player);
            return;
        }
        UUID currentWorld = player.getWorld().getUID();
        synchronized (view) {
            if (!currentWorld.equals(view.worldId)) {
                clearViewState(view, currentWorld);
            }
        }
    }

    void remove(UUID player) {
        views.remove(player);
    }

    private static void clearViewState(View view, UUID nextWorldId) {
        view.masks.clear();
        view.updates.clear();
        view.revealRetries.clear();
        view.fullChunks.clear();
        view.resendRetries.clear();
        view.pending = false;
        view.revealPosition = false;
        view.worldId = nextWorldId;
    }

    void send(PacketSendEvent event) {
        View view = views.get(event.getUser().getUUID());
        if (view == null) return;
        var type = event.getPacketType();
        synchronized (view) {
            if (type == PacketType.Play.Server.RESPAWN) {
                clearViewState(view, null);
            } else if (type == PacketType.Play.Server.UNLOAD_CHUNK && !view.masks.isEmpty()) {
                var packet = new WrapperPlayServerUnloadChunk(event);
                long key = Chunk.getChunkKey(packet.getChunkX(), packet.getChunkZ());
                view.masks.remove(key);
                view.fullChunks.remove(key);
                view.resendRetries.remove(key);
            } else if (type == PacketType.Play.Server.CHUNK_DATA) {
                if (settings.enabled() || !view.masks.isEmpty()) rewrite(event, view);
            } else if (!view.masks.isEmpty() && type == PacketType.Play.Server.BLOCK_CHANGE) {
                var packet = new WrapperPlayServerBlockChange(event);
                var pos = packet.getBlockPosition();
                changed(view, pos.x, pos.y, pos.z, packet.getBlockId(), event.getUser().getPacketVersion());
            } else if (!view.masks.isEmpty() && type == PacketType.Play.Server.MULTI_BLOCK_CHANGE) {
                for (var block : new WrapperPlayServerMultiBlockChange(event).getBlocks()) {
                    changed(view, block.getX(), block.getY(), block.getZ(), block.getBlockId(),
                        event.getUser().getPacketVersion());
                }
            }
        }
    }

    private void rewrite(PacketSendEvent event, View view) {
        var packet = new WrapperPlayServerChunkData(event);
        var column = packet.getColumn();
        long key = Chunk.getChunkKey(column.getX(), column.getZ());
        view.masks.remove(key);
        view.resendRetries.remove(key);
        if (view.fullChunks.remove(key)) {
            event.getTasksAfterSend().add(() -> {
                if (!event.isCancelled()) resentChunks.increment();
            });
            return;
        }
        NetworkSettings.Chunks config = settings;
        if (!config.enabled()) return;
        if (!(event.getPlayer() instanceof CraftPlayer craftPlayer)) return;
        World world = craftPlayer.getHandle().level().getWorld();
        if (!world.getUID().equals(view.worldId)) {
            clearViewState(view, world.getUID());
        }

        BaseChunk[] sections = column.getChunks();
        if (sections == null || sections.length == 0) return;
        ClientVersion version = event.getUser().getPacketVersion();
        boolean nativeVersion = version == PacketEvents.getAPI().getServerManager().getVersion().toClientVersion();
        int minY = world.getMinHeight();
        var fills = config.fills(world.getName(), world.getEnvironment());
        int[] nativeFills = nativeVersion ? nativeFillCache.get(fills) : null;

        int size = sections.length * 4096;
        int[] states = new int[size];
        boolean[] opaque = new boolean[size];
        Map<Integer, Boolean> columnOcclusion = nativeVersion ? null : new HashMap<>();
        IntPredicate classify = nativeVersion
            ? id -> ChunkEdges.classifyStateId(id) == ChunkEdges.SOLID
            : state -> columnOcclusion.computeIfAbsent(state, id -> isOpaque(version, id, config.nonInvisibleBlocks()));
        for (int section = 0; section < sections.length; section++) {
            if (!(sections[section] instanceof Chunk_v1_18 data)) return;
            readSection(data.getChunkData(), section * 4096, states, opaque, classify);
        }

        BitSet protectedBlocks = new BitSet();
        if (column.getTileEntities() != null) {
            for (var tile : column.getTileEntities()) {
                int index = index(tile.getX(), tile.getY() - minY, tile.getZ());
                if (index >= 0 && index < size) protectedBlocks.set(index);
            }
        }
        BitSet hidden = new BitSet();
        DataPalette[] replacement = new DataPalette[sections.length];
        int height = sections.length * 16;
        boolean[][] lavaEdges = config.lavaPool() ? new boolean[4][height * 16] : null;
        boolean[][] edges = ChunkEdges.read(world, column.getX(), column.getZ(),
            height, config.nonInvisibleBlocks(), lavaEdges);
        BitSet invisible = findInvisible(opaque, edges, protectedBlocks, minY,
            !config.checkMinimumHeight(), world.getEnvironment() == World.Environment.NETHER && !config.checkNetherRoof(),
            config.invisibleSingleBlock());
        if (lavaEdges != null) {
            BitSet lava = new BitSet(size);
            Map<Integer, Boolean> lavaStates = nativeVersion ? null : new HashMap<>();
            for (int i = 0; i < size; i++) {
                if (opaque[i]) continue;
                boolean isLava = nativeVersion
                    ? ChunkEdges.classifyStateId(states[i]) == ChunkEdges.LAVA
                    : lavaStates.computeIfAbsent(states[i], id -> {
                        var state = WrappedBlockState.getByGlobalId(version, id, false);
                        return state != null && state.getType() == StateTypes.LAVA;
                    });
                if (isLava) lava.set(i);
            }
            addCoveredLava(invisible, protectedBlocks, opaque, edges, lava, lavaEdges,
                !config.checkMinimumHeight());
        }
        boolean rewritten = false;
        for (int section = 0; section < sections.length; section++) {
            DataPalette original = ((Chunk_v1_18) sections[section]).getChunkData();
            int start = section * 4096;
            int next = invisible.nextSetBit(start);
            boolean hasCandidates = next >= 0 && next < start + 4096;
            if (!hasCandidates && (original.palette instanceof SingletonPalette || original.palette instanceof GlobalPalette)) continue;
            BitSet candidates = hasCandidates ? invisible.get(start, start + 4096) : new BitSet();
            // A singleton can only be replaced without increasing its packet size if the whole section is hidden.
            if (original.palette instanceof SingletonPalette && candidates.cardinality() != 4096) continue;
            int fillId;
            if (nativeFills != null && nativeFills.length > 0) {
                fillId = nativeFills[ThreadLocalRandom.current().nextInt(nativeFills.length)];
            } else {
                Material material = fills.get(ThreadLocalRandom.current().nextInt(fills.size()));
                var fill = WrappedBlockState.getByString(version, material.getKey().toString(), false);
                if (fill == null) continue;
                fillId = fill.getGlobalId();
            }
            replacement[section] = compactHidden(states, start, candidates, fillId,
                config.enhancedAntiXray(), original, classify);
            if (replacement[section] == null) continue;
            rewritten = true;
            for (int i = candidates.nextSetBit(0); i >= 0; i = candidates.nextSetBit(i + 1)) {
                hidden.set(start + i);
            }
        }

        if (!rewritten) return;
        for (int i = 0; i < sections.length; i++) {
            if (replacement[i] == null) continue;
            DataPalette data = ((Chunk_v1_18) sections[i]).getChunkData();
            data.palette = replacement[i].palette;
            data.storage = replacement[i].storage;
        }
        if (!hidden.isEmpty()) view.masks.put(key, new Mask(minY, hidden));
        optimizedChunks.increment();
        event.markForReEncode(true);
    }

    static void readSection(DataPalette data, int start, int[] states, boolean[] opaque, IntPredicate classify) {
        var palette = data.palette;
        if (palette instanceof SingletonPalette) {
            int state = palette.idToState(0);
            Arrays.fill(states, start, start + 4096, state);
            Arrays.fill(opaque, start, start + 4096, classify.test(state));
            return;
        }

        var storage = data.storage;
        if (palette instanceof GlobalPalette) {
            for (int i = 0; i < 4096; i++) {
                int state = storage.get(i);
                states[start + i] = state;
                opaque[start + i] = classify.test(state);
            }
            return;
        }

        int[] paletteStates = new int[palette.size()];
        boolean[] paletteOpaque = new boolean[paletteStates.length];
        for (int id = 0; id < paletteStates.length; id++) {
            int state = palette.idToState(id);
            paletteStates[id] = state;
            paletteOpaque[id] = classify.test(state);
        }
        for (int i = 0; i < 4096; i++) {
            int id = storage.get(i);
            states[start + i] = paletteStates[id];
            opaque[start + i] = paletteOpaque[id];
        }
    }

    static void addCoveredLava(BitSet invisible, BitSet protectedBlocks, boolean[] opaque, boolean[][] edges,
                               BitSet lava, boolean[][] lavaEdges, boolean hideBottom) {
        // A lava block covers the position immediately below it, including solid pool floors.
        for (int above = lava.nextSetBit(256); above >= 0; above = lava.nextSetBit(above + 1)) {
            int i = above - 256;
            if (protectedBlocks.get(i)) continue;
            int x = i & 15;
            int z = (i >>> 4) & 15;
            int slice = (i >>> 8) * 16;
            if ((i < 256 ? hideBottom : opaque[i - 256] || lava.get(i))
                    && coveredSide(opaque, lava, edges, lavaEdges, 0, slice + z, i - 1, x == 0)
                    && coveredSide(opaque, lava, edges, lavaEdges, 1, slice + z, i + 1, x == 15)
                    && coveredSide(opaque, lava, edges, lavaEdges, 2, slice + x, i - 16, z == 0)
                    && coveredSide(opaque, lava, edges, lavaEdges, 3, slice + x, i + 16, z == 15)) {
                invisible.set(i);
            }
        }
    }

    private static boolean coveredSide(boolean[] opaque, BitSet lava, boolean[][] edges, boolean[][] lavaEdges,
                                       int side, int edgeIndex, int neighbor, boolean acrossEdge) {
        if (acrossEdge) {
            return edges[side][edgeIndex] || (lavaEdges[side][edgeIndex] && lavaEdges[side][edgeIndex + 16]);
        }
        return opaque[neighbor] || lava.get(neighbor + 256);
    }

    static BitSet findInvisible(boolean[] opaque, boolean[][] edges, BitSet protectedBlocks, int minY,
                                boolean hideBottom, boolean hideNetherRoof, boolean singleBlock) {
        BitSet invisible = findInvisible(opaque, edges, protectedBlocks, minY, hideBottom, hideNetherRoof);
        if (!singleBlock) return invisible;
        boolean[] effective = null;
        for (int i = invisible.previousSetBit(opaque.length - 257); i >= 256; i = invisible.previousSetBit(i - 1)) {
            if (opaque[i] || invisible.get(i - 256) || !hasUpperCover(opaque, invisible, i + 256)) continue;
            int x = i & 15;
            int z = (i >>> 4) & 15;
            if ((x > 0 && !hasUpperCover(opaque, invisible, i - 1))
                    || (x < 15 && !hasUpperCover(opaque, invisible, i + 1))
                    || (z > 0 && !hasUpperCover(opaque, invisible, i - 16))
                    || (z < 15 && !hasUpperCover(opaque, invisible, i + 16))) continue;
            if (effective == null) effective = opaque.clone();
            effective[i] = true;
        }
        return effective == null ? invisible : findInvisible(effective, edges, protectedBlocks, minY, hideBottom, hideNetherRoof);
    }

    private static boolean hasUpperCover(boolean[] opaque, BitSet invisible, int index) {
        return !invisible.get(index) && index + 256 < opaque.length && opaque[index + 256];
    }

    private static BitSet findInvisible(boolean[] opaque, boolean[][] edges, BitSet protectedBlocks,
                                        int minY, boolean hideBottom, boolean hideNetherRoof) {
        BitSet result = new BitSet(opaque.length);
        for (int i = 0; i < opaque.length; i++) {
            int x = i & 15;
            int z = (i >>> 4) & 15;
            int y = i >>> 8;
            if (!protectedBlocks.get(i) && surrounded(opaque, edges, i, x, y, z, hideBottom,
                    hideNetherRoof && minY + y == 127)) result.set(i);
        }
        return result;
    }

    static boolean surrounded(boolean[] opaque, boolean[][] edges, int index, int x, int y, int z,
                              boolean hideBottom, boolean hideTop) {
        return (x == 0 ? edges[0][y * 16 + z] : opaque[index - 1])
            && (x == 15 ? edges[1][y * 16 + z] : opaque[index + 1])
            && (z == 0 ? edges[2][y * 16 + x] : opaque[index - 16])
            && (z == 15 ? edges[3][y * 16 + x] : opaque[index + 16])
            && (y == 0 ? hideBottom : opaque[index - 256])
            && (hideTop || (index + 256 < opaque.length && opaque[index + 256]));
    }

    /** Replaces candidates without increasing the palette width needed by visible states.
     * The candidate set is reduced to positions whose original state actually changed. */
    static DataPalette compactHidden(int[] states, int start, BitSet candidates, int fill,
                                     boolean enhanced, DataPalette original, IntPredicate opaque) {
        if (!opaque.test(fill)) {
            candidates.clear();
            return null;
        }
        if (candidates.cardinality() == 4096) {
            clearUnchanged(states, start, candidates, fill);
            return singletonReplacement(original, fill);
        }
        if (original.palette instanceof GlobalPalette) {
            // Global entries are registry IDs, so leaving an entry at zero sends air.
            clearUnchanged(states, start, candidates, fill);
            if (candidates.isEmpty()) return null;
            var storage = new BitStorage(original.storage.getBitsPerEntry(), 4096);
            for (int i = 0; i < 4096; i++) {
                storage.set(i, candidates.get(i) ? fill : states[start + i]);
            }
            return new DataPalette(original.palette, storage, original.paletteType);
        }

        Map<Integer, Integer> visible = new LinkedHashMap<>();
        // Use the original palette order to break frequency ties.
        for (int i = 0; i < original.palette.size(); i++) visible.put(original.palette.idToState(i), 0);
        for (int i = 0; i < 4096; i++) {
            if (!candidates.get(i)) visible.merge(states[start + i], 1, Integer::sum);
        }
        int[] ordered = visible.entrySet().stream().filter(entry -> entry.getValue() > 0)
            .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
            .mapToInt(Map.Entry::getKey).toArray();
        int count = ordered.length;
        int bits = Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(count - 1));
        boolean addFill = enhanced && count > 1 && count < (1 << bits) && visible.getOrDefault(fill, 0) == 0;
        int substitute = fill;
        if (!addFill && (!enhanced || visible.getOrDefault(fill, 0) == 0)) {
            substitute = Arrays.stream(ordered).filter(opaque).findFirst().orElse(-1);
            if (substitute < 0) {
                candidates.clear();
                return null;
            }
        }
        if (count == 1) {
            clearUnchanged(states, start, candidates, substitute);
            return singletonReplacement(original, substitute);
        }
        int offset = addFill ? 1 : 0;
        int[] palette = new int[count + offset];
        System.arraycopy(ordered, 0, palette, offset, count);
        if (addFill) palette[0] = substitute;
        Map<Integer, Integer> ids = new HashMap<>();
        for (int i = 0; i < palette.length; i++) ids.put(palette[i], i);
        int substituteId = ids.get(substitute);
        var storage = new BitStorage(bits, 4096);
        for (int i = 0; i < 4096; i++) {
            storage.set(i, candidates.get(i) ? substituteId : ids.get(states[start + i]));
        }
        clearUnchanged(states, start, candidates, substitute);
        if (candidates.isEmpty() && original.storage instanceof BitStorage oldStorage
                && oldStorage.getBitsPerEntry() == bits && original.palette.size() == palette.length
                && Arrays.equals(storage.getData(), oldStorage.getData())) {
            boolean samePalette = true;
            for (int i = 0; i < palette.length; i++) {
                if (original.palette.idToState(i) != palette[i]) {
                    samePalette = false;
                    break;
                }
            }
            if (samePalette) return null;
        }
        return new DataPalette(new ListPalette(bits, palette), storage, original.paletteType);
    }

    private static DataPalette singletonReplacement(DataPalette original, int state) {
        if (original.palette instanceof SingletonPalette && original.palette.idToState(0) == state) return null;
        return new DataPalette(new SingletonPalette(state), null, original.paletteType);
    }

    private static void clearUnchanged(int[] states, int start, BitSet candidates, int substitute) {
        for (int i = candidates.nextSetBit(0); i >= 0; i = candidates.nextSetBit(i + 1)) {
            if (states[start + i] == substitute) candidates.clear(i);
        }
    }

    static DataPalette compact(int[] states, int start, DataPalette original) {
        Map<Integer, Integer> ids = new LinkedHashMap<>();
        for (int i = 0; i < 4096; i++) {
            int state = states[start + i];
            if (!ids.containsKey(state)) ids.put(state, ids.size());
        }
        int count = ids.size();
        if (count == 1) return new DataPalette(new SingletonPalette(states[start]), null, original.paletteType);
        boolean global = count > 256;
        int bits = global ? GlobalPalette.BITS_PER_ENTRY : Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(count - 1));
        if (global) bits = Math.max(bits, Integer.SIZE - Integer.numberOfLeadingZeros(ids.keySet().stream().mapToInt(i -> i).max().orElseThrow()));
        BitStorage storage = new BitStorage(bits, 4096);
        for (int i = 0; i < 4096; i++) {
            int state = states[start + i];
            storage.set(i, global ? state : ids.get(state));
        }
        return new DataPalette(global ? GlobalPalette.INSTANCE : new ListPalette(bits, ids.keySet().stream().mapToInt(i -> i).toArray()),
            storage, original.paletteType);
    }

    private boolean isOpaque(ClientVersion version, int id) {
        return occlusion.computeIfAbsent(version, ignored -> new ConcurrentHashMap<>()).computeIfAbsent(id, stateId -> {
            if (version == PacketEvents.getAPI().getServerManager().getVersion().toClientVersion()) {
                var state = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.byId(stateId);
                return state != null && ChunkEdges.blocksView(state);
            }
            var wrapped = WrappedBlockState.getByGlobalId(version, stateId, false);
            if (wrapped == null) return false;
            String state = wrapped.toString();
            int properties = state.indexOf('[');
            Material type = Material.matchMaterial(properties < 0 ? state : state.substring(0, properties));
            if (type == null || !type.isOccluding() || type.hasGravity()) return false;
            try {
                return Bukkit.createBlockData(state) instanceof CraftBlockData blockData
                    && ChunkEdges.blocksView(blockData.getState());
            } catch (IllegalArgumentException ignored) {
                return false;
            }
        });
    }

    private boolean isOpaque(ClientVersion version, int id, Set<Material> overrides) {
        if (version == PacketEvents.getAPI().getServerManager().getVersion().toClientVersion()) {
            return ChunkEdges.classifyStateId(id) == ChunkEdges.SOLID;
        }
        if (!isOpaque(version, id)) return false;
        if (overrides.isEmpty()) return true;
        var wrapped = WrappedBlockState.getByGlobalId(version, id, false);
        if (wrapped == null) return false;
        String state = wrapped.toString();
        int properties = state.indexOf('[');
        Material material = Material.matchMaterial(properties < 0 ? state : state.substring(0, properties));
        return material != null && !overrides.contains(material);
    }

    private void changed(View view, int x, int y, int z, int stateId, ClientVersion version) {
        Mask mask = view.masks.get(Chunk.getChunkKey(x >> 4, z >> 4));
        if (mask != null && y >= mask.minimumY()) mask.hidden().clear(index(x, y - mask.minimumY(), z));
        var config = settings;
        if (!isOpaque(version, stateId, config.nonInvisibleBlocks())
            && (mask != null || touchesMaskedChunk(view.masks.keySet(), x, z, config.radius()))) {
            view.updates.add(new Position(x, y, z));
            view.pending = true;
        }
    }

    Runnable diggingReveal(Player player, int x, int y, int z) {
        UUID id = player.getUniqueId();
        View view = views.get(id);
        if (view == null) return null;
        synchronized (view) {
            if (!touchesMaskedChunk(view.masks.keySet(), x, z, settings.radius())) return null;
        }
        return () -> {
            if (views.get(id) != view || !player.isOnline() || !settings.enabled()) return;
            if (settings.updateOnLegalInteractOnly()) {
                var eye = player.getEyeLocation();
                double dx = eye.getX() - x;
                double dy = eye.getY() - y;
                double dz = eye.getZ() - z;
                if (dx * dx + dy * dy + dz * dz > 36) return;
            }
            reveal(player, x, y, z);
        };
    }

    static boolean touchesMaskedChunk(Set<Long> masks, int x, int z, int radius) {
        for (int chunkX = (x - radius) >> 4; chunkX <= (x + radius) >> 4; chunkX++) {
            for (int chunkZ = (z - radius) >> 4; chunkZ <= (z + radius) >> 4; chunkZ++) {
                if (masks.contains(Chunk.getChunkKey(chunkX, chunkZ))) return true;
            }
        }
        return false;
    }

    void reveal(Player player, int x, int y, int z) {
        View view = views.get(player.getUniqueId());
        if (view == null || !player.getWorld().getUID().equals(view.worldId)) return;
        Map<Position, BlockState> output = new LinkedHashMap<>();
        synchronized (view) {
            collectNear(player.getWorld(), view, new Position(x, y, z), output);
            sendReveals(player, view, output, true);
        }
    }

    void revealPositionAfterSend(PacketSendEvent event) {
        UUID id = event.getUser().getUUID();
        View view = views.get(id);
        if (view == null) return;
        event.getTasksAfterSend().add(() -> {
            synchronized (view) {
                if (event.isCancelled() || views.get(id) != view || !settings.enabled()) return;
                view.revealPosition = true;
                view.pending = true;
            }
        });
    }

    void tick(Player player) {
        View view = views.get(player.getUniqueId());
        World world = player.getWorld();
        if (view == null || !view.pending || !world.getUID().equals(view.worldId)) return;
        Map<Position, BlockState> output = new LinkedHashMap<>();
        Map<Position, BlockState> retryOutput = new LinkedHashMap<>();
        synchronized (view) {
            if (!view.resendRetries.isEmpty()) {
                var retries = Map.copyOf(view.resendRetries);
                view.resendRetries.clear();
                for (var retry : retries.entrySet()) {
                    var config = settings;
                    long key = retry.getKey();
                    Mask mask = retry.getValue();
                    if (config.enabled() && config.resendThreshold() >= 0
                            && mask.revealed >= config.resendThreshold() && view.masks.get(key) == mask) {
                        resend(player, view, key, mask, false);
                    }
                }
            }
            for (var retry : view.revealRetries.entrySet()) {
                Position pos = retry.getKey();
                long key = Chunk.getChunkKey(pos.x() >> 4, pos.z() >> 4);
                if (view.masks.get(key) == retry.getValue() && world.isChunkLoaded(pos.x() >> 4, pos.z() >> 4)) {
                    collectBlock(world, retry.getValue(), pos.x(), pos.y(), pos.z(), retryOutput);
                }
            }
            view.revealRetries.clear();
            for (Position pos : view.updates) collectNear(world, view, pos, output);
            if (view.revealPosition) {
                var pos = player.getLocation();
                collectNear(world, view, new Position(pos.getBlockX(), pos.getBlockY(), pos.getBlockZ()), output);
                collectNear(world, view, new Position(pos.getBlockX(), pos.getBlockY() + 1, pos.getBlockZ()), output);
                view.revealPosition = false;
            }
            view.updates.clear();
            view.pending = false;
            retryOutput.keySet().removeAll(output.keySet());
            sendReveals(player, view, output, true);
            sendReveals(player, view, retryOutput, false);
        }
    }

    private void sendReveals(Player player, View view, Map<Position, BlockState> output, boolean retryOnError) {
        // The view lock keeps reveal counts tied to the masks used to collect these blocks.
        if (output.isEmpty()) return;
        var user = PacketEvents.getAPI().getPlayerManager().getUser(player);
        if (user == null) return;
        int threshold = settings.resendThreshold();
        Map<Vector3i, ArrayList<BlockState>> sections = new LinkedHashMap<>();
        for (BlockState block : output.values()) {
            var section = new Vector3i(block.getX() >> 4, block.getY() >> 4, block.getZ() >> 4);
            sections.computeIfAbsent(section, ignored -> new ArrayList<>()).add(block);
        }
        Map<Long, Integer> counts = new HashMap<>();
        for (var entry : sections.entrySet()) {
            var section = entry.getKey();
            long key = Chunk.getChunkKey(section.x, section.z);
            Mask mask = view.masks.get(key);
            if (mask == null) continue;
            var blocks = entry.getValue();
            try {
                sendRevealPacket(user, section, blocks);
            } catch (RuntimeException error) {
                if (retryOnError) {
                    for (BlockState block : blocks) {
                        view.revealRetries.put(new Position(block.getX(), block.getY(), block.getZ()), mask);
                    }
                    view.pending = true;
                } else {
                    player.getServer().getLogger().log(Level.WARNING, "MLC 无法补发区块方块 " + key, error);
                }
                continue;
            }
            for (BlockState block : blocks) {
                mask.hidden().clear(index(block.getX(), block.getY() - mask.minimumY(), block.getZ()));
            }
            revealedBlocks.add(blocks.size());
            if (threshold >= 0) counts.merge(key, blocks.size(), Integer::sum);
        }
        for (var entry : counts.entrySet()) {
            long key = entry.getKey();
            Mask mask = view.masks.get(key);
            if (mask == null || view.fullChunks.contains(key)) continue;
            mask.revealed += entry.getValue();
            if (mask.revealed >= threshold && !view.resendRetries.containsKey(key)) {
                resend(player, view, key, mask, true);
            }
        }
    }

    private void resend(Player player, View view, long key, Mask mask, boolean retryOnError) {
        if (!player.isChunkSent(key) || !view.fullChunks.add(key)) return;
        try {
            if (!resender.send(player, (int) key, (int) (key >>> 32))) view.fullChunks.remove(key);
        } catch (RuntimeException error) {
            view.fullChunks.remove(key);
            if (retryOnError) {
                view.resendRetries.put(key, mask);
                view.pending = true;
            } else {
                player.getServer().getLogger().log(Level.WARNING, "MLC 无法补发完整区块 " + key, error);
            }
        }
    }

    private static void sendRevealPacket(User user, Vector3i section, ArrayList<BlockState> blocks) {
        if (blocks.size() == 1) {
            var block = blocks.getFirst();
            user.sendPacketSilently(new WrapperPlayServerBlockChange(
                new Vector3i(block.getX(), block.getY(), block.getZ()), stateId(block)));
            return;
        }
        var encoded = new WrapperPlayServerMultiBlockChange.EncodedBlock[blocks.size()];
        for (int i = 0; i < encoded.length; i++) {
            var block = blocks.get(i);
            encoded[i] = new WrapperPlayServerMultiBlockChange.EncodedBlock(
                stateId(block), block.getX() & 15, block.getY() & 15, block.getZ() & 15);
        }
        user.sendPacketSilently(new WrapperPlayServerMultiBlockChange(section, true, encoded));
    }

    private static int stateId(BlockState block) {
        return net.minecraft.world.level.block.Block.getId(((CraftBlockData) block.getBlockData()).getState());
    }

    private void collectNear(World world, View view, Position center, Map<Position, BlockState> output) {
        int radius = settings.radius();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius + Math.abs(dx); dz <= radius - Math.abs(dx); dz++) {
                int x = center.x() + dx;
                int z = center.z() + dz;
                Mask mask = view.masks.get(Chunk.getChunkKey(x >> 4, z >> 4));
                if (mask == null || !world.isChunkLoaded(x >> 4, z >> 4)) continue;
                int yRadius = radius - Math.abs(dx) - Math.abs(dz);
                for (int y = Math.max(world.getMinHeight(), center.y() - yRadius); y <= center.y() + yRadius && y < world.getMaxHeight(); y++) {
                    collectBlock(world, mask, x, y, z, output);
                }
            }
        }
    }

    private static void collectBlock(World world, Mask mask, int x, int y, int z, Map<Position, BlockState> output) {
        int i = index(x, y - mask.minimumY(), z);
        if (i >= 0 && mask.hidden().get(i)) {
            output.computeIfAbsent(new Position(x, y, z), pos -> world.getBlockAt(pos.x(), pos.y(), pos.z()).getState());
        }
    }

    void restore(Player player) {
        View view = views.get(player.getUniqueId());
        World world = player.getWorld();
        if (view == null || !world.getUID().equals(view.worldId)) return;
        synchronized (view) {
            var masks = Map.copyOf(view.masks);
            view.masks.clear();
            view.updates.clear();
            view.revealRetries.clear();
            view.fullChunks.clear();
            view.resendRetries.clear();
            view.pending = false;
            view.revealPosition = false;
            Set<Long> sent = player.getSentChunkKeys();
            for (var entry : masks.entrySet()) {
                long key = entry.getKey();
                int x = ((int) key) << 4;
                int z = ((int) (key >>> 32)) << 4;
                if (!sent.contains(key) || !world.isChunkLoaded(x >> 4, z >> 4)) continue;
                var output = new ArrayList<BlockState>();
                Mask mask = entry.getValue();
                for (int i = mask.hidden().nextSetBit(0); i >= 0; i = mask.hidden().nextSetBit(i + 1)) {
                    int y = mask.minimumY() + (i >>> 8);
                    if (y >= world.getMinHeight() && y < world.getMaxHeight()) {
                        output.add(world.getBlockAt(x + (i & 15), y, z + ((i >>> 4) & 15)).getState());
                    }
                }
                if (!output.isEmpty()) {
                    player.sendBlockChanges(output);
                    revealedBlocks.add(output.size());
                }
            }
        }
    }

    private static int index(int x, int y, int z) {
        return (y << 8) | ((z & 15) << 4) | (x & 15);
    }
}
