package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import java.util.Locale;

/**
 * 农场 3 种耕地肥料（品质星光肥 / 催熟加速肥 / 保湿锁水肥）。
 */
public enum FarmFertilizer {
    QUALITY(
            "fertilizer_quality",
            "品质星光肥",
            "施撒后大幅提升该格作物收获时的银星与金星品质几率",
            "#ffd166",
            40.0,
            "mlc:crops/fertilizer_quality"
    ),
    GROWTH(
            "fertilizer_growth",
            "催熟加速肥",
            "每日跨天生长时有 50% 几率额外推进 1 个生长阶段",
            "#8ce89b",
            45.0,
            "mlc:crops/fertilizer_growth"
    ),
    RETAIN(
            "fertilizer_retain",
            "保湿锁水肥",
            "每日跨天结算后有 65% 几率自动保持土壤湿润，免重复浇水",
            "#76baff",
            35.0,
            "mlc:crops/fertilizer_retain"
    );

    private final String id;
    private final String displayName;
    private final String description;
    private final String colorHex;
    private final double price;
    private final String itemModel;

    FarmFertilizer(String id, String displayName, String description,
                   String colorHex, double price, String itemModel) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
        this.colorHex = colorHex;
        this.price = price;
        this.itemModel = itemModel;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String description() {
        return description;
    }

    public String colorHex() {
        return colorHex;
    }

    public double price() {
        return price;
    }

    public String itemModel() {
        return itemModel;
    }

    public static FarmFertilizer fromId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (FarmFertilizer f : values()) {
            if (f.id.equals(norm) || f.name().equalsIgnoreCase(norm)) {
                return f;
            }
        }
        return null;
    }
}
