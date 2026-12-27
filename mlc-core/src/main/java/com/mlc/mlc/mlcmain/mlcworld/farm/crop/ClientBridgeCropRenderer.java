package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.common.CropSyncState;
import com.mlc.mlc.ClientHandshake;
import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * 作物与耕地湿润度双轨渲染分发器（服务端 0 实体、0 额外方块写入）：
 * <ul>
 *   <li>已安装 {@code mlc-client} MOD 的玩家：走 {@code mlc:bridge} 协议纯客户端渲染。</li>
 *   <li>未安装 MOD 的原版玩家：走 {@link PacketEventsCropFallback} 虚拟发包兼容渲染。</li>
 * </ul>
 */
public final class ClientBridgeCropRenderer implements CropRenderer {
    private static final int MAX_ENTRIES_PER_PACKET = 200;

    private final FarmService farmService;
    private final CropDatabase database;
    private final PacketEventsCropFallback fallback;

    public ClientBridgeCropRenderer(JavaPlugin plugin, FarmService farmService,
                                    CropItemFactory itemFactory, CropDatabase database, CropRegistry registry) {
        this.farmService = farmService;
        this.database = database;
        this.fallback = new PacketEventsCropFallback(plugin, itemFactory, this, database, registry);
    }

    void shutdown() {
        fallback.shutdown();
    }

    boolean isFallbackViewer(Player player) {
        return player != null && farmService.isFarmWorld(player.getWorld()) && !isClientConnected(player);
    }

    @Override
    public void spawnOrUpdate(World world, CropInstance crop, CropDefinition definition) {
        if (world == null || definition == null) {
            return;
        }
        CropSyncState packet = CropSyncState.singleUpsert(
                crop.x(), crop.y(), crop.z(), definition.stageModelAt(crop.stage()), crop.watered());
        broadcastModded(packet);
        List<Player> unmodded = unmoddedViewers();
        if (!unmodded.isEmpty()) {
            fallback.broadcastUpsert(unmodded, crop, definition);
        }
    }

    @Override
    public void remove(World world, int x, int y, int z) {
        if (world == null) {
            return;
        }
        broadcastModded(CropSyncState.singleRemove(x, y, z));
        List<Player> unmodded = unmoddedViewers();
        if (!unmodded.isEmpty()) {
            boolean keepWet = database.isWateredFarmland(x, y, z);
            fallback.broadcastRemove(unmodded, x, y, z, keepWet);
        }
    }

    public void spawnOrUpdateSprinkler(World world, CropDatabase.SprinklerRecord rec) {
        if (world == null || rec == null) {
            return;
        }
        upsertStaticModel(rec.x(), rec.y(), rec.z(), rec.tier().placedModel());
    }

    void upsertStaticModel(int x, int y, int z, String model) {
        int baseY = y - 1;
        broadcastModded(CropSyncState.singleUpsert(x, baseY, z, model, false));
        List<Player> unmodded = unmoddedViewers();
        if (!unmodded.isEmpty()) {
            fallback.broadcastStaticModelUpsert(unmodded, x, baseY, z, model);
        }
    }

    public void removeStaticModel(World world, int x, int y, int z) {
        if (world == null) {
            return;
        }
        int baseY = y - 1;
        broadcastModded(CropSyncState.singleRemove(x, baseY, z));
        List<Player> unmodded = unmoddedViewers();
        if (!unmodded.isEmpty()) {
            fallback.broadcastStaticModelRemove(unmodded, x, baseY, z);
        }
    }

    public void upsertWatered(int x, int y, int z) {
        broadcastModded(CropSyncState.singleWateredUpsert(x, y, z));
        List<Player> unmodded = unmoddedViewers();
        if (!unmodded.isEmpty()) {
            fallback.broadcastMoisture(unmodded, x, y, z, true);
        }
    }

    // After untilling, vanilla already sends the actual dirt block. Never overwrite it with dry farmland.
    void forgetWateredSoil(int x, int y, int z) {
        broadcastModded(CropSyncState.singleWateredRemove(x, y, z));
    }

