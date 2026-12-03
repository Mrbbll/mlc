package com.mlc.network;

import java.util.Locale;

final class NetworkUtils {
    private static final int MTU = 1500;
    private static final int IP_HEADER_SIZE = 20;
    private static final int TCP_HEADER_SIZE = 20;
    private static final int L2_OVERHEAD = 12 + 2 + 4;
    private static final int L1_OVERHEAD = 7 + 1 + 12;
    private static final int FRAME_OVERHEAD = IP_HEADER_SIZE + TCP_HEADER_SIZE;
    private static final int MIN_PAYLOAD = 46;
    private static final int MAX_PAYLOAD = MTU - FRAME_OVERHEAD;

    record EstimatorOptions(boolean includePadding, boolean includeLayer2, boolean includeLayer1) {
        static final EstimatorOptions DEFAULT = new EstimatorOptions(false, false, false);
    }

    private NetworkUtils() {}

    static int estimatePackets(int size) {
        if (size <= 0) return 0;
        return (size + (MAX_PAYLOAD - 1)) / MAX_PAYLOAD;
    }

    static int estimateWireFrameBytes(int size, EstimatorOptions options) {
        if (size <= 0) return 0;
        int frames = (size + (MAX_PAYLOAD - 1)) / MAX_PAYLOAD;
        int totalBytes = size + frames * FRAME_OVERHEAD;
        if (options.includePadding()) {
            int fills = MIN_PAYLOAD - (size - (frames - 1) * MAX_PAYLOAD);
            if (fills > 0) totalBytes += fills;
        }
        if (options.includeLayer2()) {
            totalBytes += frames * L2_OVERHEAD;
        }
        if (options.includeLayer1()) {
            totalBytes += frames * L1_OVERHEAD;
        }
        return totalBytes;
    }

    static String formatTraffic(long bytesPerSec, boolean bits) {
        long value = bits ? bytesPerSec * 8L : bytesPerSec;
        if (bits) {
            return formatScaled(value, 1000.0, "bps", "Kbps", "Mbps", "Gbps");
        }
        return formatScaled(value, 1024.0, "B/s", "KiB/s", "MiB/s", "GiB/s");
    }

    static String formatBytes(long bytes) {
        return formatScaled(bytes, 1024.0, "B", "KiB", "MiB", "GiB");
    }

    private static String formatScaled(long value, double step, String u0, String u1, String u2, String u3) {
        double v = value;
        if (v < step) return value + " " + u0;
        v /= step;
        if (v < step) return String.format(Locale.ROOT, "%.2f %s", v, u1);
        v /= step;
        if (v < step) return String.format(Locale.ROOT, "%.2f %s", v, u2);
        v /= step;
        return String.format(Locale.ROOT, "%.2f %s", v, u3);
    }
}
