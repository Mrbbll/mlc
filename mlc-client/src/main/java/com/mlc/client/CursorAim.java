package com.mlc.client;

import com.mlc.common.CameraState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class CursorAim {
    private static Vec3 target;
    private static BlockHitResult outline;

    public static BlockHitResult outline() { return freeCursor() ? outline : null; }
    private static boolean restoreMouse;
    private static Float previousPitch;

    private CursorAim() {}

    public static boolean freeCursor() {
        return CameraController.INSTANCE.getMode() == CameraState.Mode.ARENA_FIXED;
    }

    public static Vec3 target() { return target; }

    static boolean inGame(Minecraft client) {
        return client.player != null && client.level != null && !client.player.isDeadOrDying()
                && client.gui.screen() == null && client.gui.overlay() == null
                && client.isWindowActive() && !client.isPaused();
    }

    static void syncMouse(Minecraft client) {
        if (freeCursor()) {
            restoreMouse = true;
            if (client.mouseHandler.isMouseGrabbed()) client.mouseHandler.releaseMouse();
        } else if (restoreMouse && inGame(client)) {
            restoreMouse = false;
            client.mouseHandler.grabMouse();
        }
    }

    static void reset(boolean disconnect) {
        target = null;
        outline = null;
        CameraDrag.reset();
        previousPitch = null;
        if (disconnect) restoreMouse = false;
    }

    static void changeMode(boolean entering) {
        target = null;
        outline = null;
        CameraDrag.reset();
        var player = Minecraft.getInstance().player;
        if (entering && player != null && previousPitch == null) {
            previousPitch = player.getXRot();
            if (previousPitch > 0) player.setXRot(0);
        } else if (!entering && previousPitch != null && player != null) {
            player.setXRot(previousPitch);
            previousPitch = null;
        }
    }

    private static BlockHitResult miss(Vec3 point) {
        return BlockHitResult.miss(point, Direction.UP, BlockPos.containing(point));
    }

    public static HitResult pick(HitResult vanilla, float partialTick) {
        if (!freeCursor()) return vanilla;
        outline = null;
        var client = Minecraft.getInstance();
        var player = client.player;
        var camera = client.gameRenderer.mainCamera();
        if (!inGame(client) || !camera.isInitialized() || camera.entity() != player || player.isPassenger())
            return vanilla;
        var origin = camera.position();
        if (CameraDrag.adjusting()) return miss(origin);
        target = null;
        var window = client.getWindow();
        int width = window.getScreenWidth(), height = window.getScreenHeight();
        double x = client.mouseHandler.xpos(), y = client.mouseHandler.ypos();
        if (x < 0 || x >= width || y < 0 || y >= height) return miss(origin);

        var direction = camera.getNearPlane(camera.getFov())
                .getPointOnPlane((float)(2 * x / width - 1), (float)(1 - 2 * y / height)).normalize();
        var block = client.level.clip(new ClipContext(origin, origin.add(direction.scale(256)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        // Only search as far as the first block. Bound sky rays to avoid querying distant chunks.
        double length = Math.min(origin.distanceTo(block.getLocation()), origin.distanceTo(player.position()) + 16);
        var end = origin.add(direction.scale(length));
        var entity = ProjectileUtil.getEntityHitResult(player, origin, end, new AABB(origin, end).inflate(1),
                EntitySelector.CAN_BE_PICKED, length * length);
        if (entity == null && block.getType() == HitResult.Type.MISS) return block;
        HitResult hit = entity == null ? block : entity;
        if (entity == null) outline = block;
        target = hit.getLocation();
        var eye = player.getEyePosition(partialTick);
        var look = CameraMath.lookAt(target.x() - eye.x(), target.y() - eye.y(), target.z() - eye.z(), player.getYRot());
        player.setYRot(look.yaw());
        player.setYHeadRot(look.yaw());
        player.setYBodyRot(look.yaw());
        player.setXRot(look.pitch());

        // Preview range is independent of interaction range. Check reach and obstruction from the player.
        if (hit instanceof EntityHitResult) {
            var range = player.getActiveItem().get(DataComponents.ATTACK_RANGE);
            if (!target.closerThan(eye, player.entityInteractionRange())
                    && (range == null || !range.isInRange(player, target))) return miss(target);
        } else if (!target.closerThan(eye, player.blockInteractionRange())) {
            return miss(target);
        }
        var obstruction = client.level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
        if (obstruction.getType() == HitResult.Type.BLOCK
                && (entity != null || !obstruction.getBlockPos().equals(block.getBlockPos()))) return miss(target);
        return hit;
    }
}
