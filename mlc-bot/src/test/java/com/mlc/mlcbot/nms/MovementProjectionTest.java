package com.mlc.mlcbot.nms;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MovementProjectionTest {
    @Test void worldDirectionIsPreservedAcrossYawChanges() {
        for (float yaw : new float[]{0, 45, 90, 180, -90}) {
            var input = MovementProjection.forYaw(1, 0, yaw);
            double angle = Math.toRadians(yaw);
            double worldX = input.strafe() * Math.cos(angle) - input.forward() * Math.sin(angle);
            double worldZ = input.strafe() * Math.sin(angle) + input.forward() * Math.cos(angle);
            assertEquals(1, worldX, 1e-6);
            assertEquals(0, worldZ, 1e-6);
        }
    }
}
