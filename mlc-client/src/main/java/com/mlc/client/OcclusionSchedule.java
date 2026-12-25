package com.mlc.client;

import com.mlc.client.CameraController.Position;
import net.minecraft.world.phys.Vec3;

/** Coalesce changes before doing any terrain work. All timestamps are monotonic nanoseconds. */
final class OcclusionSchedule {
    private static final long BATCH = 100_000_000L;
    private static final long SETTLE = 75_000_000L;
    private static final double JITTER_SQ = 0.125 * 0.125;

    record View(Position camera, Vec3 feet, double height, int radius, double angle) {
        boolean smallChangeFrom(View other) {
            return height == other.height && radius == other.radius && angle == other.angle
                    && feet.distanceToSqr(other.feet) < JITTER_SQ
                    && distanceSquared(camera, other.camera) < JITTER_SQ;
        }

        private static double distanceSquared(Position a, Position b) {
            double x = a.x() - b.x(), y = a.y() - b.y(), z = a.z() - b.z();
            return x * x + y * y + z * z;
        }
    }

    private View observed, applied;
    private long changedAt, appliedAt;

    boolean accept(View next, long now) {
        if (!next.equals(observed)) {
            observed = next;
            changedAt = now;
        }
        if (next.equals(applied)) return false;
        if (applied != null && (now - appliedAt < BATCH
                || (now - changedAt < SETTLE && next.smallChangeFrom(applied)))) return false;
        applied = next;
        appliedAt = now;
        return true;
    }

    void reset() {
        observed = applied = null;
    }
}
