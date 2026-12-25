package com.mlc.client;

import com.mlc.common.CropSyncState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * 纯客户端农场作物与耕地湿润状态渲染器：
 * <ul>
 *   <li>作物：使用负 ID 本地 {@link Display.ItemDisplay} 实体（服务端 0 实体）。</li>
 *   <li>耕地干/湿：仅在本地 {@link ClientLevel} 覆写 {@link FarmlandBlock#MOISTURE}（0 或 7）。</li>
 * </ul>
 */
public final class ClientCropRenderer {
    private static final double CENTER_Y_OFFSET = 1.4375;
    private static final int CHECK_INTERVAL_TICKS = 20;
    private static final long PREDICT_TTL_NANOS = 2_000_000_000L;
    private static final Identifier WATERING_CAN_MODEL = Identifier.parse("mlc:crops/watering_can");

    private static final Map<CropKey, String> desiredModels = new HashMap<>();
    private static final Map<CropKey, Boolean> cropWatered = new HashMap<>();
    private static final Set<CropKey> wateredFarmland = new HashSet<>();
    private static final Map<CropKey, Long> predictedWetUntil = new HashMap<>();
    private static final Map<CropKey, Integer> spawnedIds = new HashMap<>();
    private static int nextLocalId = -2_000_000;
    private static int tickCounter = 0;

    private ClientCropRenderer() {
    }

    private record CropKey(int x, int y, int z) {
    }

    public static void apply(ClientLevel level, CropSyncState state) {
        if (state.clear()) {
            clear(level);
        }
        for (CropSyncState.CropPos pos : state.remove()) {
            CropKey key = new CropKey(pos.x(), pos.y(), pos.z());
            desiredModels.remove(key);
            cropWatered.remove(key);
            despawn(level, key);
            if (!wateredFarmland.contains(key)) {
                applyMoisture(level, key, false);
            }
        }
        for (CropSyncState.CropPos pos : state.wateredRemove()) {
            CropKey key = new CropKey(pos.x(), pos.y(), pos.z());
            wateredFarmland.remove(key);
            predictedWetUntil.remove(key);
            if (!Boolean.TRUE.equals(cropWatered.get(key))) {
                applyMoisture(level, key, false);
            }
        }
        for (CropSyncState.CropPos pos : state.wateredUpsert()) {
            CropKey key = new CropKey(pos.x(), pos.y(), pos.z());
            wateredFarmland.add(key);
            predictedWetUntil.remove(key);
            applyMoisture(level, key, true);
        }
        for (CropSyncState.CropEntry entry : state.upsert()) {
            CropKey key = new CropKey(entry.x(), entry.y(), entry.z());
            desiredModels.put(key, entry.modelKey());
            cropWatered.put(key, entry.watered());
            predictedWetUntil.remove(key);
            applyMoisture(level, key, entry.watered() || wateredFarmland.contains(key));
            if (level != null && level.hasChunk(entry.x() >> 4, entry.z() >> 4)) {
                spawnOrUpdate(level, key, entry.modelKey());
            } else {
                despawn(level, key);
            }
        }
    }

    /**
     * 本地乐观预测：玩家手持铁制水壶右键耕地时 0ms 变湿，等待服务端权威包覆盖（超时自动回滚）。
     */
    public static void predictWatering(ClientLevel level, ItemStack handItem, BlockPos pos) {
        if (level == null || handItem == null || handItem.isEmpty()) {
            return;
        }
        Identifier model = handItem.get(DataComponents.ITEM_MODEL);
        if (!WATERING_CAN_MODEL.equals(model)) {
            return;
        }
        if (!level.getBlockState(pos).is(Blocks.FARMLAND)) {
            return;
        }
        if (!hasWater(handItem)) {
            return;
        }
        CropKey key = new CropKey(pos.getX(), pos.getY(), pos.getZ());
        predictedWetUntil.put(key, System.nanoTime() + PREDICT_TTL_NANOS);
        applyMoisture(level, key, true);
    }

    private static boolean hasWater(ItemStack handItem) {
        CustomData customData = handItem.get(DataComponents.CUSTOM_DATA);
        if (customData == null) {
            return false;
        }
        CompoundTag root = customData.copyTag();
        CompoundTag bukkitValues = root.getCompoundOrEmpty("PublicBukkitValues");
        return bukkitValues.getIntOr("mlc:water_level", 0) > 0;
    }

    /**
     * 定期对已加载/已卸载区块做作物模型与耕地湿润度对账，防止区块重加载后状态丢失。
     */
    public static void tick(ClientLevel level) {
        if (level == null) {
            return;
        }
        if (desiredModels.isEmpty() && spawnedIds.isEmpty() && wateredFarmland.isEmpty() && predictedWetUntil.isEmpty()) {
            return;
        }
        if (++tickCounter < CHECK_INTERVAL_TICKS) {
            return;
        }
        tickCounter = 0;

        long now = System.nanoTime();
        Iterator<Map.Entry<CropKey, Long>> predIt = predictedWetUntil.entrySet().iterator();
        while (predIt.hasNext()) {
            Map.Entry<CropKey, Long> pe = predIt.next();
            if (now >= pe.getValue()) {
                CropKey key = pe.getKey();
                predIt.remove();
                boolean serverWet = Boolean.TRUE.equals(cropWatered.get(key)) || wateredFarmland.contains(key);
                applyMoisture(level, key, serverWet);
            }
        }

        Iterator<Map.Entry<CropKey, Integer>> it = spawnedIds.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<CropKey, Integer> e = it.next();
            CropKey key = e.getKey();
            if (!level.hasChunk(key.x() >> 4, key.z() >> 4)) {
                level.removeEntity(e.getValue(), Entity.RemovalReason.DISCARDED);
                it.remove();
            } else if (!(level.getEntity(e.getValue()) instanceof Display.ItemDisplay)) {
                it.remove();
            }
        }

        for (Map.Entry<CropKey, String> e : desiredModels.entrySet()) {
            CropKey key = e.getKey();
            if (!level.hasChunk(key.x() >> 4, key.z() >> 4)) {
                continue;
            }
            if (!spawnedIds.containsKey(key)) {
                spawnOrUpdate(level, key, e.getValue());
            }
            if (!predictedWetUntil.containsKey(key)) {
                applyMoisture(level, key, Boolean.TRUE.equals(cropWatered.get(key)) || wateredFarmland.contains(key));
            }
        }

        for (CropKey key : wateredFarmland) {
            if (level.hasChunk(key.x() >> 4, key.z() >> 4)) {
                applyMoisture(level, key, true);
            }
        }
    }

    public static void clear(ClientLevel level) {
        if (level != null) {
            for (int id : spawnedIds.values()) {
                level.removeEntity(id, Entity.RemovalReason.DISCARDED);
            }
        }
        spawnedIds.clear();
        desiredModels.clear();
        cropWatered.clear();
        wateredFarmland.clear();
        predictedWetUntil.clear();
        tickCounter = 0;
    }

    /**
     * 服务端因取消右键交互等原因下发 {@code BlockUpdate}（带真实的 dry moisture=0）后，
     * 立即在本地维持已知的湿润状态，防止右键作物时耕地闪烁变干。
     */
    public static void reconcileBlock(ClientLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        CropKey key = new CropKey(pos.getX(), pos.getY(), pos.getZ());
        Long predUntil = predictedWetUntil.get(key);
        boolean predictedWet = predUntil != null && System.nanoTime() < predUntil;
        boolean knownCrop = cropWatered.containsKey(key);
        boolean knownEmptyWet = wateredFarmland.contains(key);
        if (!predictedWet && !knownCrop && !knownEmptyWet) {
            return;
        }
        boolean wet = predictedWet || Boolean.TRUE.equals(cropWatered.get(key)) || knownEmptyWet;
        applyMoisture(level, key, wet);
    }

    private static void applyMoisture(ClientLevel level, CropKey key, boolean wet) {
        if (level == null || !level.hasChunk(key.x() >> 4, key.z() >> 4)) {
            return;
        }
        BlockPos pos = new BlockPos(key.x(), key.y(), key.z());
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.FARMLAND)) {
            return;
        }
        int target = wet ? FarmlandBlock.MAX_MOISTURE : 0;
        if (state.getValue(FarmlandBlock.MOISTURE) != target) {
            level.setBlock(pos, state.setValue(FarmlandBlock.MOISTURE, target), Block.UPDATE_CLIENTS);
        }
    }

    private static void despawn(ClientLevel level, CropKey key) {
        Integer id = spawnedIds.remove(key);
        if (id != null && level != null) {
            level.removeEntity(id, Entity.RemovalReason.DISCARDED);
        }
    }

    private static void spawnOrUpdate(ClientLevel level, CropKey key, String modelKey) {
        ItemStack stack = createModelStack(modelKey);
        if (stack.isEmpty()) {
            return;
        }
        Integer existingId = spawnedIds.get(key);
        if (existingId != null && level.getEntity(existingId) instanceof Display.ItemDisplay existing) {
            existing.getSlot(0).set(stack);
            return;
        }
        if (existingId != null) {
            level.removeEntity(existingId, Entity.RemovalReason.DISCARDED);
            spawnedIds.remove(key);
        }

        Display.ItemDisplay display = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
        int localId = nextLocalId--;
        if (nextLocalId > -1_000_000) {
            nextLocalId = -2_000_000;
        }
        display.setId(localId);
        display.setNoGravity(true);
        display.setPos(key.x() + 0.5, key.y() + CENTER_Y_OFFSET, key.z() + 0.5);
        display.getSlot(0).set(stack);
        level.addEntity(display);
        spawnedIds.put(key, localId);
    }

    private static ItemStack createModelStack(String modelKey) {
        Identifier id = Identifier.tryParse(modelKey);
        if (id == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.ITEM_MODEL, id);
        return stack;
    }
}
