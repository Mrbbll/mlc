package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

/**
 * 已种植在 {@code mlcworld} 中的单个作物实例（坐标指向其下方的耕地 {@code FARMLAND} 方块）。
 */
public record CropInstance(
        int x,
        int y,
        int z,
        int plotIndex,
        String cropId,
        int stage,
        boolean watered,
        long plantedDay,
        long lastGrownDay
) {
    public CropInstance withStage(int newStage, boolean newWatered, long newLastGrownDay) {
        return new CropInstance(x, y, z, plotIndex, cropId, newStage, newWatered, plantedDay, newLastGrownDay);
    }

    public CropInstance withWatered(boolean newWatered) {
        return new CropInstance(x, y, z, plotIndex, cropId, stage, newWatered, plantedDay, lastGrownDay);
    }

    public static String keyOf(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    public String posKey() {
        return keyOf(x, y, z);
    }
}
