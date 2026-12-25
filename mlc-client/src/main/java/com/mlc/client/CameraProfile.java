package com.mlc.client;

import com.mlc.common.CameraState;

/** Offsets are relative to the requested arena, never absolute world coordinates. */
final class CameraProfile {
    double offsetX, offsetY, offsetZ;
    double yawOffset, pitchOffset, distanceOffset, fovOffset;
    int overheadRadius = 2;
    double occlusionConeAngle = 45;

    void validate() {
        for (double value : new double[]{offsetX, offsetY, offsetZ, yawOffset, pitchOffset, distanceOffset,
                fovOffset, occlusionConeAngle}) {
            if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite camera setting");
        }
        overheadRadius = Math.clamp(overheadRadius, 0, 8);
        occlusionConeAngle = Math.clamp(occlusionConeAngle, 5, 90);
    }

    CameraState restore(CameraState base) {
        return new CameraState(base.mode(), base.anchorX() + offsetX, base.anchorY() + offsetY,
                base.anchorZ() + offsetZ, base.pitch() + pitchOffset, base.yaw() + yawOffset,
                base.distance() + distanceOffset, base.fov() + fovOffset, base.lerpMs());
    }

    void capture(CameraState base, CameraState view) {
        offsetX = view.anchorX() - base.anchorX();
        offsetY = view.anchorY() - base.anchorY();
        offsetZ = view.anchorZ() - base.anchorZ();
        yawOffset = Math.IEEEremainder(view.yaw() - base.yaw(), 360);
        pitchOffset = view.pitch() - base.pitch();
        distanceOffset = view.distance() - base.distance();
        fovOffset = view.fov() - base.fov();
    }
}
