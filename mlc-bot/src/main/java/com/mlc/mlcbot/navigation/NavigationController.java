package com.mlc.mlcbot.navigation;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

/** Server-thread control boundary for a path executor. */
public interface NavigationController {
    void steer(Vector direction, boolean jump);
    void setSprinting(boolean sprinting);
    void setSneaking(boolean sneaking);
    boolean isOnGround();
    boolean breakBlock(Block block);
    String placeBlock(Material material, Location location);
}
