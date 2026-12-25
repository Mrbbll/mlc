package com.mlc.mlc.mlcmain.mlcworld.farm;

/**
 * 地皮网格坐标与边界换算（螺旋分配，中心间距固定，互不重叠）。
 */
public final class FarmGrid {
    private final int plotSize;
    private final int plotSpacing;
    private final int minOffset;
    private final int maxOffset;

    public FarmGrid(int plotSize, int plotSpacing) {
        if (plotSize < 1) {
            throw new IllegalArgumentException("plotSize must be >= 1, got " + plotSize);
        }
        if (plotSpacing < plotSize) {
            throw new IllegalArgumentException("plotSpacing (" + plotSpacing + ") must be >= plotSize (" + plotSize + ")");
        }
        this.plotSize = plotSize;
        this.plotSpacing = plotSpacing;
        this.minOffset = -(plotSize / 2);
        this.maxOffset = this.minOffset + plotSize - 1;
    }

    public int plotSize() {
        return plotSize;
    }

    public int plotSpacing() {
        return plotSpacing;
    }

    /**
     * 按方形螺旋将地皮编号映射为网格坐标：(0,0), (1,0), (1,1), (0,1), (-1,1), (-1,0)...
     */
    public static GridCoord indexToGrid(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("plot index must be >= 0, got " + index);
        }
        if (index == 0) {
            return new GridCoord(0, 0);
        }
        int x = 0;
        int z = 0;
        int dx = 1;
        int dz = 0;
        int segmentLength = 1;
        int segmentPassed = 0;

        for (int i = 0; i < index; i++) {
            x += dx;
            z += dz;
            segmentPassed++;
            if (segmentPassed == segmentLength) {
                segmentPassed = 0;
                int temp = dx;
                dx = -dz;
                dz = temp;
                if (dz == 0) {
                    segmentLength++;
                }
            }
        }
        return new GridCoord(x, z);
    }

    public int centerX(int gridX) {
        return gridX * plotSpacing;
    }

    public int centerZ(int gridZ) {
        return gridZ * plotSpacing;
    }

    public PlotBounds boundsOf(int gridX, int gridZ) {
        int cx = centerX(gridX);
        int cz = centerZ(gridZ);
        return new PlotBounds(
                gridX,
                gridZ,
                cx,
                cz,
                cx + minOffset,
                cx + maxOffset,
                cz + minOffset,
                cz + maxOffset
        );
    }

    /**
     * 反查方块坐标所属的网格单元；若位于地皮之间的隔离带则返回 {@code null}。
     */
    public GridCoord gridAt(int blockX, int blockZ) {
        int halfSpacing = plotSpacing / 2;
        int gx = Math.floorDiv(blockX + halfSpacing, plotSpacing);
        int gz = Math.floorDiv(blockZ + halfSpacing, plotSpacing);
        PlotBounds bounds = boundsOf(gx, gz);
        return bounds.contains(blockX, blockZ) ? new GridCoord(gx, gz) : null;
    }

    public static long packGrid(int gridX, int gridZ) {
        return (((long) gridX) << 32) ^ (gridZ & 0xFFFFFFFFL);
    }

    public record GridCoord(int x, int z) {
    }

    public record PlotBounds(
            int gridX,
            int gridZ,
            int centerX,
            int centerZ,
            int minX,
            int maxX,
            int minZ,
            int maxZ
    ) {
        public boolean contains(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
    }
}
