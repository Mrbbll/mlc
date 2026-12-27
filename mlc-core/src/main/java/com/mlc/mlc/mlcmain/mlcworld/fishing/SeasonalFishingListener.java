package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.Material;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * 监听 {@code mlcworld} 与大厅世界的钓鱼事件，完全独立于原生存钓鱼。
 */
public final class SeasonalFishingListener implements Listener {
    private final SeasonalFishingService service;

    public SeasonalFishingListener(SeasonalFishingService service) {
        this.service = service;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onTackleShortcut(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !event.getPlayer().isSneaking()
                || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)
                || event.useItemInHand() == org.bukkit.event.Event.Result.DENY
                || !service.gearItemFactory().isSeasonalRod(event.getItem())
                || !FarmCommand.canOpen(event.getPlayer())) return;
        event.setCancelled(true);
        SeasonalFishingTackleMenu.open(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        if (!MlcWorldService.isManagedWorld(player.getWorld())) {
            return;
        }
        ItemStack rodItem = resolveRodItem(player, event.getHand());
        if (event.getState() == PlayerFishEvent.State.FISHING) {
            FishingGearConfig.TackleStats stats = service.resolveStats(rodItem);
            double red = stats.clampedWaitReduction();
            if (red > 0.001) {
                FishHook hook = event.getHook();
                int minWait = Math.max(20, (int) Math.round(hook.getMinWaitTime() * (1.0 - red)));
                int maxWait = Math.max(minWait + 10, (int) Math.round(hook.getMaxWaitTime() * (1.0 - red)));
                hook.setWaitTime(minWait, maxWait);
            }
            return;
        }
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
            return;
        }
        // 移除原版鱼类实体掉落，发放 mlcworld 独立季节鱼
        if (event.getCaught() != null) {
            event.getCaught().remove();
        }
        event.setExpToDrop(0);
        service.handleCatch(player, event.getHook().getLocation(), rodItem);
    }

    private static ItemStack resolveRodItem(Player player, EquipmentSlot hand) {
        if (hand != null) {
            ItemStack inHand = player.getInventory().getItem(hand);
            if (inHand != null && inHand.getType() == Material.FISHING_ROD) {
                return inHand;
            }
        }
        ItemStack main = player.getInventory().getItemInMainHand();
        if (main.getType() == Material.FISHING_ROD) {
            return main;
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        if (off.getType() == Material.FISHING_ROD) {
            return off;
        }
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        service.evictCache(event.getPlayer().getUniqueId());
    }
}
