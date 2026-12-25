package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.common.CropSyncState;
import com.mlc.mlc.ClientHandshake;
import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 基于 {@code mlc:bridge} 协议的纯客户端作物渲染同步器（服务端 0 实体）。
 */
public final class ClientBridgeCropRenderer implements CropRenderer {
    private static final int MAX_ENTRIES_PER_PACKET = 200;

    private final FarmService farmService;

    public ClientBridgeCropRenderer(FarmService farmService) {
        this.farmService = farmService;
    }

    @Override
    public void spawnOrUpdate(World world, CropInstance crop, CropDefinition definition) {
        if (world == null || definition == null) {
            return;
        }
        CropSyncState packet = CropSyncState.singleUpsert(
                crop.x(), crop.y(), crop.z(), definition.stageModelAt(crop.stage()));
        broadcastInFarmWorld(packet);
    }

    @Override
    public void remove(World world, int x, int y, int z) {
        if (world == null) {
            return;
        }
        broadcastInFarmWorld(CropSyncState.singleRemove(x, y, z));
    }

    public void syncAllTo(Player player, Collection<CropInstance> crops, CropRegistry registry) {
        ClientHandshake handshake = handshake();
        if (handshake == null || !handshake.isConnected(player)) {
            return;
        }
        List<CropSyncState.CropEntry> entries = new ArrayList<>(crops.size());
        for (CropInstance crop : crops) {
            CropDefinition def = registry.get(crop.cropId());
            if (def != null) {
                entries.add(new CropSyncState.CropEntry(
                        crop.x(), crop.y(), crop.z(), def.stageModelAt(crop.stage())));
            }
        }
        if (entries.isEmpty()) {
            handshake.send(player, CropSyncState.emptyClear());
            return;
        }
        for (int i = 0; i < entries.size(); i += MAX_ENTRIES_PER_PACKET) {
            int end = Math.min(entries.size(), i + MAX_ENTRIES_PER_PACKET);
            boolean clear = (i == 0);
            handshake.send(player, new CropSyncState(clear, entries.subList(i, end), List.of()));
        }
    }

    public void clearFor(Player player) {
        ClientHandshake handshake = handshake();
        if (handshake != null && handshake.isConnected(player)) {
            handshake.send(player, CropSyncState.emptyClear());
        }
    }

    private void broadcastInFarmWorld(CropSyncState packet) {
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

    private ClientHandshake handshake() {
        if (Mlc.instance instanceof Mlc mlc) {
            return mlc.clientHandshake();
        }
        return null;
    }
}
