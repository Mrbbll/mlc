package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.mlc.common.CropSyncState;
import com.mlc.mlc.ClientHandshake;
import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.mlcworld.Season;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 管理员纯发包作物材质预览阵列（不写入数据库、不修改真实方块、不生成服务端实体）。
 * <p>
 * 仅向执行 {@code /farm preview} 的管理员本人下发：
 * <ul>
 *   <li>已安装 {@code mlc-client}：走 {@code mlc:bridge} 增量 {@link CropSyncState}。</li>
 *   <li>未安装 MOD：走 PacketEvents 虚拟 {@code ItemDisplay}（独立负 ID 段 {@code -4_000_000} 起）。</li>
 * </ul>
 */
final class CropPreview {
    private static final double CENTER_Y_OFFSET = 1.4375;
    private static final int MAX_ENTRIES_PER_PACKET = 200;
    private static final int BILLBOARD_CONSTRAINTS_INDEX = 15;
    private static final byte BILLBOARD_FIXED = 0;
    private static final int ITEM_STACK_INDEX = 23;
    private static final int ITEM_DISPLAY_TRANSFORM_INDEX = 24;
    private static final byte TRANSFORM_NONE = 0;

    private final CropItemFactory itemFactory;
    private final CropRegistry registry;
    private final AtomicInteger nextPreviewId = new AtomicInteger(-4_000_000);
    private final Map<UUID, PreviewSession> sessions = new ConcurrentHashMap<>();

    private record PreviewSession(boolean modded, List<CropSyncState.CropPos> positions, int[] entityIds) {
    }

    CropPreview(CropItemFactory itemFactory, CropRegistry registry) {
        this.itemFactory = itemFactory;
        this.registry = registry;
    }

    int show(Player player, Season filterOrNull) {
        clear(player, true);

        Location loc = player.getLocation();
        int[] forward = cardinalForward(loc.getYaw());
        int fx = forward[0];
        int fz = forward[1];
        int rx = -fz;
        int rz = fx;

        int originX = loc.getBlockX() + fx * 2;
        int originZ = loc.getBlockZ() + fz * 2;
        int baseY = loc.getBlockY() - 1;

        List<Season> seasons = filterOrNull == null ? List.of(Season.values()) : List.of(filterOrNull);
        List<CropSyncState.CropEntry> entries = new ArrayList<>();
        List<CropSyncState.CropPos> positions = new ArrayList<>();

        for (int s = 0; s < seasons.size(); s++) {
            Season season = seasons.get(s);
            List<CropDefinition> crops = registry.cropsForSeason(season);
            int groupOffset = s * 5; // 每季 3 个阶段列 + 2 格过道
            for (int row = 0; row < crops.size(); row++) {
                CropDefinition def = crops.get(row);
                for (int stage = 0; stage < def.stages(); stage++) {
                    int rightSteps = groupOffset + stage;
                    int x = originX + fx * row + rx * rightSteps;
                    int z = originZ + fz * row + rz * rightSteps;
                    entries.add(new CropSyncState.CropEntry(x, baseY, z, def.stageModelAt(stage), false));
                    positions.add(new CropSyncState.CropPos(x, baseY, z));
                }
            }
        }

        if (entries.isEmpty()) {
            return 0;
        }

        ClientHandshake handshake = handshake();
        boolean modded = handshake != null && handshake.isConnected(player);
        if (modded) {
            for (int i = 0; i < entries.size(); i += MAX_ENTRIES_PER_PACKET) {
                int end = Math.min(entries.size(), i + MAX_ENTRIES_PER_PACKET);
                handshake.send(player, new CropSyncState(false, entries.subList(i, end), List.of(), List.of(), List.of()));
            }
            sessions.put(player.getUniqueId(), new PreviewSession(true, positions, new int[0]));
        } else {
            int[] entityIds = new int[entries.size()];
            var packets = PacketEvents.getAPI().getPlayerManager();
            for (int i = 0; i < entries.size(); i++) {
                CropSyncState.CropEntry entry = entries.get(i);
                int id = nextPreviewId.getAndDecrement();
                entityIds[i] = id;
                var modelItem = SpigotConversionUtil.fromBukkitItemStack(
                        itemFactory.createDisplayModelItem(entry.modelKey()));
                packets.sendPacket(player, new WrapperPlayServerSpawnEntity(
                        id,
                        Optional.of(UUID.randomUUID()),
                        EntityTypes.ITEM_DISPLAY,
                        new Vector3d(entry.x() + 0.5, entry.y() + CENTER_Y_OFFSET, entry.z() + 0.5),
                        0.0f, 0.0f, 0.0f, 0,
                        Optional.of(Vector3d.zero())
                ));
                packets.sendPacket(player, new WrapperPlayServerEntityMetadata(id, List.of(
                        new EntityData<>(BILLBOARD_CONSTRAINTS_INDEX, EntityDataTypes.BYTE, BILLBOARD_FIXED),
                        new EntityData<>(ITEM_STACK_INDEX, EntityDataTypes.ITEMSTACK, modelItem),
                        new EntityData<>(ITEM_DISPLAY_TRANSFORM_INDEX, EntityDataTypes.BYTE, TRANSFORM_NONE)
                )));
            }
            sessions.put(player.getUniqueId(), new PreviewSession(false, positions, entityIds));
        }
        return entries.size();
    }

    boolean clear(Player player, boolean sendPacket) {
        PreviewSession session = sessions.remove(player.getUniqueId());
        if (session == null) {
            return false;
        }
        if (!sendPacket || !player.isOnline()) {
            return true;
        }
        if (session.modded()) {
            ClientHandshake handshake = handshake();
            if (handshake != null && handshake.isConnected(player)) {
                for (int i = 0; i < session.positions().size(); i += MAX_ENTRIES_PER_PACKET) {
                    int end = Math.min(session.positions().size(), i + MAX_ENTRIES_PER_PACKET);
                    handshake.send(player, new CropSyncState(
                            false, List.of(), session.positions().subList(i, end), List.of(), List.of()));
                }
            }
        } else if (session.entityIds().length > 0) {
            PacketEvents.getAPI().getPlayerManager().sendPacket(player,
                    new WrapperPlayServerDestroyEntities(session.entityIds()));
        }
        return true;
    }

    void forget(UUID playerUuid) {
        sessions.remove(playerUuid);
    }

    void clearAll() {
        sessions.clear();
    }

    private static int[] cardinalForward(float yaw) {
        float normalized = ((yaw % 360.0f) + 360.0f) % 360.0f;
        if (normalized >= 315.0f || normalized < 45.0f) {
            return new int[]{0, 1};  // 南 (+Z)
        }
        if (normalized < 135.0f) {
            return new int[]{-1, 0}; // 西 (-X)
        }
        if (normalized < 225.0f) {
            return new int[]{0, -1}; // 北 (-Z)
        }
        return new int[]{1, 0};      // 东 (+X)
    }

    private static ClientHandshake handshake() {
        if (Mlc.instance instanceof Mlc mlc) {
            return mlc.clientHandshake();
        }
        return null;
    }
}
