package com.mlc.mlc.mlcmain.mlcworld.farm;

import java.util.UUID;

/**
 * 玩家个人农场（地皮）数据记录。
 */
public record FarmPlot(
        int plotIndex,
        UUID ownerUuid,
        String ownerName,
        int gridX,
        int gridZ,
        boolean allowVisit,
        boolean templatePasted,
        long createdAt
) {
    public FarmPlot withOwnerName(String newOwnerName) {
        return new FarmPlot(plotIndex, ownerUuid, newOwnerName, gridX, gridZ, allowVisit, templatePasted, createdAt);
    }

    public FarmPlot withAllowVisit(boolean newAllowVisit) {
        return new FarmPlot(plotIndex, ownerUuid, ownerName, gridX, gridZ, newAllowVisit, templatePasted, createdAt);
    }

    public FarmPlot withTemplatePasted(boolean pasted) {
        return new FarmPlot(plotIndex, ownerUuid, ownerName, gridX, gridZ, allowVisit, pasted, createdAt);
    }
}
