package com.mlc.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import com.mlc.common.CameraState;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static com.mojang.blaze3d.platform.InputConstants.*;

public final class CameraControls {
    private static final CameraController CAMERA = CameraController.INSTANCE;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().setStrictness(Strictness.STRICT).create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("mlc-camera.json");
    private static CameraProfile profile = new CameraProfile();
    private static CameraState base;

    static int overheadRadius() { return profile.overheadRadius; }
    static double occlusionConeAngle() { return profile.occlusionConeAngle; }

    private enum Control {
        RESET(KEY_HOME), SAVE(KEY_END), TOGGLE(KEY_F7);

        final int code;
        KeyMapping mapping;
        Control(int code) { this.code = code; }

        boolean pressed() {
            boolean clicked = false;
            while (mapping.consumeClick()) clicked = true;
            return clicked;
        }
    }

    private CameraControls() {}

    static void register() {
        var category = KeyMapping.Category.register(Identifier.parse("mlc:camera"));
        CameraDrag.register(category);
        for (Control control : Control.values()) {
            String name = "key.mlc.camera." + control.name().toLowerCase(java.util.Locale.ROOT);
            control.mapping = KeyMappingHelper.registerKeyMapping(new KeyMapping(name, control.code, category));
        }
    }

    static void apply(CameraState state) {
        if (state.mode() == CameraState.Mode.NORMAL) CameraOcclusion.clear();
        CursorAim.changeMode(state.mode() == CameraState.Mode.ARENA_FIXED);
        if (state.mode() == CameraState.Mode.ARENA_FIXED) {
            // The wire format keeps its legacy anchor. Follow mode uses player-relative offsets.
            base = new CameraState(state.mode(), 0, 0, 0, state.pitch(), state.yaw(),
                    state.distance(), state.fov(), state.lerpMs());
            state = base;
            if (CAMERA.getMode() != CameraState.Mode.ARENA_FIXED) {
                profile = load();
                state = profile.restore(base);
            }
        }
        CAMERA.apply(state, System.nanoTime());
        CursorAim.syncMouse(Minecraft.getInstance());
    }

    static void reset(boolean disconnect) {
        CameraOcclusion.clear();
        base = null;
        CAMERA.reset();
        CursorAim.reset(disconnect);
    }

    static void tick(Minecraft client) {
        CameraDrag.tick(client);
        boolean toggle = Control.TOGGLE.pressed(), reset = Control.RESET.pressed(), save = Control.SAVE.pressed();
        CursorAim.syncMouse(client);
        if (!CursorAim.inGame(client)) return;
        if (toggle) {
            apply(CursorAim.freeCursor() ? CameraState.normal(350)
                    : defaultView());
            report(CursorAim.freeCursor() ? "俯视跟随 · 鼠标瞄准" : "已恢复原版视角", null);
            return;
        }
        if (!CursorAim.freeCursor() || base == null) return;
        if (reset) {
            CAMERA.apply(base, System.nanoTime());
            report("镜头已复位，按保存键可清除已保存的偏移", null);
        }
        if (save) {
            profile.capture(base, CAMERA.getTarget());
            try {
                write(profile);
                report("镜头偏移已保存至 mlc-camera.json", null);
            } catch (IOException | RuntimeException ex) {
                report("镜头配置保存失败", ex);
            }
        }
    }
    private static CameraState defaultView() {
        return new CameraState(CameraState.Mode.ARENA_FIXED, 0, 0, 0, 60, 0, 22, 35, 400);
    }

    public static CameraController.Position center(float partialTick) {
        var player = Minecraft.getInstance().player;
        var position = player.getPosition(partialTick);
        return new CameraController.Position(position.x(), position.y() + player.getBbHeight() * 0.5, position.z());
    }

    private static CameraProfile load() {
        try {
            if (Files.notExists(FILE)) {
                var defaults = new CameraProfile();
                write(defaults);
                return defaults;
            }
            var loaded = JSON.fromJson(Files.readString(FILE), CameraProfile.class);
            if (loaded == null) throw new IllegalArgumentException("Empty camera profile");
            loaded.validate();
            return loaded;
        } catch (IOException | RuntimeException ex) {
            report("镜头配置读取失败，使用默认值", ex);
            return new CameraProfile();
        }
    }

    private static void write(CameraProfile settings) throws IOException {
        Files.createDirectories(FILE.getParent());
        Path temp = Files.createTempFile(FILE.getParent(), "mlc-camera", ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(settings));
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void report(String message, Exception ex) {
        if (ex != null) System.getLogger("mlc-camera").log(System.Logger.Level.WARNING, message, ex);
        var player = Minecraft.getInstance().player;
        if (player != null) player.sendOverlayMessage(Component.literal(message));
    }
}
