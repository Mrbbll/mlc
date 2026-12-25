package com.mlc.mlc.mlcmain.mlcworld.farm;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.MoistureChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.List;

/**
 * {@code mlcworld} 农场冒险模式切换与地皮边界/协作权限兜底保护。
 * <p>
 * 玩家默认处于冒险模式，需使用特殊农场工具改动农场；
 * 本监听器兜底拦截非成员、地皮外、液体/活塞越界与爆炸破坏。
 */
public final class FarmProtectionListener implements Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled()) {
            return;
        }
        Player player = event.getPlayer();
        if (service.isFarmWorld(player.getWorld())) {
            service.applyAdventureModeIfNeeded(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        FarmService service = FarmService.instance();
        if (service == null) {
            return;
        }
        Player player = event.getPlayer();
        boolean fromFarm = service.isFarmWorld(event.getFrom());
        boolean toFarm = service.isFarmWorld(player.getWorld());
        if (toFarm && service.isEnabled()) {
            service.applyAdventureModeIfNeeded(player);
        } else if (fromFarm && !toFarm) {
            service.restoreGameModeIfNeeded(player);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        FarmService service = activeBorderService(event.getBlock().getLocation());
        if (service == null) {
            return;
        }
        if (!service.canEdit(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            notifyNoPermission(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        FarmService service = activeBorderService(event.getBlock().getLocation());
        if (service == null) {
            return;
        }
        if (!service.canEdit(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            notifyNoPermission(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        FarmService service = activeBorderService(event.getBlock().getLocation());
        if (service == null) {
            return;
        }
        if (!service.canEdit(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            notifyNoPermission(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        FarmService service = activeBorderService(event.getBlock().getLocation());
        if (service == null) {
            return;
        }
        if (!service.canEdit(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            notifyNoPermission(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }
        FarmService service = activeBorderService(clicked.getLocation());
        if (service == null) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            // 农场世界禁止任何人踩踏耕地（包括主人和协作好友）
            if (clicked.getType() == Material.FARMLAND) {
                event.setCancelled(true);
            }
            return;
        }
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && !service.canEdit(event.getPlayer(), clicked.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        FarmService service = activeBorderService(event.getRightClicked().getLocation());
        if (service == null) {
            return;
        }
        if (!service.canEdit(event.getPlayer(), event.getRightClicked().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamageEntity(EntityDamageByEntityEvent event) {
        Entity target = event.getEntity();
        if (target instanceof Player || target instanceof Monster) {
            return;
        }
        FarmService service = activeBorderService(target.getLocation());
        if (service == null) {
            return;
        }
        Player attacker = resolvePlayerAttacker(event.getDamager());
        if (attacker != null && !service.canEdit(attacker, target.getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLiquidFlow(BlockFromToEvent event) {
        FarmService service = activeBorderService(event.getBlock().getLocation());
        if (service == null) {
            return;
        }
        if (!samePlot(service, event.getBlock().getLocation(), event.getToBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        FarmService service = activeBorderService(event.getBlock().getLocation());
        if (service == null) {
            return;
        }
        Block head = event.getBlock().getRelative(event.getDirection());
        if (!samePlot(service, event.getBlock().getLocation(), head.getLocation())) {
            event.setCancelled(true);
            return;
        }
        if (crossesPlotBoundary(service, event.getBlock().getLocation(), event.getBlocks(), event.getDirection().getModX(), event.getDirection().getModZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        FarmService service = activeBorderService(event.getBlock().getLocation());
        if (service == null) {
            return;
        }
        if (crossesPlotBoundary(service, event.getBlock().getLocation(), event.getBlocks(), event.getDirection().getModX(), event.getDirection().getModZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (event.getLocation() != null && activeBorderService(event.getLocation()) != null) {
            event.blockList().clear();
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityTrample(EntityInteractEvent event) {
        Block block = event.getBlock();
        if (block.getType() == Material.FARMLAND && activeFarmWorldService(block.getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFarmlandFade(BlockFadeEvent event) {
        if (event.getBlock().getType() == Material.FARMLAND
                && activeFarmWorldService(event.getBlock().getLocation()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFarmlandDry(MoistureChangeEvent event) {
        Block block = event.getBlock();
        if (block.getType() != Material.FARMLAND || activeFarmWorldService(block.getLocation()) == null) {
            return;
        }
        if (block.getBlockData() instanceof Farmland oldData
                && event.getNewState().getBlockData() instanceof Farmland newData
                && newData.getMoisture() < oldData.getMoisture()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (activeBorderService(event.getBlock().getLocation()) != null) {
            event.blockList().clear();
        }
    }

    private FarmService activeFarmWorldService(Location location) {
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled()) {
            return null;
        }
        return service.isFarmWorld(location.getWorld()) ? service : null;
    }

    private FarmService activeBorderService(Location location) {
        FarmService service = FarmService.instance();
        if (service == null || !service.isEnabled() || !service.config().protectBorders()) {
            return null;
        }
        return service.isFarmWorld(location.getWorld()) ? service : null;
    }

    private boolean samePlot(FarmService service, Location from, Location to) {
        FarmGrid grid = service.grid();
        FarmGrid.GridCoord fromCoord = grid.gridAt(from.getBlockX(), from.getBlockZ());
        FarmGrid.GridCoord toCoord = grid.gridAt(to.getBlockX(), to.getBlockZ());
        return fromCoord != null && fromCoord.equals(toCoord);
    }

    private boolean crossesPlotBoundary(FarmService service, Location origin, List<Block> blocks, int dx, int dz) {
        FarmGrid grid = service.grid();
        FarmGrid.GridCoord originCoord = grid.gridAt(origin.getBlockX(), origin.getBlockZ());
        if (originCoord == null) {
            return true;
        }
        for (Block block : blocks) {
            FarmGrid.GridCoord blockCoord = grid.gridAt(block.getX(), block.getZ());
            FarmGrid.GridCoord destCoord = grid.gridAt(block.getX() + dx, block.getZ() + dz);
            if (!originCoord.equals(blockCoord) || !originCoord.equals(destCoord)) {
                return true;
            }
        }
        return false;
    }

    private Player resolvePlayerAttacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    private void notifyNoPermission(Player player) {
        player.sendActionBar(Component.text("你没有权限操作该农场区域。", NamedTextColor.RED));
    }
}
