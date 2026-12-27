package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 农场锄头与水壶的升级档位定义（铁 → 铜 → 金 → 秘银）。
 */
public enum FarmToolTier {
    IRON(1, "铁", "#d8e3dc", 1, 1, 16, 0.0, 0.0, false),
    COPPER(2, "铜", "#e89c54", 1, 3, 28, 400.0, 450.0, false),
    GOLD(3, "金", "#ffd166", 3, 3, 48, 1500.0, 1800.0, true),
    IRIDIUM(4, "秘银", "#c792ff", 3, 5, 80, 4500.0, 5000.0, true);

    private final int level;
    private final String label;
    private final String colorHex;
    private final int width;
    private final int length;
    private final int canCapacity;
    private final double hoeUpgradeCost;
    private final double canUpgradeCost;
    private final boolean glint;

    FarmToolTier(int level, String label, String colorHex, int width, int length,
                 int canCapacity, double hoeUpgradeCost, double canUpgradeCost, boolean glint) {
        this.level = level;
        this.label = label;
        this.colorHex = colorHex;
        this.width = width;
        this.length = length;
        this.canCapacity = canCapacity;
        this.hoeUpgradeCost = hoeUpgradeCost;
        this.canUpgradeCost = canUpgradeCost;
        this.glint = glint;
    }

    public int level() {
        return level;
    }

    public String label() {
        return label;
    }

    public String colorHex() {
        return colorHex;
    }

    public int width() {
        return width;
    }

    public int length() {
        return length;
    }

    public int canCapacity() {
        return canCapacity;
    }

    public double hoeUpgradeCost() {
        return hoeUpgradeCost;
    }

    public double canUpgradeCost() {
        return canUpgradeCost;
    }

    public boolean glint() {
        return glint;
    }

    public String areaLabel() {
        return width + "×" + length;
    }

    public String hoeDisplayName() {
        return switch (this) {
            case IRON -> "农场铁锄";
            case COPPER -> "农场铜锄";
            case GOLD -> "农场金锄";
            case IRIDIUM -> "秘银圣锄";
        };
    }

    public String canDisplayName() {
        return switch (this) {
            case IRON -> "铁制水壶";
            case COPPER -> "铜制水壶";
            case GOLD -> "黄金水壶";
            case IRIDIUM -> "秘银水壶";
        };
    }

    public String hoeModel() {
        return switch (this) {
            case IRON -> "mlc:crops/farm_hoe";
            case COPPER -> "mlc:crops/farm_hoe_copper";
            case GOLD -> "mlc:crops/farm_hoe_gold";
            case IRIDIUM -> "mlc:crops/farm_hoe_iridium";
        };
    }

    public String canModel() {
        return canModel(false);
    }

    public String canModel(boolean empty) {
        String base = switch (this) {
            case IRON -> "mlc:crops/watering_can";
            case COPPER -> "mlc:crops/watering_can_copper";
            case GOLD -> "mlc:crops/watering_can_gold";
            case IRIDIUM -> "mlc:crops/watering_can_iridium";
        };
        return empty ? base + "_empty" : base;
    }

    public FarmToolTier next() {
        FarmToolTier[] vals = values();
        int idx = ordinal() + 1;
        return idx < vals.length ? vals[idx] : null;
    }

    public static FarmToolTier parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return IRON;
        }
        try {
            return FarmToolTier.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return IRON;
        }
    }

    /**
     * 根据玩家水平朝向计算本次作用覆盖的所有方块坐标（始终把目标方块放在第一位）：
     * <ul>
     *   <li>1×1：仅目标格</li>
     *   <li>1×3：目标格及其沿玩家朝向前方共 3 格</li>
     *   <li>3×3：以目标格为中心的 3×3 九宫格</li>
     *   <li>3×5：宽 3 格（左右各 1）、沿朝向向前延伸 5 格（后 1 前 3 共 5 格，覆盖顺手）</li>
     * </ul>
     */
    public List<Block> affectedBlocks(Block center, BlockFace facing) {
        List<Block> result = new ArrayList<>(width * length);
        result.add(center);
        if (width == 1 && length == 1) {
            return result;
        }

        int fx = 0;
        int fz = -1;
        if (facing != null) {
            switch (facing) {
                case NORTH -> { fx = 0; fz = -1; }
                case SOUTH -> { fx = 0; fz = 1; }
                case EAST -> { fx = 1; fz = 0; }
                case WEST -> { fx = -1; fz = 0; }
                default -> { fx = 0; fz = -1; }
            }
        }
        // 右侧垂直向量
        int rx = -fz;
        int rz = fx;

        int halfW = width / 2;
        int startF;
        int endF;
        if (length == 3 && width == 1) {
            // 1x3：从点击格向前延伸 3 格（0, 1, 2）
            startF = 0;
            endF = 2;
        } else if (length == 3 && width == 3) {
            // 3x3：居中 (-1..1)
            startF = -1;
            endF = 1;
        } else {
            // 3x5：向后 1 格、向前 3 格 (-1..3)
            startF = -1;
            endF = length - 2;
        }

        for (int df = startF; df <= endF; df++) {
            for (int dr = -halfW; dr <= halfW; dr++) {
                if (df == 0 && dr == 0) {
                    continue;
                }
                int dx = fx * df + rx * dr;
                int dz = fz * df + rz * dr;
                result.add(center.getRelative(dx, 0, dz));
            }
        }
        return result;
    }
}
