package com.mlc.mlc.mlcmain.fish.listener;

import com.mlc.mlc.mlcmain.fish.FishBait;
import com.mlc.mlc.mlcmain.fish.FishTreasureConfig;
import com.mlc.mlc.mlcmain.fish.FishingEffects;
import com.mlc.mlc.mlcmain.fish.FishingService;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldService;
import org.bukkit.Material;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.EnumSet;
import java.util.Set;

/** 监听原版钓鱼生命周期，接管收竿并驱动卡点指针小游戏。 */
public final class FishingListener implements Listener {

    private static final Set<Material> VANILLA_FISH_MATERIALS = EnumSet.of(
            Material.COD,
            Material.SALMON,
            Material.TROPICAL_FISH,
            Material.PUFFERFISH
    );

    private final FishingEffects effects;
    private final FishingService service;

    public FishingListener(FishingEffects effects, FishingService service) {
        this.effects = effects;
        this.service = service;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        if (MlcWorldService.isManagedWorld(player.getWorld())) {
            return;
        }
        if (service.isInMinigame(player)) {
            event.setCancelled(true);
            return;
        }

        switch (event.getState()) {
            case FISHING -> {
                FishHook hook = event.getHook();
                EquipmentSlot rodHand = resolveRodHand(player, event.getHand());
                if (rodHand != null) {
                    EquipmentSlot baitHand = (rodHand == EquipmentSlot.HAND) ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
                    if (FishBait.fromItem(player.getInventory().getItem(baitHand)) == FishBait.SWIFT) {
                        int minWait = Math.min(hook.getMinWaitTime(), 40);
                        int maxWait = Math.max(minWait, Math.min(hook.getMaxWaitTime(), 160));
                        hook.setWaitTime(minWait, maxWait);
                    }
                }
                effects.cast(player, hook, rodHand);
            }
            case BITE -> effects.bite(player, event.getHook());
            case LURED, FAILED_ATTEMPT -> { }
            case CAUGHT_FISH -> {
                EquipmentSlot rodHand = resolveRodHand(player, event.getHand());
                if (rodHand == null) {
                    effects.remove(player);
                    return;
                }
                ItemStack bonusTreasure = null;
                if (event.getCaught() instanceof Item caughtItem) {
                    ItemStack caughtStack = caughtItem.getItemStack();
                    if (!VANILLA_FISH_MATERIALS.contains(caughtStack.getType())) {
                        bonusTreasure = caughtStack.clone();
                    }
                }
                event.setCancelled(true);
                service.startMinigame(player, event.getHook(), rodHand, bonusTreasure, false);
            }
            case REEL_IN, IN_GROUND -> {
                if (effects.isLavaBiting(player, event.getHook())) {
                    EquipmentSlot rodHand = resolveRodHand(player, event.getHand());
                    if (rodHand != null) {
                        event.setCancelled(true);
                        service.startMinigame(player, event.getHook(), rodHand, null, true);
                        return;
                    }
                }
                effects.remove(player);
            }
            case CAUGHT_ENTITY -> effects.remove(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        if (service.isInMinigame(player)) {
            event.setCancelled(true);
            service.handleStrike(player, event.getHand());
            return;
        }

        ItemStack item = event.getItem();
        if (FishTreasureConfig.isTreasureChest(item)) {
            event.setCancelled(true);
            EquipmentSlot hand = event.getHand();
            if (hand != null) {
                if (item.getAmount() <= 1) {
                    player.getInventory().setItem(hand, null);
                } else {
                    item.setAmount(item.getAmount() - 1);
                }
            }
            FishTreasureConfig.openTreasureChest(player);
            return;
        }

        if (action == Action.RIGHT_CLICK_BLOCK && FishBait.fromItem(item) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemHeld(PlayerItemHeldEvent event) {
        if (service.isInMinigame(event.getPlayer())) {
            service.cancel(event.getPlayer(), "<#ff8a80>切换手持物品，钓鱼中断");
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (service.isInMinigame(event.getPlayer())) {
            event.setCancelled(true);
            service.cancel(event.getPlayer(), "<#ff8a80>切换副手，钓鱼中断");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        service.cancel(event.getPlayer(), null);
        effects.remove(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        service.cancel(event.getEntity(), null);
        effects.remove(event.getEntity());
    }

    private static EquipmentSlot resolveRodHand(Player player, EquipmentSlot eventHand) {
        if (eventHand != null && player.getInventory().getItem(eventHand).getType() == Material.FISHING_ROD) {
            return eventHand;
        }
        if (player.getInventory().getItemInMainHand().getType() == Material.FISHING_ROD) {
            return EquipmentSlot.HAND;
        }
        if (player.getInventory().getItemInOffHand().getType() == Material.FISHING_ROD) {
            return EquipmentSlot.OFF_HAND;
        }
        return null;
    }
}
