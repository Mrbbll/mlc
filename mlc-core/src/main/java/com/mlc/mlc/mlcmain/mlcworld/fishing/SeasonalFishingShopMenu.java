package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenu;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenuSkin;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 季节钓鱼「钓具商店」GUI（{@code /farm fish shop}，分页出售可配置的鱼竿 / 鱼漂 / 鱼钩 / 鱼饵）。
 */
public final class SeasonalFishingShopMenu implements Listener {
    private static final int SIZE = 54;
    private static final int SLOT_TAB_ROD = 2;
    private static final int SLOT_TAB_BOBBER = 3;
    private static final int SLOT_TAB_HOOK = 5;
    private static final int SLOT_TAB_BAIT = 6;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_BALANCE = 49;
    private static final int SLOT_TACKLE = 52;

    private static final int[] ITEM_SLOTS = {
            20, 21, 22, 23, 24,
            29, 30, 31, 32, 33
    };

    private record Entry(FishingGearConfig.GearType type, String id, String name, double unitPrice) {
    }

    private static final class Holder implements InventoryHolder {
        private final FishingGearConfig.GearType tab;
        private final Map<Integer, Entry> entries = new HashMap<>();
        private Inventory inventory;

        private Holder(FishingGearConfig.GearType tab) {
            this.tab = tab;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        open(player, FishingGearConfig.GearType.ROD);
    }

