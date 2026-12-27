package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import org.bukkit.Material;

import java.util.Locale;

/**
 * 农场 3 档自动洒水器（基础 3×3 / 黄金 5×5 / 秘银 7×7），每日跨天自动湿润周围耕地与作物。
 */
public enum FarmSprinklerTier {
    BASIC(
            "sprinkler_basic",
            "铜制基础洒水器",
            "放置后立即并在每日跨天自动浇灌周围 3×3 范围内的耕地与作物",
            "#e89c54",
            1,
            350.0,
            Material.HEAVY_WEIGHTED_PRESSURE_PLATE,
            "mlc:crops/sprinkler_basic",
            false
    ),
    GOLD(
            "sprinkler_gold",
            "黄金高级洒水器",
            "放置后立即并在每日跨天自动浇灌周围 5×5 范围内的耕地与作物",
            "#ffd166",
            2,
            1200.0,
            Material.LIGHT_WEIGHTED_PRESSURE_PLATE,
            "mlc:crops/sprinkler_gold",
            true
    ),
    IRIDIUM(
            "sprinkler_iridium",
            "秘银顶级洒水器",
            "放置后立即并在每日跨天自动浇灌周围 7×7 范围内的耕地与作物",
            "#c792ff",
            3,
            3600.0,
            Material.POLISHED_BLACKSTONE_PRESSURE_PLATE,
            "mlc:crops/sprinkler_iridium",
            true
    );

    private final String id;
    private final String displayName;
    private final String description;
    private final String colorHex;
    private final int radius;
    private final double price;
    private final Material legacyPlate;
    private final String itemModel;
    private final boolean glint;

    FarmSprinklerTier(String id, String displayName, String description, String colorHex,
                      int radius, double price, Material legacyPlate, String itemModel, boolean glint) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
        this.colorHex = colorHex;
        this.radius = radius;
        this.price = price;
        this.legacyPlate = legacyPlate;
        this.itemModel = itemModel;
        this.glint = glint;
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

    public int radius() {
        return radius;
    }

    public String areaLabel() {
        int side = radius * 2 + 1;
        return side + "×" + side;
    }

    public double price() {
        return price;
    }

    public Material legacyPlate() {
        return legacyPlate;
    }

    public String itemModel() {
        return itemModel;
    }

    public String placedModel() {
        return itemModel + "_placed";
    }

    public boolean glint() {
        return glint;
    }

    public static FarmSprinklerTier fromId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (FarmSprinklerTier t : values()) {
            if (t.id.equals(norm) || t.name().equalsIgnoreCase(norm)) {
                return t;
            }
        }
        return null;
    }
}
