package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 面向未安装 {@code mlc-client} MOD 的原版玩家的 PacketEvents 纯发包兼容渲染层：
 * <ul>
 *   <li>作物：虚拟 {@code ItemDisplay}（负实体 ID，服务端世界 0 实体）。</li>
 *   <li>耕地干/湿：虚拟 {@code BLOCK_CHANGE}（服务端区块 0 写入）。</li>
 * </ul>
 * 仅对 {@code !handshake.isConnected(player)} 且身处 {@code mlcworld} 的玩家发送。
 */
final class PacketEventsCropFallback {
    private static final double CENTER_Y_OFFSET = 1.4375;
    private static final int BILLBOARD_CONSTRAINTS_INDEX = 15;
    private static final byte BILLBOARD_FIXED = 0;
    private static final int ITEM_STACK_INDEX = 23;
    private static final int ITEM_DISPLAY_TRANSFORM_INDEX = 24;
    private static final byte TRANSFORM_NONE = 0;

    private final JavaPlugin plugin;
    private final CropItemFactory itemFactory;
    private final ClientBridgeCropRenderer parent;
    private final CropDatabase database;
    private final CropRegistry registry;

    private final AtomicInteger nextEntityId = new AtomicInteger(-3_000_000);
    private final Map<String, VirtualEntity> entityByPos = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> viewerSpawned = new ConcurrentHashMap<>();
    private final Map<String, com.github.retrooper.packetevents.protocol.item.ItemStack> itemCache = new ConcurrentHashMap<>();

    private volatile WrappedBlockState wetFarmlandState;
    private volatile WrappedBlockState dryFarmlandState;
    private final PacketListenerAbstract chunkListener;

    private record VirtualEntity(int id, UUID uuid) {
    }

