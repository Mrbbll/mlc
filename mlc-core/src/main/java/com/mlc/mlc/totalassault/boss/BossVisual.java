package com.mlc.mlc.totalassault.boss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;

/** 临时方块特效以底面中心为锚点，移除由持有它的技能负责。 */
public final class BossVisual {
    private BossVisual() {}

    public static BlockDisplay block(Location at, Material type, float width, float height, float depth) {
        Location anchor = at.clone();
        anchor.setYaw(0);
        anchor.setPitch(0);
        return anchor.getWorld().spawn(anchor, BlockDisplay.class, display -> {
            display.setPersistent(false);
            display.setGravity(false);
            display.setBlock(type.createBlockData());
            display.setBrightness(new Display.Brightness(13, 13));
            display.setTeleportDuration(1);
            shape(display, 0, 0, 0, width, height, depth, 0);
        });
    }

    public static void shape(BlockDisplay display, float x, float y, float z,
                             float width, float height, float depth, int ticks) {
        var transform = display.getTransformation();
        transform.getTranslation().set(x - width / 2, y, z - depth / 2);
        transform.getScale().set(width, height, depth);
        display.setInterpolationDuration(ticks);
        display.setInterpolationDelay(0);
        display.setTransformation(transform);
    }
}
