package com.mlc.mlc.totalassault.boss;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.logging.Level;

/** 法阵模型是 16×16 的水平面，变换后的边长直接使用场地格数。 */
public final class BossArea {
    public enum Circle {
        DANGER, HOLY, LIGHTNING, SPORES, WEB;
        private final String path = "common/circle/" + name().toLowerCase(java.util.Locale.ROOT);
    }

    private double width, depth, heading;
    private Location anchor;
    private String definition;
    private ItemDisplay display;
    private boolean unavailable;

    private static ItemStack item(String path) {
        ItemStack item = ItemStack.of(Material.PAPER);
        item.editMeta(meta -> meta.setItemModel(new NamespacedKey("mlc", "ta/" + path)));
        return item;
    }

    public boolean circle(Location center, double radius, Circle color) {
        return show(center, color.path, radius * 2, 0);
    }

    public boolean fan(Location center, double radius, double angle, int degrees) {
        return show(center, "common/fan/arc_" + degrees, radius * 2, angle);
    }

    public boolean lane(Location start, Location end, double halfWidth, boolean open) {
        double dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
        Location middle = start.clone().add(dx / 2, 0, dz / 2);
        return show(middle, open ? "common/lane/open" : "common/lane/closed",
                Math.hypot(dx, dz), halfWidth * 2, Math.atan2(dz, dx));
    }

    public boolean show(Location center, String path, double diameter, double angle) {
        return show(center, path, diameter, diameter, angle);
    }

    // 固定的预警只生成一次。石柱消失改变射程时，长条的中心也要重新定位。
    private boolean show(Location center, String path, double x, double z, double angle) {
        if (x <= .01 || z <= .01) {
            clear();
            return false;
        }
        if (display != null && (!display.isValid() || !path.equals(definition) || angle != heading
                || anchor.getWorld() != center.getWorld() || anchor.distanceSquared(center) > .0001)) {
            clear();
        }
        if (display != null) {
            if (width != x || depth != z) {
                var transform = display.getTransformation();
                transform.getScale().set((float) x, 1f, (float) z);
                display.setInterpolationDuration(3);
                display.setInterpolationDelay(0);
                display.setTransformation(transform);
                width = x;
                depth = z;
            }
            return true;
        }
        var world = center.getWorld();
        if (unavailable || world == null) return false;
        try {
            Location floor = center.clone();
            var hit = world.rayTraceBlocks(floor.clone().add(0, .1, 0), new Vector(0, -1, 0),
                    5, FluidCollisionMode.NEVER, true);
            if (hit != null) floor.setY(hit.getHitPosition().getY());
            floor.add(0, .075, 0);
            floor.setYaw(0);
            floor.setPitch(0);
            var stack = item(path);
            width = x;
            depth = z;
            anchor = center.clone();
            heading = angle;
            definition = path;
            display = world.spawn(floor, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setGravity(false);
                d.setBillboard(Display.Billboard.FIXED);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                d.setItemStack(stack);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setViewRange(2);
                d.setShadowRadius(0);
                var transform = d.getTransformation();
                // 客户端绘制物品前绕 Y 轴旋转半圈；扇形图案原始朝向为 +X。
                transform.getLeftRotation().rotationY((float) (Math.PI - angle));
                transform.getScale().set((float) x, 1f, (float) z);
                d.setTransformation(transform);
            });
            return display.isValid();
        } catch (RuntimeException error) {
            clear();
            unavailable = true;
            org.bukkit.Bukkit.getLogger().log(Level.WARNING, "总力战范围贴图生成失败，保留粒子预警 " + path, error);
            return false;
        }
    }

    public void rotate(float angle, int ticks) {
        if (display == null || !display.isValid()) return;
        var transform = display.getTransformation();
        transform.getLeftRotation().rotateY(angle);
        display.setInterpolationDuration(ticks);
        display.setInterpolationDelay(0);
        display.setTransformation(transform);
    }

    public void replace(String path) {
        if (display != null && display.isValid()) display.setItemStack(item(path));
    }

    public void clear() {
        if (display != null) display.remove();
        display = null;
        anchor = null;
        definition = null;
    }
}
