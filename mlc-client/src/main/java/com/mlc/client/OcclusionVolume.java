package com.mlc.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Immutable geometry shared by the cursor and terrain workers. Never retains world data. */
public final class OcclusionVolume {
    private final double ox, oy, oz, nx, ny, nz, length, slope, lowTop;
    private final int cx, cz, radius, aboveHead, bottom;
    private final double minX, maxX, minZ, maxZ;
    private final double spreadX, spreadY, spreadZ;

    OcclusionVolume(OcclusionSchedule.View view) {
        var feet = view.feet();
        var camera = view.camera();
        ox = feet.x();
        oy = feet.y() + view.height() * 0.75;
        oz = feet.z();
        lowTop = feet.y() + 1;
        bottom = (int)Math.floor(lowTop);
        aboveHead = Math.max(bottom, (int)Math.ceil(feet.y() + view.height()));
        cx = (int)Math.floor(ox);
        cz = (int)Math.floor(oz);
        radius = view.radius();
        double dx = camera.x() - ox, dy = camera.y() - oy, dz = camera.z() - oz;
        length = Math.hypot(Math.hypot(dx, dy), dz);
        double scale = length > 0 ? 1 / length : 0;
        nx = dx * scale;
        ny = dy * scale;
        nz = dz * scale;
        slope = Math.tan(Math.toRadians(view.angle() / 2));
        spreadX = slope * Math.sqrt(Math.max(0, 1 - nx * nx));
        spreadY = slope * Math.sqrt(Math.max(0, 1 - ny * ny));
        spreadZ = slope * Math.sqrt(Math.max(0, 1 - nz * nz));
        double rx = length * spreadX;
        double rz = length * spreadZ;
        minX = Math.min(cx - radius, camera.x() - rx);
        maxX = Math.max(cx + radius + 1, camera.x() + rx);
        minZ = Math.min(cz - radius, camera.z() - rz);
        maxZ = Math.max(cz + radius + 1, camera.z() + rz);
    }

    boolean intersectsColumn(int x, int z) {
        return x + 16 >= minX && x <= maxX && z + 16 >= minZ && z <= maxZ;
    }

    boolean intersectsSection(int x, int y, int z) {
        if (y + 15 < bottom) return false;
        if (y + 15 >= aboveHead && x <= cx + radius && x + 15 >= cx - radius
                && z <= cz + radius && z + 15 >= cz - radius) return true;
        // A 16-cube fits inside a sphere of radius 8*sqrt(3).
        return cone(x + 8 - ox, y + 8 - oy, z + 8 - oz, 14);
    }

    private boolean cone(double dx, double dy, double dz, double padding) {
        if (length < 1) return false;
        double depth = dx * nx + dy * ny + dz * nz;
        if (depth < -padding || depth > length + padding) return false;
        double r = Math.min(length, depth + padding) * slope + padding;
        return dx * dx + dy * dy + dz * dz - depth * depth <= r * r;
    }

    boolean contains(int x, int y, int z) {
        if (y < bottom) return false;
        if (y >= aboveHead && Math.abs(x - cx) <= radius && Math.abs(z - cz) <= radius) return true;
        return cone(x + 0.5 - ox, y + 0.5 - oy, z + 0.5 - oz, 0);
    }

    boolean partialRow(int y) { return y == bottom && y < lowTop; }

    boolean sameSection(OcclusionVolume other, int x, int y, int z) {
        if (lowTop != other.lowTop) return false;
        if (fullyInside(x, y, z) && other.fullyInside(x, y, z)) return true;
        return cx == other.cx && cz == other.cz && radius == other.radius && aboveHead == other.aboveHead
                && !cone(x + 8 - ox, y + 8 - oy, z + 8 - oz, 14)
                && !other.cone(x + 8 - other.ox, y + 8 - other.oy, z + 8 - other.oz, 14);
    }

    private boolean fullyInside(int x, int y, int z) {
        double dx = x + 8 - ox, dy = y + 8 - oy, dz = z + 8 - oz;
        double depth = dx * nx + dy * ny + dz * nz;
        double innerRadius = (depth - 14) * slope - 14;
        return depth + 14 <= length && innerRadius >= 0
                && dx * dx + dy * dy + dz * dz - depth * depth <= innerRadius * innerRadius;
    }

    boolean sameFloor(OcclusionVolume other) { return lowTop == other.lowTop; }

    // At a fixed Y only a slice of the cone can contribute. Bound its axial depth,
    // then project that interval onto X/Z before comparing individual block centers.
    void includeLayer(int y, SectionRefresh.Bounds bounds) {
        if (y < bottom) return;
        if (y >= aboveHead) bounds.include(cx - radius, cx + radius, cz - radius, cz + radius);
        if (length < 1) return;
        double dy = y + 0.5 - oy;
        double low = ny - spreadY, high = ny + spreadY;
        double start = 0, end = length;
        if (low > 0) end = Math.min(end, dy / low);
        if (low < 0) start = Math.max(start, dy / low);
        if (high > 0) start = Math.max(start, dy / high);
        if (high < 0) end = Math.min(end, dy / high);
        if (start > end + 1e-7) return;
        bounds.include(minBlock(ox, nx - spreadX, start, end), maxBlock(ox, nx + spreadX, start, end),
                minBlock(oz, nz - spreadZ, start, end), maxBlock(oz, nz + spreadZ, start, end));
    }

    private static int minBlock(double origin, double rate, double start, double end) {
        return (int)Math.ceil(origin + rate * (rate < 0 ? end : start) - 0.5000001);
    }

    private static int maxBlock(double origin, double rate, double start, double end) {
        return (int)Math.floor(origin + rate * (rate < 0 ? start : end) - 0.4999999);
    }

    public boolean hides(BlockGetter level, BlockState state, int x, int y, int z) {
        if (state.isAir() || !contains(x, y, z)) return false;
        if (!partialRow(y)) return true;
        var shape = state.getShape(level, new BlockPos(x, y, z));
        return !shape.isEmpty() && y + shape.max(Direction.Axis.Y) > lowTop;
    }
}
