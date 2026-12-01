package com.mlc.mlcdomain.listener;

import com.mlc.mlcdomain.dataManager.Databasemanager;
import com.mlc.mlcdomain.dataManager.DomainData;
import com.mlc.mlcdomain.uilts.Checkflag;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPlaceEvent;

public class Playerlistener implements Listener {
    @EventHandler(priority = EventPriority.LOWEST)
    public void PlayerInteract(org.bukkit.event.player.PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        DomainData domainData = Databasemanager.getDomainAt(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4);
        if (domainData == null) {
            return;
        }
        Checkflag.Checkplayerflag(event.getPlayer(), domainData, Flags.PLAYER_INTERACT, event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void PlayerBreakBlock(BlockBreakEvent event) {
        Block block = event.getBlock();
        DomainData domainData = Databasemanager.getDomainAt(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4);
        if (domainData == null) {
            return;
        }
        Checkflag.Checkplayerflag(event.getPlayer(), domainData, Flags.BLOCK_BREAK, event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void PlayerPlaceBlock(BlockPlaceEvent event) {
        Block block = event.getBlock();
        DomainData domainData = Databasemanager.getDomainAt(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4);
        if (domainData == null) {
            return;
        }
        Checkflag.Checkplayerflag(event.getPlayer(), domainData, Flags.BLOCK_PLACE, event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle(EntityPlaceEvent event) {
        Block block = event.getBlock();
        if (!Databasemanager.isProtectedChunk(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4)) {
            return;
        }
        event.setCancelled(true);
    }
}
