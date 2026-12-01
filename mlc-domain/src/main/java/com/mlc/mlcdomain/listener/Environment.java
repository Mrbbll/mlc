package com.mlc.mlcdomain.listener;

import com.mlc.mlcdomain.dataManager.Databasemanager;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;

public class Environment implements Listener {

    /**
     * 检查实体所在区块是否在高等级领地内 (level >= 3)。
     * 直接通过坐标位运算计算区块坐标，避免触发区块表查询与字符串拼接。
     */
    private static boolean isProtectedEntity(Entity entity) {
        return Databasemanager.isProtectedChunk(
                entity.getWorld().getName(),
                Location.locToBlock(entity.getX()) >> 4,
                Location.locToBlock(entity.getZ()) >> 4);
    }

    /**
     * 检查方块所在区块是否在高等级领地内 (level >= 3)。
     */
    private static boolean isProtectedBlock(Block block) {
        return Databasemanager.isProtectedChunk(
                block.getWorld().getName(),
                block.getX() >> 4,
                block.getZ() >> 4);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle(EntityDamageByEntityEvent event) {
        if (isProtectedEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle1(EntityExplodeEvent event) {
        if (isProtectedEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle2(BlockExplodeEvent event) {
        if (isProtectedBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle3(HangingBreakByEntityEvent event) {
        if (isProtectedEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle4(EntityTeleportEvent event) {
        if (isProtectedEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle5(CreatureSpawnEvent event) {
        if (isProtectedEntity(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle6(BlockIgniteEvent event) {
        if (isProtectedBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle7(BlockFormEvent event) {
        if (isProtectedBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle8(BlockFadeEvent event) {
        if (isProtectedBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle9(BlockFromToEvent event) {
        if (isProtectedBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void handle10(BlockPistonExtendEvent event) {
        if (isProtectedBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }
}
