package com.mlc.mlcbot.management.ai;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Lockable;
import org.bukkit.block.Container;
import org.bukkit.inventory.Inventory;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Physical reach is stricter than visual perception through glass. */
final class AiBlockAccess {
    private AiBlockAccess() {}

    static boolean reachable(Location eye, Block block) {
        World world = block.getWorld();
        return world.equals(eye.getWorld()) && world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                && eye.distanceSquared(block.getLocation().add(.5, .5, .5)) <= 20.25
                && AiPerception.visibleBlockAnyFace(eye, block);
    }

    static boolean usable(Block block) {
        var state = block.getState(false);
        if (state instanceof Lockable lock && lock.isLocked()) return false;
        return !(state instanceof Chest) || !block.getRelative(0, 1, 0).getType().isOccluding();
    }

    // CraftInventory equality compares the underlying container, including same-material replacements.
    static Inventory inventory(Block block) {
        if (!block.getLocation().isChunkLoaded() || !(block.getState(false) instanceof Container container)) return null;
        return container instanceof Chest chest ? chest.getBlockInventory() : container.getInventory();
    }

    static boolean interact(Player player, Block block) {
        if (!reachable(player.getEyeLocation(), block) || !usable(block)) return false;
        var type = block.getType();
        Inventory before = inventory(block);
        var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                player.getInventory().getItemInMainHand(), block, org.bukkit.block.BlockFace.UP, EquipmentSlot.OFF_HAND);
        player.getServer().getPluginManager().callEvent(event);
        return event.useInteractedBlock() != Event.Result.DENY && reachable(player.getEyeLocation(), block)
                && block.getType() == type && usable(block) && java.util.Objects.equals(before, inventory(block));
    }
}
