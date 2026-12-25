package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.Season;

import java.util.List;
import java.util.Set;

/**
 * 农场自定义作物的静态定义（来自 {@code crops.yml}）。
 */
public record CropDefinition(
        String id,
        String displayName,
        String description,
        Set<Season> allowedSeasons,
        int stages,
        int regrowStage,
        int harvestMin,
        int harvestMax,
        double seedPrice,
        double basePrice,
        String colorHex,
        String seedModel,
        String produceModel,
        List<String> stageModels
) {
    public int maxStage() {
        return Math.max(0, stages - 1);
    }

    public boolean isMature(int stage) {
        return stage >= maxStage();
    }

    public boolean isRegrowable() {
        return regrowStage >= 0 && regrowStage < maxStage();
    }

    public boolean growsIn(Season season) {
        return allowedSeasons.isEmpty() || allowedSeasons.contains(season);
    }

    public String stageModelAt(int stage) {
        int clamped = Math.max(0, Math.min(stage, stageModels.size() - 1));
        return stageModels.get(clamped);
    }

    public String seasonLabel() {
        if (allowedSeasons.isEmpty() || allowedSeasons.size() == Season.values().length) {
            return "全季";
        }
        return allowedSeasons.stream()
                .map(Season::displayName)
                .reduce((a, b) -> a + "/" + b)
                .orElse("全季");
    }
}
