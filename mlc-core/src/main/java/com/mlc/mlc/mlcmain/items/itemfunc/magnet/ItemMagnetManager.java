package com.mlc.mlc.mlcmain.items.itemfunc.magnet;

import com.mlc.mlc.Mlc;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 物品磁铁管理器：
 * <ul>
 *     <li>在背包中右键点击磁铁（或手持右键）切换开启/关闭，附魔光泽表示开启。</li>
 *     <li>仅维护已开启磁铁的在线玩家集合，每 4 ticks 扫描周围 5 格掉落物直接入包。</li>
 * </ul>
 */
public final class ItemMagnetManager implements Listener {

    public static final double MAGNET_RADIUS = 5.0;
    private static final double MAGNET_RADIUS_SQ = MAGNET_RADIUS * MAGNET_RADIUS;
    private static final long TICK_INTERVAL = 4L;
    private static final int MAX_ITEMS_PER_TICK = 32;

    public static final NamespacedKey KEY_MAGNET = new NamespacedKey(Mlc.instance, "item_magnet");
    public static final NamespacedKey KEY_MAGNET_ENABLED = new NamespacedKey(Mlc.instance, "item_magnet_enabled");

    private final Set<UUID> activePlayers = new HashSet<>();
    private BukkitTask task;

    public void init() {
        activePlayers.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (hasEnabledMagnet(player)) {
                activePlayers.add(player.getUniqueId());
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(Mlc.instance, this::tick, TICK_INTERVAL, TICK_INTERVAL);
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        activePlayers.clear();
    }

    public static boolean isMagnet(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(KEY_MAGNET, PersistentDataType.BYTE);
    }

    public static boolean isEnabled(ItemStack item) {
        if (!isMagnet(item)) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        Byte flag = meta.getPersistentDataContainer().get(KEY_MAGNET_ENABLED, PersistentDataType.BYTE);
        return flag != null && flag == (byte) 1;
    }

    public static boolean toggle(ItemStack item) {
        if (!isMagnet(item)) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        Byte flag = pdc.get(KEY_MAGNET_ENABLED, PersistentDataType.BYTE);
        boolean next = flag == null || flag != (byte) 1;
        applyState(meta, next);
        item.setItemMeta(meta);
        return next;
    }

    public static void applyState(ItemMeta meta, boolean enabled) {
        meta.getPersistentDataContainer().set(KEY_MAGNET, PersistentDataType.BYTE, (byte) 1);
        meta.getPersistentDataContainer().set(KEY_MAGNET_ENABLED, PersistentDataType.BYTE, enabled ? (byte) 1 : (byte) 0);
        meta.setEnchantmentGlintOverride(enabled);
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>自动吸收周围 <#ffd166>5 <#aab8b0>格内的掉落物并直接收入背包"),
                miniMessage.deserialize(enabled
                        ? "<!i><#b8ffde>当前状态：<#7CFF4D>已开启"
                        : "<!i><#b8ffde>当前状态：<#aab8b0>已关闭"),
                miniMessage.deserialize("<!i><#ffd166>» 在背包中右键或手持右键切换开关")
        ));
    }

    private static boolean hasEnabledMagnet(Player player) {
        PlayerInventory inv = player.getInventory();
        for (ItemStack item : inv.getStorageContents()) {
            if (isEnabled(item)) return true;
        }
        return isEnabled(inv.getItemInOffHand());
    }

    private void refreshPlayer(Player player) {
        if (player == null || !player.isOnline()) return;
        if (hasEnabledMagnet(player)) {
            activePlayers.add(player.getUniqueId());
        } else {
            activePlayers.remove(player.getUniqueId());
        }
    }

    private void refreshPlayerNextTick(Player player) {
        if (Mlc.instance == null || !Mlc.instance.isEnabled()) return;
        UUID uid = player.getUniqueId();
        Bukkit.getScheduler().runTask(Mlc.instance, () -> {
            Player online = Bukkit.getPlayer(uid);
            if (online != null) {
                refreshPlayer(online);
            } else {
                activePlayers.remove(uid);
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getClick() != ClickType.RIGHT) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getClickedInventory() instanceof PlayerInventory)) return;

        ItemStack cursor = event.getCursor();
        if (cursor != null && !cursor.getType().isAir()) return;

        ItemStack clicked = event.getCurrentItem();
        if (!isMagnet(clicked)) return;

        event.setCancelled(true);
        boolean enabled = toggle(clicked);
        event.getClickedInventory().setItem(event.getSlot(), clicked);
        player.updateInventory();
        refreshPlayer(player);
        player.playSound(player.getLocation(),
                enabled ? Sound.BLOCK_NOTE_BLOCK_CHIME : Sound.BLOCK_NOTE_BLOCK_BASS,
                0.6f, enabled ? 1.5f : 0.8f);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND && event.getHand() != EquipmentSlot.OFF_HAND) return;

        ItemStack item = event.getItem();
        if (!isMagnet(item)) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        boolean enabled = toggle(item);
        refreshPlayer(player);
        player.playSound(player.getLocation(),
                enabled ? Sound.BLOCK_NOTE_BLOCK_CHIME : Sound.BLOCK_NOTE_BLOCK_BASS,
                0.6f, enabled ? 1.5f : 0.8f);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        refreshPlayer(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        activePlayers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDrop(PlayerDropItemEvent event) {
        if (isMagnet(event.getItemDrop().getItemStack())) {
            refreshPlayerNextTick(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && isEnabled(event.getItem().getItemStack())) {
            refreshPlayerNextTick(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (activePlayers.contains(event.getPlayer().getUniqueId())) {
            refreshPlayerNextTick(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            refreshPlayerNextTick(player);
        }
    }

    private void tick() {
        if (activePlayers.isEmpty()) return;

        Iterator<UUID> it = activePlayers.iterator();
        while (it.hasNext()) {
            UUID uid = it.next();
            Player player = Bukkit.getPlayer(uid);
            if (player == null || !player.isOnline()) {
                it.remove();
                continue;
            }
            if (!hasEnabledMagnet(player)) {
                it.remove();
                continue;
            }
            if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            pullNearbyItems(player);
        }
    }

    private void pullNearbyItems(Player player) {
        Location center = player.getLocation();
        double cx = center.getX();
        double cy = center.getY() + 0.5;
        double cz = center.getZ();

        Collection<Entity> nearby = player.getWorld().getNearbyEntities(
                center, MAGNET_RADIUS, MAGNET_RADIUS, MAGNET_RADIUS, e -> e instanceof Item
        );
        if (nearby.isEmpty()) return;

        PlayerInventory inv = player.getInventory();
        UUID playerUid = player.getUniqueId();
        int processed = 0;
        boolean pickedAny = false;

        for (Entity entity : nearby) {
            if (processed >= MAX_ITEMS_PER_TICK) break;
            if (!(entity instanceof Item item)) continue;
            if (!item.isValid() || item.isDead()) continue;
            if (item.getPickupDelay() > 0 || !item.canPlayerPickup()) continue;

            UUID owner = item.getOwner();
            if (owner != null && !owner.equals(playerUid)) continue;

            Location itemLoc = item.getLocation();
            double dx = itemLoc.getX() - cx;
            double dy = itemLoc.getY() - cy;
            double dz = itemLoc.getZ() - cz;
            if (dx * dx + dy * dy + dz * dz > MAGNET_RADIUS_SQ) continue;

            ItemStack stack = item.getItemStack();
            if (stack.getType().isAir() || stack.getAmount() <= 0) continue;

            processed++;
            int originalAmount = stack.getAmount();
            Map<Integer, ItemStack> leftover = inv.addItem(stack.clone());
            if (leftover.isEmpty()) {
                item.remove();
                pickedAny = true;
            } else {
                ItemStack remaining = leftover.get(0);
                if (remaining == null || remaining.getAmount() <= 0) {
                    item.remove();
                    pickedAny = true;
                } else if (remaining.getAmount() < originalAmount) {
                    item.setItemStack(remaining);
                    pickedAny = true;
                }
            }
        }

        if (pickedAny) {
            player.playSound(center, Sound.ENTITY_ITEM_PICKUP, 0.25f, 1.8f);
        }
    }
}
