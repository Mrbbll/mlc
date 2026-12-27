package com.mlc.mlc.mlcmain.mlcworld.farm.artisan;

import java.util.Locale;

/**
 * 农场手工作坊 加工设施与主配方。
 */
public enum FarmArtisanType {
    PICKLES(
            "pickles",
            "田园咸菜",
            "咸菜罐",
            "同种蔬菜 ×2 + 盐 ×1，腌制 3 分钟",
            "#ff7591",
            false,
            2,
            1.65,
            "mlc:crops/machine_preserves_jar",
            "mlc:crops/product_pickles",
            false
    ),
    ARTISAN_WINE(
            "artisan_wine",
            "时令佳酿酒",
            "橡木酿酒桶",
            "将 3 份农场收获作物慢酿成醇香果酒，售价直接翻倍",
            "#c792ff",
            false,
            3,
            2.00,
            "mlc:crops/machine_keg",
            "mlc:crops/product_artisan_wine",
            true
    ),
    SMOKED_FISH(
            "smoked_fish",
            "秘制熏鱼排",
            "鲜鱼熏制炉",
            "将 1 条季节垂钓鲜鱼慢火烟熏，大幅提升出售价格",
            "#ffb64d",
            true,
            1,
            1.85,
            "mlc:crops/machine_smoker",
            "mlc:crops/product_smoked_fish",
            true
    ),
    FERMENTED_TOFU("fermented_tofu", "腐乳", "腐乳发酵架",
            "豆腐 + 盐做腐乳，季节鱼 + 绯红辣椒做曲米鱼", "#dfab7a", false, 1, 1.8,
            "mlc:crops/machine_ferment_rack", "mlc:crops/product_fermented_tofu", false),
    COMPOST("compost", "肥料", "堆肥箱", "每份猪粪制成 1 份肥料，右键产物切换配方",
            "#9dbd76", false, 1, 0, "mlc:crops/machine_composter", "mlc:crops/fertilizer_quality", false),
    WILD_HONEY(
            "wild_honey",
            "百花黄金蜜",
            "花田养蜂箱",
            "同地皮 5 格内有成熟花卉时，每日自动酿蜜，不消耗花朵",
            "#ffd166",
            false,
            2,
            1.75,
            "mlc:crops/machine_bee_house",
            "mlc:crops/product_wild_honey",
            false
    );

    private final String id;
    private final String productName;
    private final String machineName;
    private final String description;
    private final String colorHex;
    private final boolean usesFish;
    private final int inputCount;
    private final double valueMultiplier;
    private final String machineModel;
    private final String productModel;
    private final boolean glint;

    FarmArtisanType(String id, String productName, String machineName, String description,
                    String colorHex, boolean usesFish, int inputCount, double valueMultiplier,
                    String machineModel, String productModel, boolean glint) {
        this.id = id;
        this.productName = productName;
        this.machineName = machineName;
        this.description = description;
        this.colorHex = colorHex;
        this.usesFish = usesFish;
        this.inputCount = inputCount;
        this.valueMultiplier = valueMultiplier;
        this.machineModel = machineModel;
        this.productModel = productModel;
        this.glint = glint;
    }

    public String id() {
        return id;
    }

    public String productName() {
        return productName;
    }

    public String machineName() {
        return machineName;
    }

    public String description() {
        return description;
    }

    public String colorHex() {
        return colorHex;
    }

    public boolean usesFish() {
        return usesFish;
    }

    public int inputCount() {
        return inputCount;
    }

    public double valueMultiplier() {
        return valueMultiplier;
    }

    public String machineModel() {
        return machineModel;
    }

    public String productModel() {
        return productModel;
    }

    public boolean glint() {
        return glint;
    }

    public double computeValue(double rawInputTotal, String sourceId) {
        double mult = valueMultiplier;
        if (this == WILD_HONEY && sourceId != null) {
            String lower = sourceId.toLowerCase(Locale.ROOT);
            if (lower.contains("tulip") || lower.contains("lotus") || lower.contains("flower")
                    || lower.contains("rose") || lower.contains("blossom") || lower.contains("sunflower")
                    || lower.contains("plum")) {
                mult = 2.00;
            }
        }
        return Math.round(rawInputTotal * mult * 100.0) / 100.0;
    }

    public static FarmArtisanType fromId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (FarmArtisanType t : values()) {
            if (t.id.equals(norm) || t.name().equalsIgnoreCase(norm)) {
                return t;
            }
        }
        return null;
    }
}
