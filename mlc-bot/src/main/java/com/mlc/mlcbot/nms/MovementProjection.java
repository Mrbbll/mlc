package com.mlc.mlcbot.nms;

/** Converts desired world-space movement using the yaw active at the physics tick. */
public final class MovementProjection {
    private MovementProjection() { }
    public record Input(float strafe, float forward) { }
    public static Input forYaw(double worldX, double worldZ, float yawDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        return new Input((float) (Math.cos(yaw) * worldX + Math.sin(yaw) * worldZ),
                (float) (-Math.sin(yaw) * worldX + Math.cos(yaw) * worldZ));
    }
}
