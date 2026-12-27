package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.fish.FishItemFactory;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropItemFactory;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.CropService;
import com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmToolTier;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 农场农具升级铁匠台 GUI（{@code /farm upgrade}，支持锄头与水壶铁→铜→金→秘银原地升级）。
 */
public final class FarmToolUpgradeMenu implements Listener {
    private static final int SIZE = 27;
    private static final int INPUT = 10;
    private static final int INFO = 13;
    private static final int CONFIRM = 16;
    private static final int SLOT_BACK = 18;
    private static final int SLOT_BALANCE = 22;

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        private ItemStack quoted;
        private boolean fromFarm;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        open(player, false);
    }

    static void openFromFarm(Player player) {
        open(player, true);
    }

    private static void open(Player player, boolean fromFarm) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>农具升级功能目前仅对管理员开放。"));
            return;
        }
        CropService cropService = CropService.instance();
        if (cropService == null) {
            player.sendMessage(line("<#ffb4a8>作物系统尚未初始化。"));
            return;
        }

        Holder holder = new Holder();
        holder.fromFarm = fromFarm;
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.UPGRADE.title(player, SIZE, "农具升级工坊"));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        inv.clear(INPUT);
        inv.setItem(1, icon(Material.DROPPER, "<#b8ffde>↓ 放入农具",
                "<#d8e3dc>将一件农场锄头或水壶拖入下方空格",
                "<#aab8b0>也可以 Shift 点击背包中的农具",
                "<#71877a>关闭时自动归还，背包满时掉落在脚边"));
        inv.setItem(SLOT_BACK, icon(Material.ARROW, fromFarm ? "<#b8ffde>« 返回农场菜单" : "<#b8ffde>« 返回种子商店"));
        refresh(player, cropService.itemFactory(), holder);
        player.openInventory(inv);
    }

    record Upgrade(boolean hoe, FarmToolTier current, FarmToolTier next, double cost) {
        String name(FarmToolTier tier) {
            return hoe ? tier.hoeDisplayName() : tier.canDisplayName();
        }

        ItemStack result(CropItemFactory factory) {
            return hoe ? factory.createHoe(next) : factory.createWateringCan(next, next.canCapacity());
        }
    }

    static Upgrade identify(CropItemFactory factory, ItemStack item) {
        if (empty(item) || item.getAmount() != 1) return null;
        String id = factory.toolId(item);
        boolean hoe = CropItemFactory.TOOL_HOE.equals(id);
        if (!hoe && !CropItemFactory.TOOL_WATERING_CAN.equals(id)) return null;
        FarmToolTier current = factory.toolTier(item);
        FarmToolTier next = current.next();
        double cost = next == null ? 0 : hoe ? next.hoeUpgradeCost() : next.canUpgradeCost();
        return new Upgrade(hoe, current, next, cost);
    }

    private static boolean empty(ItemStack item) {
        return item == null || item.isEmpty();
    }

    private static String coins(double amount) {
        return "<#ffd166>" + formatPrice(amount) + " " + FishItemFactory.MONEY_SPRITE;
    }

    private static void refresh(Player player, CropItemFactory factory, Holder holder) {
        Inventory inv = holder.inventory;
        Economy eco = economy();
        double balance = eco == null ? 0 : eco.getBalance(player);
        inv.setItem(SLOT_BALANCE, icon(Material.GOLD_INGOT, "<#ffd166>当前余额",
                eco == null ? "<#ffb4a8>经济服务不可用" : coins(balance)));
        ItemStack tool = inv.getItem(INPUT);
        Upgrade plan = identify(factory, tool);
        holder.quoted = null;
        if (plan == null) {
            inv.setItem(INFO, icon(Material.SMITHING_TABLE, "<#ffd166>农具升级工坊",
                    "<#d8e3dc>铁制 → 铜制 → 黄金 → 秘银",
                    "<#aab8b0>放入农具后查看范围、容量和费用"));
            inv.setItem(CONFIRM, icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<#aab8b0>等待放入农具"));
            return;
        }
        if (plan.next() == null) {
            inv.setItem(INFO, icon(Material.NETHER_STAR, "<#c792ff>已达到最高等级",
                    "<#d8e3dc>" + plan.name(plan.current()) + " · " + plan.current().areaLabel()));
            inv.setItem(CONFIRM, icon(Material.LIME_DYE, "<#b8ffde>请取回左侧农具"));
            return;
        }

        var lore = new ArrayList<String>();
        lore.add("<#d8e3dc>" + plan.name(plan.current()) + " → <" + plan.next().colorHex() + ">" + plan.name(plan.next()));
        lore.add("<#aab8b0>作用范围  " + plan.current().areaLabel() + " → <#b8ffde>" + plan.next().areaLabel());
        if (!plan.hoe()) {
            lore.add("<#aab8b0>水壶容量  " + plan.current().canCapacity() + " → <#76baff>" + plan.next().canCapacity());
            lore.add("<#71877a>升级后自动补满水量");
        }
        lore.add("<#d8e3dc>升级费用  " + coins(plan.cost()));
        inv.setItem(INFO, icon(Material.ANVIL, "<#ffd166>升级详情", lore.toArray(String[]::new)));
        boolean ready = eco != null && balance >= plan.cost();
        String action = ready ? "<#b8ffde>点击确认升级" : eco == null ? "<#ffb4a8>经济服务不可用" : "<#ffb4a8>余额不足";
        ItemStack preview = plan.result(factory);
        ItemMeta meta = preview.getItemMeta();
        meta.itemName(line(action + " · " + plan.name(plan.next())));
        lore.add(action);
        meta.lore(lore.stream().map(FarmToolUpgradeMenu::line).toList());
        preview.setItemMeta(meta);
        inv.setItem(CONFIRM, preview);
        holder.quoted = tool.clone();
    }

    public static void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) return;
        if (!(event.getWhoClicked() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }
        CropService service = CropService.instance();
        if (service == null || !FarmCommand.canOpen(player)) {
            event.setCancelled(true);
            return;
        }
        var factory = service.itemFactory();
        int raw = event.getRawSlot();
        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR || event.getClick() == ClickType.DOUBLE_CLICK) {
            event.setCancelled(true);
            return;
        }
        if (raw >= SIZE) {
            if (!event.isShiftClick() && event.getAction() != InventoryAction.MOVE_TO_OTHER_INVENTORY) return;
            event.setCancelled(true);
            ItemStack item = event.getCurrentItem();
            if (empty(holder.inventory.getItem(INPUT)) && identify(factory, item) != null) {
                holder.inventory.setItem(INPUT, item.clone());
                event.setCurrentItem(null);
                refresh(player, factory, holder);
            }
            return;
        }
        if (raw == INPUT && (event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT)) {
            if (!empty(event.getCursor()) && identify(factory, event.getCursor()) == null) {
                event.setCancelled(true);
                player.sendMessage(line("<#ffb4a8>这里只能放入一件农场锄头或水壶。"));
                return;
            }
            refreshAfterMove(player, holder);
            return;
        }
        event.setCancelled(true);
        if (raw == INPUT && event.isShiftClick()) {
            if (player.getInventory().firstEmpty() >= 0) {
                returnInput(player, holder.inventory);
                refresh(player, factory, holder);
            } else {
                player.sendMessage(line("<#ffb4a8>请先腾出一个背包空位。"));
            }
        } else if (raw == SLOT_BACK) {
            Bukkit.getScheduler().runTask(Mlc.instance, () -> {
                if (!viewing(player, holder)) return;
                if (holder.fromFarm) FarmMenu.open(player);
                else FarmShopMenu.open(player);
            });
        } else if (raw == CONFIRM && event.getClick() == ClickType.LEFT && empty(event.getCursor())) {
            attemptUpgrade(player, factory, holder);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) return;
        if (event.getRawSlots().stream().noneMatch(slot -> slot < SIZE)) return;
        CropService service = CropService.instance();
        if (!(event.getWhoClicked() instanceof Player player) || !FarmCommand.canOpen(player)
                || service == null || event.getRawSlots().size() != 1
                || !empty(holder.inventory.getItem(INPUT))
                || identify(service.itemFactory(), event.getNewItems().get(INPUT)) == null) {
            event.setCancelled(true);
            return;
        }
        refreshAfterMove(player, holder);
    }

    private static boolean viewing(Player player, Holder holder) {
        return player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder;
    }

    // Bukkit commits native cursor/drag transfers after the event. Invalidate the old quote immediately.
    private static void refreshAfterMove(Player player, Holder holder) {
        holder.quoted = null;
        Bukkit.getScheduler().runTask(Mlc.instance, () -> {
            CropService service = CropService.instance();
            if (service != null && viewing(player, holder)) refresh(player, service.itemFactory(), holder);
        });
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof Holder holder && event.getPlayer() instanceof Player player) {
            returnInput(player, holder.inventory);
        }
    }

    static void returnInput(Player player, Inventory inventory) {
        ItemStack item = inventory.getItem(INPUT);
        if (empty(item)) return;
        ItemStack back = item.clone();
        inventory.clear(INPUT);
        player.getInventory().addItem(back).values().forEach(rest ->
                player.getWorld().dropItemNaturally(player.getLocation(), rest));
    }

    private static void attemptUpgrade(Player player, CropItemFactory factory, Holder holder) {
        ItemStack tool = holder.inventory.getItem(INPUT);
        Upgrade plan = identify(factory, tool);
        if (plan == null || plan.next() == null || !tool.equals(holder.quoted)) return;
        Economy eco = economy();
        if (eco == null || eco.getBalance(player) < plan.cost()) {
            player.sendMessage(line(eco == null ? "<#ffb4a8>经济服务不可用" : "<#ffb4a8>余额不足，需要 " + coins(plan.cost())));
            refresh(player, factory, holder);
            return;
        }
        ItemStack upgraded = plan.result(factory);
        holder.quoted = null;
        var response = eco.withdrawPlayer(player, plan.cost());
        if (!response.transactionSuccess()) {
            player.sendMessage(line("<#ffb4a8>扣款失败，农具未升级。"));
        } else {
            holder.inventory.setItem(INPUT, upgraded);
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 1.2f);
            player.sendMessage(line("<#b8ffde>已升级为 " + plan.name(plan.next()) + "，请从左侧取回。"));
        }
        refresh(player, factory, holder);
    }

    private static Economy economy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp != null ? rsp.getProvider() : null;
    }

    private static ItemStack icon(Material mat, String name, String... loreLines) {
        ItemStack item = ItemStack.of(mat, 1);
        ItemMeta meta = item.getItemMeta();
        meta.itemName(line(name));
        if (loreLines.length > 0) {
            List<Component> lore = new ArrayList<>(loreLines.length);
            for (String s : loreLines) {
                lore.add(line(s));
            }
            meta.lore(lore);
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
    }

    private static Component line(String mm) {
        return miniMessage.deserialize("<!i>" + mm);
    }

    private static String formatPrice(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001) {
            return String.format(Locale.ROOT, "%.0f", v);
        }
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
