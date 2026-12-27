package com.mlc.common;

import com.google.gson.*;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

public final class ClientProtocol {
    public static final String CHANNEL = "mlc:bridge";
    public static final byte VERSION = 3;
    public static final int MAX_FRAME = 65536 + 6;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final int HELLO = 0x81, ACK = 1, CAMERA = 2, CROP_SYNC = 4, FARM_VITALS = 5; // 0x03 reserved for CameraShake
    private static long lastWarning;
    private ClientProtocol() {}

    public sealed interface Packet permits Hello, Ack, CameraState, CropSyncState, FarmVitals {}
    public record Hello(int clientProtoVer, String modVersion, boolean farmHud) implements Packet {
        public Hello(int clientProtoVer, String modVersion) { this(clientProtoVer, modVersion, false); }
    }

    public record FarmVitals(boolean visible, int stamina, int maximum) implements Packet {
        public static final FarmVitals HIDDEN = new FarmVitals(false, 0, 1);

        public FarmVitals {
            if (maximum < 1 || stamina < 0 || stamina > maximum) throw new IllegalArgumentException("Invalid stamina");
        }
    }
    public record Ack(int serverProtoVer, boolean accepted, String reason) implements Packet {}

    public static byte[] encode(Packet packet) {
        int id = switch (packet) {
            case Hello ignored -> HELLO;
            case Ack ignored -> ACK;
            case CameraState ignored -> CAMERA;
            case CropSyncState ignored -> CROP_SYNC;
            case FarmVitals ignored -> FARM_VITALS;
        };
        byte[] body = JSON.toJson(packet).getBytes(StandardCharsets.UTF_8);
        if (body.length > MAX_FRAME - 6) throw new IllegalArgumentException("oversize frame");
        return ByteBuffer.allocate(body.length + 6).put(VERSION).put((byte) id)
                .putInt(body.length).put(body).array();
    }

    public static Optional<Packet> decode(byte[] bytes) {
        try {
            if (bytes.length < 6 || bytes.length > MAX_FRAME) throw new IllegalArgumentException();
            var buffer = ByteBuffer.wrap(bytes);
            if (buffer.get() != VERSION) throw new IllegalArgumentException();
            int id = Byte.toUnsignedInt(buffer.get());
            if (buffer.getInt() != buffer.remaining()) throw new IllegalArgumentException();
            String text = StandardCharsets.UTF_8.newDecoder().decode(buffer).toString();
            JsonObject body = JSON.fromJson(text, JsonObject.class);
            Packet packet = switch (id) {
                case HELLO -> new Hello(integer(body, "clientProtoVer"), string(body, "modVersion"),
                        body.has("farmHud") && body.get("farmHud").getAsBoolean());
                case ACK -> {
                    if (!body.getAsJsonPrimitive("accepted").isBoolean()) throw new IllegalArgumentException();
                    yield new Ack(integer(body, "serverProtoVer"), body.get("accepted").getAsBoolean(),
                            string(body, "reason"));
                }
                case CAMERA -> {
                    var mode = CameraState.Mode.valueOf(string(body, "mode"));
                    int ms = body.has("lerpMs") ? integer(body, "lerpMs") : mode == CameraState.Mode.NORMAL ? 350 : 400;
                    if (mode == CameraState.Mode.NORMAL) yield CameraState.normal(ms);
                    yield new CameraState(mode, number(body,"anchorX"), number(body,"anchorY"),
                            number(body,"anchorZ"), number(body,"pitch"), number(body,"yaw"),
                            number(body,"distance"), number(body,"fov"), ms);
                }
                case CROP_SYNC -> decodeCropSync(body);
                case FARM_VITALS -> {
                    if (!body.getAsJsonPrimitive("visible").isBoolean()) throw new IllegalArgumentException();
                    yield new FarmVitals(body.get("visible").getAsBoolean(), integer(body, "stamina"), integer(body, "maximum"));
                }
                default -> throw new IllegalArgumentException();
            };
            return Optional.of(packet);
        } catch (RuntimeException | CharacterCodingException ex) {
            warn();
            return Optional.empty();
        }
    }

    private static CropSyncState decodeCropSync(JsonObject body) {
        boolean clear = body.has("clear") && body.getAsJsonPrimitive("clear").isBoolean()
                && body.get("clear").getAsBoolean();
        var upsert = new java.util.ArrayList<CropSyncState.CropEntry>();
        if (body.has("upsert") && body.get("upsert").isJsonArray()) {
            for (var el : body.getAsJsonArray("upsert")) {
                JsonObject obj = el.getAsJsonObject();
                boolean watered = obj.has("watered") && obj.getAsJsonPrimitive("watered").isBoolean()
                        && obj.get("watered").getAsBoolean();
                upsert.add(new CropSyncState.CropEntry(
                        integer(obj, "x"),
                        integer(obj, "y"),
                        integer(obj, "z"),
                        string(obj, "modelKey"),
                        watered
                ));
            }
        }
        var remove = decodeCropPosList(body, "remove");
        var wateredUpsert = decodeCropPosList(body, "wateredUpsert");
        var wateredRemove = decodeCropPosList(body, "wateredRemove");
        return new CropSyncState(clear, upsert, remove, wateredUpsert, wateredRemove);
    }

    private static java.util.List<CropSyncState.CropPos> decodeCropPosList(JsonObject body, String field) {
        var list = new java.util.ArrayList<CropSyncState.CropPos>();
        if (body.has(field) && body.get(field).isJsonArray()) {
            for (var el : body.getAsJsonArray(field)) {
                JsonObject obj = el.getAsJsonObject();
                list.add(new CropSyncState.CropPos(
                        integer(obj, "x"),
                        integer(obj, "y"),
                        integer(obj, "z")
                ));
            }
        }
        return list;
    }

    private static String string(JsonObject body, String key) {
        var value = body.getAsJsonPrimitive(key);
        if (!value.isString()) throw new IllegalArgumentException();
        return value.getAsString();
    }

    private static double number(JsonObject body, String key) {
        var value = body.getAsJsonPrimitive(key);
        if (!value.isNumber()) throw new IllegalArgumentException();
        return value.getAsDouble();
    }

    private static int integer(JsonObject body, String key) {
        double value = number(body, key);
        if (value != (int)value) throw new IllegalArgumentException();
        return (int)value;
    }

    private static synchronized void warn() {
        long now = System.nanoTime();
        if (lastWarning == 0 || now - lastWarning >= 5_000_000_000L) {
            lastWarning = now;
            System.getLogger(CHANNEL).log(System.Logger.Level.WARNING, "丢弃无效的 mlc:bridge 数据包");
        }
    }
}
