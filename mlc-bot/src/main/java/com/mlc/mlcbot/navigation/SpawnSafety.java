package com.mlc.mlcbot.navigation;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;

/** Shared terrain and occupancy checks for entity spawn locations. */
public final class SpawnSafety {
    private SpawnSafety() { }

    public static boolean canSpawn(Location at) {
        if (!BotNavigator.canStand(at) || !at.getWorld().getWorldBorder().isInside(at)) return false;
        BoundingBox box = new BoundingBox(at.getX() - 0.3, at.getY(), at.getZ() - 0.3,
                at.getX() + 0.3, at.getY() + 1.8, at.getZ() + 0.3);
        return at.getWorld().getNearbyEntities(box).isEmpty();
    }
}