    PacketEventsCropFallback(JavaPlugin plugin, CropItemFactory itemFactory,
                             ClientBridgeCropRenderer parent, CropDatabase database, CropRegistry registry) {
        this.plugin = plugin;
        this.itemFactory = itemFactory;
        this.parent = parent;
        this.database = database;
        this.registry = registry;
        this.chunkListener = new PacketListenerAbstract(PacketListenerPriority.NORMAL) {
            @Override
            public void onPacketSend(PacketSendEvent event) {
                if (event.getPacketType() == PacketType.Play.Server.BLOCK_CHANGE) {
                    if (!(event.getPlayer() instanceof Player player) || !parent.isFallbackViewer(player)) {
                        return;
                    }
                    WrapperPlayServerBlockChange bc = new WrapperPlayServerBlockChange(event);
                    if (bc.getBlockState().getType() != StateTypes.FARMLAND) {
                        return;
                    }
                    Vector3i pos = bc.getBlockPosition();
                    boolean shouldBeWet = isPositionWatered(pos.getX(), pos.getY(), pos.getZ());
                    if (shouldBeWet && bc.getBlockState().getMoisture() != 7) {
                        bc.setBlockState(wetState());
                        event.markForReEncode(true);
                    }
                    return;
                }
                if (event.getPacketType() != PacketType.Play.Server.CHUNK_DATA) {
                    return;
                }
                if (!(event.getPlayer() instanceof Player player)) {
                    return;
                }
                if (!parent.isFallbackViewer(player)) {
                    return;
                }
                WrapperPlayServerChunkData wrapper = new WrapperPlayServerChunkData(event);
                int cx = wrapper.getColumn().getX();
                int cz = wrapper.getColumn().getZ();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline() && parent.isFallbackViewer(player)) {
                        syncChunkTo(player, cx, cz);
                    }
                });
            }
        };
        PacketEvents.getAPI().getEventManager().registerListener(chunkListener);
    }

    void shutdown() {
        try {
            PacketEvents.getAPI().getEventManager().unregisterListener(chunkListener);
        } catch (RuntimeException ignored) {
        }
        viewerSpawned.clear();
        entityByPos.clear();
        itemCache.clear();
    }

    void clearFor(Player player, boolean sendDestroy) {
        Set<String> spawned = viewerSpawned.remove(player.getUniqueId());
        if (sendDestroy && spawned != null && !spawned.isEmpty()) {
            int[] ids = new int[spawned.size()];
            int i = 0;
            for (String posKey : spawned) {
                VirtualEntity ve = entityByPos.get(posKey);
                if (ve != null) {
                    ids[i++] = ve.id();
                }
            }
            if (i > 0) {
                int[] trimmed = i == ids.length ? ids : java.util.Arrays.copyOf(ids, i);
                PacketEvents.getAPI().getPlayerManager().sendPacket(player,
                        new WrapperPlayServerDestroyEntities(trimmed));
            }
        }
    }

    void forgetViewer(UUID playerUuid) {
        viewerSpawned.remove(playerUuid);
    }

    void syncAllTo(Player player, Collection<CropInstance> crops, Collection<int[]> wateredPositions) {
        clearFor(player, true);
        Set<String> spawned = ConcurrentHashMap.newKeySet();
        viewerSpawned.put(player.getUniqueId(), spawned);

        for (CropInstance crop : crops) {
            CropDefinition def = registry.get(crop.cropId());
            if (def == null) {
                continue;
            }
            if (player.getWorld().isChunkLoaded(crop.x() >> 4, crop.z() >> 4)) {
                sendCropUpsert(player, crop, def, spawned);
            }
        }
        for (CropDatabase.StaticModel sp : database.staticModels(player.getWorld().getName())) {
            if (player.getWorld().isChunkLoaded(sp.x() >> 4, sp.z() >> 4)) {
                sendStaticModelUpsert(player, sp.x(), sp.y() - 1, sp.z(), sp.model(), spawned);
            }
        }
        for (int[] pos : wateredPositions) {
            if (player.getWorld().isChunkLoaded(pos[0] >> 4, pos[2] >> 4)) {
                sendMoisture(player, pos[0], pos[1], pos[2], true);
            }
        }
    }

    private void syncChunkTo(Player player, int chunkX, int chunkZ) {
        Set<String> spawned = viewerSpawned.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet());
        for (CropInstance crop : database.all()) {
            if ((crop.x() >> 4) != chunkX || (crop.z() >> 4) != chunkZ) {
                continue;
            }
            CropDefinition def = registry.get(crop.cropId());
            if (def != null) {
                // 区块重新下发后客户端旧实体已失效，直接重置状态并重新发送。
                spawned.remove(crop.posKey());
                sendCropUpsert(player, crop, def, spawned);
            }
        }
        for (CropDatabase.StaticModel sp : database.staticModels(player.getWorld().getName())) {
            if ((sp.x() >> 4) == chunkX && (sp.z() >> 4) == chunkZ) {
                int baseY = sp.y() - 1;
                spawned.remove(CropInstance.keyOf(sp.x(), baseY, sp.z()));
                sendStaticModelUpsert(player, sp.x(), baseY, sp.z(), sp.model(), spawned);
            }
        }
        for (int[] pos : database.wateredFarmlandPositions()) {
            if ((pos[0] >> 4) == chunkX && (pos[2] >> 4) == chunkZ) {
                sendMoisture(player, pos[0], pos[1], pos[2], true);
            }
        }
    }

    void broadcastUpsert(Collection<Player> viewers, CropInstance crop, CropDefinition def) {
        for (Player viewer : viewers) {
            Set<String> spawned = viewerSpawned.computeIfAbsent(viewer.getUniqueId(), k -> ConcurrentHashMap.newKeySet());
            sendCropUpsert(viewer, crop, def, spawned);
        }
    }

    void broadcastRemove(Collection<Player> viewers, int x, int y, int z, boolean keepWet) {
        String key = CropInstance.keyOf(x, y, z);
        VirtualEntity ve = entityByPos.get(key);
        for (Player viewer : viewers) {
            Set<String> spawned = viewerSpawned.get(viewer.getUniqueId());
            if (spawned != null && spawned.remove(key) && ve != null) {
                PacketEvents.getAPI().getPlayerManager().sendPacket(viewer,
                        new WrapperPlayServerDestroyEntities(ve.id()));
            }
            if (!keepWet) {
                sendMoisture(viewer, x, y, z, false);
            }
        }
    }

    void broadcastStaticModelUpsert(Collection<Player> viewers, int x, int y, int z, String modelKey) {
        for (Player viewer : viewers) {
            Set<String> spawned = viewerSpawned.computeIfAbsent(viewer.getUniqueId(), k -> ConcurrentHashMap.newKeySet());
            sendStaticModelUpsert(viewer, x, y, z, modelKey, spawned);
        }
    }

    void broadcastStaticModelRemove(Collection<Player> viewers, int x, int y, int z) {
        String key = CropInstance.keyOf(x, y, z);
        VirtualEntity ve = entityByPos.get(key);
        for (Player viewer : viewers) {
            Set<String> spawned = viewerSpawned.get(viewer.getUniqueId());
            if (spawned != null && spawned.remove(key) && ve != null) {
                PacketEvents.getAPI().getPlayerManager().sendPacket(viewer,
                        new WrapperPlayServerDestroyEntities(ve.id()));
            }
        }
    }

    private void sendStaticModelUpsert(Player viewer, int x, int y, int z, String modelKey, Set<String> spawned) {
        String posKey = CropInstance.keyOf(x, y, z);
        VirtualEntity ve = entityByPos.computeIfAbsent(posKey,
                k -> new VirtualEntity(nextEntityId.getAndDecrement(), UUID.randomUUID()));
        var modelItem = resolvePacketItem(modelKey);
        var packets = PacketEvents.getAPI().getPlayerManager();

        if (spawned.add(posKey)) {
            packets.sendPacket(viewer, new WrapperPlayServerSpawnEntity(
                    ve.id(),
                    Optional.of(ve.uuid()),
                    EntityTypes.ITEM_DISPLAY,
                    new Vector3d(x + 0.5, y + CENTER_Y_OFFSET, z + 0.5),
                    0.0f, 0.0f, 0.0f, 0,
                    Optional.of(Vector3d.zero())
            ));
            packets.sendPacket(viewer, new WrapperPlayServerEntityMetadata(ve.id(), List.of(
                    new EntityData<>(BILLBOARD_CONSTRAINTS_INDEX, EntityDataTypes.BYTE, BILLBOARD_FIXED),
                    new EntityData<>(ITEM_STACK_INDEX, EntityDataTypes.ITEMSTACK, modelItem),
                    new EntityData<>(ITEM_DISPLAY_TRANSFORM_INDEX, EntityDataTypes.BYTE, TRANSFORM_NONE)
            )));
        } else {
            packets.sendPacket(viewer, new WrapperPlayServerEntityMetadata(ve.id(), List.of(
                    new EntityData<>(ITEM_STACK_INDEX, EntityDataTypes.ITEMSTACK, modelItem)
            )));
        }
    }

    void broadcastMoisture(Collection<Player> viewers, int x, int y, int z, boolean wet) {
        for (Player viewer : viewers) {
            sendMoisture(viewer, x, y, z, wet);
        }
    }

    private void sendCropUpsert(Player viewer, CropInstance crop, CropDefinition def, Set<String> spawned) {
        String posKey = crop.posKey();
        VirtualEntity ve = entityByPos.computeIfAbsent(posKey,
                k -> new VirtualEntity(nextEntityId.getAndDecrement(), UUID.randomUUID()));
        var modelItem = resolvePacketItem(def.stageModelAt(crop.stage()));
        var packets = PacketEvents.getAPI().getPlayerManager();

        if (spawned.add(posKey)) {
            packets.sendPacket(viewer, new WrapperPlayServerSpawnEntity(
                    ve.id(),
                    Optional.of(ve.uuid()),
                    EntityTypes.ITEM_DISPLAY,
                    new Vector3d(crop.x() + 0.5, crop.y() + CENTER_Y_OFFSET, crop.z() + 0.5),
                    0.0f, 0.0f, 0.0f, 0,
                    Optional.of(Vector3d.zero())
            ));
            packets.sendPacket(viewer, new WrapperPlayServerEntityMetadata(ve.id(), List.of(
                    new EntityData<>(BILLBOARD_CONSTRAINTS_INDEX, EntityDataTypes.BYTE, BILLBOARD_FIXED),
                    new EntityData<>(ITEM_STACK_INDEX, EntityDataTypes.ITEMSTACK, modelItem),
                    new EntityData<>(ITEM_DISPLAY_TRANSFORM_INDEX, EntityDataTypes.BYTE, TRANSFORM_NONE)
            )));
        } else {
            packets.sendPacket(viewer, new WrapperPlayServerEntityMetadata(ve.id(), List.of(
                    new EntityData<>(ITEM_STACK_INDEX, EntityDataTypes.ITEMSTACK, modelItem)
            )));
        }
        sendMoisture(viewer, crop.x(), crop.y(), crop.z(), crop.watered());
    }

    private boolean isPositionWatered(int x, int y, int z) {
        CropInstance crop = database.get(x, y, z);
        if (crop != null) {
            return crop.watered();
        }
        return database.isWateredFarmland(x, y, z);
    }

    private void sendMoisture(Player viewer, int x, int y, int z, boolean wet) {
        WrappedBlockState state = wet ? wetState() : dryState();
        PacketEvents.getAPI().getPlayerManager().sendPacket(viewer,
                new WrapperPlayServerBlockChange(new Vector3i(x, y, z), state));
    }

    private WrappedBlockState wetState() {
        WrappedBlockState cached = wetFarmlandState;
        if (cached == null) {
            Farmland data = (Farmland) Material.FARMLAND.createBlockData();
            data.setMoisture(data.getMaximumMoisture());
            cached = SpigotConversionUtil.fromBukkitBlockData(data);
            wetFarmlandState = cached;
        }
        return cached;
    }

    private WrappedBlockState dryState() {
        WrappedBlockState cached = dryFarmlandState;
        if (cached == null) {
            Farmland data = (Farmland) Material.FARMLAND.createBlockData();
            data.setMoisture(0);
            cached = SpigotConversionUtil.fromBukkitBlockData(data);
            dryFarmlandState = cached;
        }
        return cached;
    }

    private com.github.retrooper.packetevents.protocol.item.ItemStack resolvePacketItem(String modelKey) {
        return itemCache.computeIfAbsent(modelKey,
                key -> SpigotConversionUtil.fromBukkitItemStack(itemFactory.createDisplayModelItem(key)));
    }
}