    public static void open(Player player, FishingGearConfig.GearType tab) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>钓具商店目前仅对管理员开放。"));
            return;
        }
        SeasonalFishingService service = SeasonalFishingService.instance();
        if (service == null) {
            player.sendMessage(line("<#ffb4a8>季节性钓鱼系统尚未初始化。"));
            return;
        }
        FishingGearConfig.GearType active = tab == null ? FishingGearConfig.GearType.ROD : tab;
        Holder holder = new Holder(active);
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.GEAR.title(player, SIZE, "钓具商店 · " + active.label()));
        holder.inventory = inv;

        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        inv.setItem(SLOT_TAB_ROD, tabIcon("mlc:seasonal_gear/oak_master_rod", "鱼竿", FishingGearConfig.GearType.ROD == active));
        inv.setItem(SLOT_TAB_BOBBER, tabIcon("mlc:seasonal_gear/jade_bobber", "鱼漂", FishingGearConfig.GearType.BOBBER == active));
        inv.setItem(SLOT_TAB_HOOK, tabIcon("mlc:seasonal_gear/golden_king_hook", "鱼钩", FishingGearConfig.GearType.HOOK == active));
        inv.setItem(SLOT_TAB_BAIT, tabIcon("mlc:seasonal_gear/star_shrimp_bait", "鱼饵", FishingGearConfig.GearType.BAIT == active));

        FishingGearConfig gear = service.gearConfig();
        FishingGearItemFactory factory = service.gearItemFactory();
        int idx = 0;
        switch (active) {
            case ROD -> {
                for (FishingGearConfig.RodDef def : gear.allRods()) {
                    if (idx >= ITEM_SLOTS.length) break;
                    int slot = ITEM_SLOTS[idx++];
                    ItemStack display = factory.createRod(def, gear);
                    appendPrice(display, def.price(), false);
                    inv.setItem(slot, display);
                    holder.entries.put(slot, new Entry(active, def.id(), def.displayName(), def.price()));
                }
            }
            case BOBBER -> {
                for (FishingGearConfig.BobberDef def : gear.allBobbers()) {
                    if (idx >= ITEM_SLOTS.length) break;
                    int slot = ITEM_SLOTS[idx++];
                    ItemStack display = factory.createBobber(def, 1);
                    appendPrice(display, def.price(), false);
                    inv.setItem(slot, display);
                    holder.entries.put(slot, new Entry(active, def.id(), def.displayName(), def.price()));
                }
            }
            case HOOK -> {
                for (FishingGearConfig.HookDef def : gear.allHooks()) {
                    if (idx >= ITEM_SLOTS.length) break;
                    int slot = ITEM_SLOTS[idx++];
                    ItemStack display = factory.createHook(def, 1);
                    appendPrice(display, def.price(), false);
                    inv.setItem(slot, display);
                    holder.entries.put(slot, new Entry(active, def.id(), def.displayName(), def.price()));
                }
            }
            case BAIT -> {
                for (FishingGearConfig.BaitDef def : gear.allBaits()) {
                    if (idx >= ITEM_SLOTS.length) break;
                    int slot = ITEM_SLOTS[idx++];
                    ItemStack display = factory.createBait(def, 1);
                    appendPrice(display, def.price(), true);
                    inv.setItem(slot, display);
                    holder.entries.put(slot, new Entry(active, def.id(), def.displayName(), def.price()));
                }
            }
        }

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场垂钓"));
        inv.setItem(SLOT_TACKLE, tabIcon("mlc:crops/farm_icon_tackle", "打开钓具装配台", false));
        updateBalance(player, inv);

        player.openInventory(inv);
    }

    public static void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() == null || !event.getClickedInventory().equals(holder.inventory)) {
            return;
        }
        if (!FarmCommand.canOpen(player)) {
            player.closeInventory();
            return;
        }
        SeasonalFishingService service = SeasonalFishingService.instance();
        if (service == null) {
            player.closeInventory();
            return;
        }

        int slot = event.getRawSlot();
        if (slot == SLOT_BACK) {
            Bukkit.getScheduler().runTask(com.mlc.mlc.Mlc.instance, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder
                        && FarmCommand.canOpen(player)) FarmMenu.openFishing(player);
            });
            return;
        }
        if (slot == SLOT_TACKLE) {
            SeasonalFishingTackleMenu.open(player);
            return;
        }
        if (slot == SLOT_TAB_ROD && holder.tab != FishingGearConfig.GearType.ROD) {
            open(player, FishingGearConfig.GearType.ROD);
            return;
        }
        if (slot == SLOT_TAB_BOBBER && holder.tab != FishingGearConfig.GearType.BOBBER) {
            open(player, FishingGearConfig.GearType.BOBBER);
            return;
        }
        if (slot == SLOT_TAB_HOOK && holder.tab != FishingGearConfig.GearType.HOOK) {
            open(player, FishingGearConfig.GearType.HOOK);
            return;
        }
        if (slot == SLOT_TAB_BAIT && holder.tab != FishingGearConfig.GearType.BAIT) {
            open(player, FishingGearConfig.GearType.BAIT);
            return;
        }

        Entry entry = holder.entries.get(slot);
        if (entry == null) {
            return;
        }
        int amount = (entry.type == FishingGearConfig.GearType.BAIT && event.getClick() == ClickType.RIGHT) ? 16 : 1;
        double total = entry.unitPrice * amount;

        Economy eco = economy();
        if (eco == null) {
            player.sendMessage(line("<#ffb4a8>经济服务不可用，无法购买。"));
            return;
        }
        if (eco.getBalance(player) < total) {
            player.sendMessage(line("<#ffb4a8>余额不足，需要 <#ffd166>" + formatPrice(total) + " <#ffb4a8>水晶币。"));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
            return;
        }
        var resp = eco.withdrawPlayer(player, total);
        if (!resp.transactionSuccess()) {
            player.sendMessage(line("<#ffb4a8>扣款失败：" + resp.errorMessage));
            return;
        }

        FishingGearConfig gear = service.gearConfig();
        FishingGearItemFactory factory = service.gearItemFactory();
        ItemStack bought = switch (entry.type) {
            case ROD -> gear.rod(entry.id) != null ? factory.createRod(gear.rod(entry.id), gear) : null;
            case BOBBER -> gear.bobber(entry.id) != null ? factory.createBobber(gear.bobber(entry.id), 1) : null;
            case HOOK -> gear.hook(entry.id) != null ? factory.createHook(gear.hook(entry.id), 1) : null;
            case BAIT -> gear.bait(entry.id) != null ? factory.createBait(gear.bait(entry.id), amount) : null;
        };
        if (bought == null) {
            return;
        }

        Map<Integer, ItemStack> overflow = player.getInventory().addItem(bought);
        for (ItemStack extra : overflow.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), extra);
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.25f);
        player.sendMessage(line("<#b8ffde>已购买 <#ffd166>" + entry.name + " ×" + amount
                + " <#aab8b0>（花费 " + formatPrice(total) + " 水晶币）"));
        updateBalance(player, holder.inventory);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private static void updateBalance(Player player, Inventory inv) {
        Economy eco = economy();
        String bal = eco != null ? formatPrice(eco.getBalance(player)) + " 水晶币" : "经济未就绪";
        inv.setItem(SLOT_BALANCE, icon(Material.GOLD_INGOT, "<#ffd166>当前余额", "<#d8e3dc>" + bal));
    }

    private static ItemStack tabIcon(String modelKey, String label, boolean selected) {
        ItemStack item = icon(Material.PAPER,
                (selected ? "<#ffd166>▶ " : "<#d8e3dc>") + "<b>" + label,
                selected ? "<#b8ffde>当前浏览中" : "<#71877a>点击切换至" + label);
        ItemMeta meta = item.getItemMeta();
        NamespacedKey key = NamespacedKey.fromString(modelKey);
        if (key != null) {
            meta.setItemModel(key);
        }
        if (selected) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private static void appendPrice(ItemStack item, double unitPrice, boolean bulkHint) {
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(line(" "));
        lore.add(line("<#71877a>单价：<#ffd166>" + formatPrice(unitPrice) + " 水晶币"));
        lore.add(line(bulkHint
                ? "<#b8ffde>左键购买 ×1 <#71877a>| <#ffd166>右键购买 ×16"
                : "<#b8ffde>左键购买 ×1"));
        meta.lore(lore);
        item.setItemMeta(meta);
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
