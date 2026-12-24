package com.mlc.client;

import com.mlc.common.CameraState;

final class CameraMath {
    private CameraMath() {}

    record Look(float yaw, float pitch) {}

    static CameraState drag(CameraState s, double dx, double dy, double aspect, boolean orbit) {
        double x = s.anchorX(), z = s.anchorZ(), yaw = s.yaw(), pitch = s.pitch();
        if (orbit) {
            yaw += dx * 240;
            pitch += dy * 120;
        } else {
            // Grab the ground: one viewport height at the pivot, projected onto the horizontal plane.
            double span = 2 * s.distance() * Math.tan(Math.toRadians(s.fov()) / 2);
            double left = dx * aspect * span;
            double forward = dy * span / Math.sin(Math.toRadians(pitch));
            double angle = Math.toRadians(yaw);
            x += left * Math.cos(angle) - forward * Math.sin(angle);
            z += left * Math.sin(angle) + forward * Math.cos(angle);
        }
        return new CameraState(s.mode(), x, s.anchorY(), z, pitch, yaw, s.distance(), s.fov(), s.lerpMs());
    }

    static Look lookAt(double dx, double dy, double dz, float yaw) {
        double horizontal = Math.hypot(dx, dz);
        // Avoid rapid 180 degree turns when the pointer crosses the player's feet.
        float pitch = dy > 0 ? (float)-Math.toDegrees(Math.atan2(dy, horizontal)) : 0f;
        if (horizontal < 0.12) return new Look(yaw, pitch);
        double heading = Math.toDegrees(Math.atan2(-dx, dz));
        return new Look((float)(yaw + Math.IEEEremainder(heading - yaw, 360)), pitch);
    }
}
