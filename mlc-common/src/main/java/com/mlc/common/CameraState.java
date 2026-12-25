package com.mlc.common;

public record CameraState(Mode mode, double anchorX, double anchorY, double anchorZ,
                          double pitch, double yaw, double distance, double fov, int lerpMs)
        implements ClientProtocol.Packet {
    public enum Mode { NORMAL, ARENA_FIXED } // FOLLOW_FARM reserved

    public CameraState {
        if (mode == null) throw new IllegalArgumentException("mode");
        anchorX = limit(anchorX, -30_000_000, 30_000_000);
        anchorY = limit(anchorY, -2048, 2048);
        anchorZ = limit(anchorZ, -30_000_000, 30_000_000);
        pitch = limit(pitch, 10, 89);
        yaw = Math.IEEEremainder(limit(yaw, -Double.MAX_VALUE, Double.MAX_VALUE), 360);
        distance = limit(distance, 4, Double.MAX_VALUE);
        fov = limit(fov, 15, 90);
        lerpMs = Math.clamp(lerpMs, 0, 5000);
    }

    private static double limit(double value, double min, double max) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("non-finite camera value");
        return Math.clamp(value, min, max);
    }

    public static CameraState normal(int ms) {
        return new CameraState(Mode.NORMAL, 0, 0, 0, 60, 0, 22, 35, ms);
    }

    public static CameraState parse(String action, String[] args, double x, double y, double z) {
        if ("normal".equals(action) && args.length <= 1)
            return normal(args.length == 0 ? 350 : Integer.parseInt(args[0]));
        if (!"fixed".equals(action) || args.length < 3 || args.length > 8)
            throw new IllegalArgumentException("camera arguments");
        return new CameraState(Mode.ARENA_FIXED, coord(args[0], x), coord(args[1], y), coord(args[2], z),
                args.length > 3 ? Double.parseDouble(args[3]) : 60,
                args.length > 4 ? Double.parseDouble(args[4]) : 0,
                args.length > 5 ? Double.parseDouble(args[5]) : 22,
                args.length > 6 ? Double.parseDouble(args[6]) : 35,
                args.length > 7 ? Integer.parseInt(args[7]) : 400);
    }

    private static double coord(String input, double base) {
        if (!input.startsWith("~")) return Double.parseDouble(input);
        return input.length() == 1 ? base : base + Double.parseDouble(input.substring(1));
    }
}
