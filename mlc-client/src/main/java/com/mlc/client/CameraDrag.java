package com.mlc.client;

import com.mlc.common.CameraState;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import static com.mojang.blaze3d.platform.InputConstants.*;

public final class CameraDrag {
    private static KeyMapping adjust;
    private static boolean pan, orbit;

    private CameraDrag() {}

    static void register(KeyMapping.Category category) {
        adjust = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.mlc.camera.adjust",
                Type.MOUSE, MOUSE_BUTTON_MIDDLE, category));
    }

    static void reset() {
        pan = orbit = false;
        if (adjust != null) adjust.setDown(false);
    }

    public static boolean adjusting() {
        return CursorAim.freeCursor() && adjust != null && adjust.isDown();
    }

    static void tick(Minecraft client) {
        while (adjust.consumeClick()) { /* hold binding only */ }
        if (CursorAim.freeCursor() && !CursorAim.inGame(client)) reset();
        if (!adjusting()) pan = orbit = false;
    }

    public static void suppressActions() {
        if (!adjusting()) return;
        var options = Minecraft.getInstance().options;
        stopAction(options.keyAttack);
        stopAction(options.keyUse);
    }

    private static void stopAction(KeyMapping action) {
        action.setDown(false);
        while (action.consumeClick()) { /* discard clicks queued before the modifier */ }
    }

    public static boolean button(int button, boolean down) {
        var client = Minecraft.getInstance();
        if (!CursorAim.freeCursor() || !CursorAim.inGame(client)) return false;
        if (adjust.matches(Type.MOUSE.getOrCreate(button))) {
            adjust.setDown(down);
            pan = orbit = false;
            if (down) suppressActions();
            return true;
        }
        if (button != MOUSE_BUTTON_LEFT && button != MOUSE_BUTTON_RIGHT) return false;
        boolean held = adjusting();
        if (button == MOUSE_BUTTON_LEFT) pan = held && down;
        else orbit = held && down;
        // Always forward releases to clear any vanilla action started before adjustment.
        return down && held;
    }

    public static boolean scroll(double steps) {
        if (!adjusting() || !CursorAim.inGame(Minecraft.getInstance())) return false;
        var s = CameraController.INSTANCE.getTarget();
        double distance = s.distance() * Math.pow(0.9, Math.clamp(steps, -20, 20));
        CameraController.INSTANCE.adjust(new CameraState(s.mode(), s.anchorX(), s.anchorY(), s.anchorZ(),
                s.pitch(), s.yaw(), distance, s.fov(), s.lerpMs()));
        return true;
    }

    public static void move(double x, double y) {
        if (!adjusting() || (!pan && !orbit)) return;
        var client = Minecraft.getInstance();
        if (!CursorAim.inGame(client)) return;
        int width = client.getWindow().getScreenWidth(), height = client.getWindow().getScreenHeight();
        if (width <= 0 || height <= 0) return;
        double dx = (x - client.mouseHandler.xpos()) / width;
        double dy = (y - client.mouseHandler.ypos()) / height;
        var controller = CameraController.INSTANCE;
        controller.adjust(CameraMath.drag(controller.getTarget(), dx, dy, (double)width / height, orbit));
    }
}
