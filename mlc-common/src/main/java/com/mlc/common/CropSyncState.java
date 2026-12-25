package com.mlc.common;

import java.util.List;

/**
 * 服务端 → 客户端农场作物与耕地湿润状态纯客户端渲染同步包（服务端 0 实体、0 额外方块写入）。
 * <p>
 * {@code clear == true} 时客户端先清空已有本地作物实体及湿润空耕地记录，再应用增量列表。
 */
public record CropSyncState(
        boolean clear,
        List<CropEntry> upsert,
        List<CropPos> remove,
        List<CropPos> wateredUpsert,
        List<CropPos> wateredRemove
) implements ClientProtocol.Packet {

    public CropSyncState {
        upsert = upsert == null ? List.of() : List.copyOf(upsert);
        remove = remove == null ? List.of() : List.copyOf(remove);
        wateredUpsert = wateredUpsert == null ? List.of() : List.copyOf(wateredUpsert);
        wateredRemove = wateredRemove == null ? List.of() : List.copyOf(wateredRemove);
    }

    public static CropSyncState emptyClear() {
        return new CropSyncState(true, List.of(), List.of(), List.of(), List.of());
    }

    public static CropSyncState singleUpsert(int x, int y, int z, String modelKey, boolean watered) {
        return new CropSyncState(false, List.of(new CropEntry(x, y, z, modelKey, watered)), List.of(), List.of(), List.of());
    }

    public static CropSyncState singleRemove(int x, int y, int z) {
        return new CropSyncState(false, List.of(), List.of(new CropPos(x, y, z)), List.of(), List.of());
    }

    public static CropSyncState singleWateredUpsert(int x, int y, int z) {
        return new CropSyncState(false, List.of(), List.of(), List.of(new CropPos(x, y, z)), List.of());
    }

    public static CropSyncState singleWateredRemove(int x, int y, int z) {
        return new CropSyncState(false, List.of(), List.of(), List.of(), List.of(new CropPos(x, y, z)));
    }

    public record CropEntry(int x, int y, int z, String modelKey, boolean watered) {
    }

    public record CropPos(int x, int y, int z) {
    }
}