    public void removeWatered(int x, int y, int z) {
        forgetWateredSoil(x, y, z);
        List<Player> unmodded = unmoddedViewers();
        if (!unmodded.isEmpty()) {
            boolean keepWet = false;
            CropInstance crop = database.get(x, y, z);
            if (crop != null && crop.watered()) {
                keepWet = true;
            }
            if (!keepWet) {
                fallback.broadcastMoisture(unmodded, x, y, z, false);
            }
        }
    }

    public boolean isClientConnected(Player player) {
        ClientHandshake handshake = handshake();
        return handshake != null && handshake.isConnected(player);
    }

    public void syncAllTo(Player player, Collection<CropInstance> crops,
                          Collection<int[]> wateredPositions, CropRegistry registry) {
        ClientHandshake handshake = handshake();
        if (handshake == null || !handshake.isConnected(player)) {
            fallback.syncAllTo(player, crops, wateredPositions);
            return;
        }
        // 玩家完成 Mod 握手后清理可能提前发送的 PacketEvents 虚拟实体。
        fallback.clearFor(player, true);

        List<CropSyncState.CropEntry> entries = new ArrayList<>(crops.size());
        for (CropInstance crop : crops) {
            CropDefinition def = registry.get(crop.cropId());
            if (def != null) {
                entries.add(new CropSyncState.CropEntry(
                        crop.x(), crop.y(), crop.z(), def.stageModelAt(crop.stage()), crop.watered()));
            }
        }
        for (CropDatabase.StaticModel sp : database.staticModels(player.getWorld().getName())) {
            entries.add(new CropSyncState.CropEntry(
                    sp.x(), sp.y() - 1, sp.z(), sp.model(), false));
        }
        List<CropSyncState.CropPos> watered = new ArrayList<>(wateredPositions.size());
        for (int[] pos : wateredPositions) {
            watered.add(new CropSyncState.CropPos(pos[0], pos[1], pos[2]));
        }

        if (entries.isEmpty() && watered.isEmpty()) {
            handshake.send(player, CropSyncState.emptyClear());
            return;
        }

        boolean first = true;
        for (int i = 0; i < entries.size(); i += MAX_ENTRIES_PER_PACKET) {
            int end = Math.min(entries.size(), i + MAX_ENTRIES_PER_PACKET);
            handshake.send(player, new CropSyncState(first, entries.subList(i, end), List.of(), List.of(), List.of()));
            first = false;
        }
        for (int i = 0; i < watered.size(); i += MAX_ENTRIES_PER_PACKET) {
            int end = Math.min(watered.size(), i + MAX_ENTRIES_PER_PACKET);
            handshake.send(player, new CropSyncState(first, List.of(), List.of(), watered.subList(i, end), List.of()));
            first = false;
        }
    }

    public void clearFor(Player player) {
        ClientHandshake handshake = handshake();
        if (handshake != null && handshake.isConnected(player)) {
            handshake.send(player, CropSyncState.emptyClear());
        } else {
            fallback.clearFor(player, true);
        }
    }

    public void forgetViewer(UUID playerUuid) {
        fallback.forgetViewer(playerUuid);
    }

    private void broadcastModded(CropSyncState packet) {
        ClientHandshake handshake = handshake();
        if (handshake == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (farmService.isFarmWorld(player.getWorld()) && handshake.isConnected(player)) {
                handshake.send(player, packet);
            }
        }
    }

    private List<Player> unmoddedViewers() {
        ClientHandshake handshake = handshake();
        List<Player> viewers = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (farmService.isFarmWorld(player.getWorld())
                    && (handshake == null || !handshake.isConnected(player))) {
                viewers.add(player);
            }
        }
        return viewers;
    }

    private ClientHandshake handshake() {
        if (Mlc.instance instanceof Mlc mlc) {
            return mlc.clientHandshake();
        }
        return null;
    }
}
