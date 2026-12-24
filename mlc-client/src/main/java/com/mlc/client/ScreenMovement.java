package com.mlc.client;

/** Minecraft input axes are positive left and positive forward. */
public final class ScreenMovement {
    private ScreenMovement() {}

    public record Input(float left, float forward) {}

    public static Input rotate(double cameraYaw, double playerYaw, float left, float forward) {
        double angle = Math.toRadians(cameraYaw - playerYaw);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        return new Input((float)(left * cos - forward * sin), (float)(left * sin + forward * cos));
    }

    public static float jumpYaw(double cameraYaw, float left, float forward) {
        return (float)(cameraYaw - Math.toDegrees(Math.atan2(left, forward)));
    }
}
