package com.mlc.common;

public final class ClientProtocol {
    public static final String CHANNEL = "mlc:hello";
    public static final byte VERSION = 1;

    private ClientProtocol() {}

    public static boolean compatible(byte[] message) {
        return message.length == 1 && message[0] == VERSION;
    }
}
