package com.mlc.mlc.totalassault.boss.wyvern;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static com.mlc.mlc.totalassault.boss.wyvern.WyvernFlight.*;

/** 冰晶没有方块碰撞，玩家可以穿过。风眼从玩家锁定位置向龙身逐段收拢。 */
final class WyvernRites {
    private BlockDisplay crystal;
    private Location anchor;

    void freeze(Location at) {
        clear();
        anchor = at.clone();
        crystal = at.getWorld().spawn(at, BlockDisplay.class, display -> {
            display.setPersistent(false);
            display.setBlock(Material.BLUE_ICE.createBlockData());
            display.setGlowing(true);
            display.setTransformation(new Transformation(new Vector3f(0, 0, -.85f),
                    new Quaternionf().rotateY(-.7853982f), new Vector3f(1.2f, 2.6f, 1.2f), new Quaternionf()));
        });
    }

    static boolean contacts(Location anchor, Location at) {
        return anchor != null && Math.abs(at.getY() - anchor.getY()) <= 2.6 && horizontal(anchor, at) <= 2;
    }

    boolean shatter(Player viewer, Location at) {
        if (!contacts(anchor,at)) return false;
        WyvernLightShow.breakIce(viewer, anchor);
        clear();
        return true;
    }

    void clear() {
        if (crystal != null) crystal.remove();
        crystal = null;
        anchor = null;
    }

    static Location nextEye(Location previous, Location dragon) {
        double step = Math.min(5, horizontal(previous, dragon));
        return previous.clone().add(heading(previous, dragon).multiply(step));
    }
}
