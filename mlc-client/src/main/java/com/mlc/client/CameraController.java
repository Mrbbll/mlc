package com.mlc.client;

import com.mlc.common.CameraState;
import static com.mlc.common.CameraState.Mode;

public final class CameraController {
    public static final CameraController INSTANCE = new CameraController();
    public record Position(double x, double y, double z) {}
    public record Pose(Position pos, double yaw, double pitch, double fov) {}

    private CameraState target = CameraState.normal(0);
    private Pose current, start, fixed;
    private long since;
    private boolean active;

    public boolean isCustomActive() { return active; }
    public Mode getMode() { return target.mode(); }
    public CameraState getTarget() { return target; }
    public double getCurrentYaw() { return current == null ? 0 : current.yaw(); }
    public double getCurrentPitch() { return current == null ? 0 : current.pitch(); }
    public Position getCameraPos() { return current == null ? null : current.pos(); }

    public void reset() {
        current = start = fixed = null;
        target = CameraState.normal(0);
        active = false;
    }

    public void apply(CameraState next, long now) {
        target = next;
        fixed = next.mode() == Mode.NORMAL ? null : aim(next);
        start = current;
        since = now;
        active = fixed != null || (active && next.lerpMs() > 0);
    }

    // Change the destination without restarting the active smoothstep every render frame.
    void adjust(CameraState view) {
        target = view;
        fixed = aim(view);
    }

    private static Pose aim(CameraState s) {
        double yaw = Math.toRadians(s.yaw()), pitch = Math.toRadians(s.pitch());
        double horizontal = s.distance() * Math.cos(pitch);
        Position pos = new Position(s.anchorX() + Math.sin(yaw) * horizontal,
                s.anchorY() + Math.sin(pitch) * s.distance(),
                s.anchorZ() - Math.cos(yaw) * horizontal);
        return new Pose(pos, s.yaw(), s.pitch(), s.fov());
    }

    // On the first fully vanilla frame let vanilla compute its own collision distance.
    public boolean bypassZoom(long now) {
        return active && (fixed != null || now - since < target.lerpMs() * 1_000_000L);
    }

    public Pose frame(Pose vanilla, long now) {
        return frame(vanilla, now, null);
    }

    public Pose frame(Pose vanilla, long now, Position center) {
        if (!active) return current = vanilla;
        if (start == null) start = vanilla;
        Pose end = fixed == null ? vanilla : fixed;
        if (fixed != null && center != null) {
            Position p = fixed.pos();
            end = new Pose(new Position(center.x() + p.x(), center.y() + p.y(), center.z() + p.z()),
                    fixed.yaw(), fixed.pitch(), fixed.fov());
        }
        double t = target.lerpMs() == 0 ? 1 : Math.clamp((now - since) / (target.lerpMs() * 1e6), 0, 1);
        if (t == 1) {
            active = fixed != null;
            return current = end;
        }
        t = t * t * (3 - 2 * t);
        Position a = start.pos(), b = end.pos();
        Position pos = new Position(a.x() + (b.x() - a.x()) * t, a.y() + (b.y() - a.y()) * t,
                a.z() + (b.z() - a.z()) * t);
        return current = new Pose(pos, start.yaw() + Math.IEEEremainder(end.yaw() - start.yaw(), 360) * t,
                start.pitch() + (end.pitch() - start.pitch()) * t, start.fov() + (end.fov() - start.fov()) * t);
    }
}
