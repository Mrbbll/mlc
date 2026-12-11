package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.aiplayer.api.VirtualPlayerAdapter;
import com.mlc.mlcbot.navigation.NavigationController;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

/** Adapts planned actions to the real server-side player and Bukkit protection events. */
final class AiNavigationController implements NavigationController {
    private final VirtualPlayerAdapter player;
    AiNavigationController(VirtualPlayerAdapter player) { this.player = player; }
    @Override public void steer(Vector direction, boolean jump) { player.steer(direction, jump); }
    @Override public void setSprinting(boolean sprinting) { player.player().setSprinting(sprinting); }
    @Override public void setSneaking(boolean sneaking) { player.player().setSneaking(sneaking); }
    @Override public boolean isOnGround() { return com.mlc.mlcbot.nms.EntityGroundState.isOnGround(player.player()); }
    @Override public boolean breakBlock(Block block) { return player.player().breakBlock(block); }
    @Override public String placeBlock(Material material, Location location) {
        return AiWorldActions.placeBlockFromInventory(player, material, location);
    }
}
