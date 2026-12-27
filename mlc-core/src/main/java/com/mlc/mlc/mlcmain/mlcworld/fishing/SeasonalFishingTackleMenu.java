package com.mlc.mlc.mlcmain.mlcworld.fishing;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenuSkin;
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
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 季节钓鱼「钓具装配台」GUI（{@code /farm fish tackle}）。
 * <p>
 * 鱼竿始终安全保留在玩家背包原槽位中，点击背包中的鱼竿切换编辑对象，
 * 点击背包中的鱼漂/鱼钩/鱼饵直接装配或补饵，点击上方槽位一键卸下，零吞物品风险。
 */
public final class SeasonalFishingTackleMenu implements Listener {
    private static final int SIZE = 27;
    private static final int SLOT_ROD = 10;
    private static final int SLOT_BOBBER = 12;
    private static final int SLOT_HOOK = 14;
    private static final int SLOT_BAIT = 16;
    private static final int SLOT_BACK = 18;
    private static final int SLOT_SHOP = 22;
    private static final int SLOT_CODEX = 26;

    private static final class Holder implements InventoryHolder {
        private int rodSlot;
        private Inventory inventory;

        private Holder(int rodSlot) {
            this.rodSlot = rodSlot;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>钓具装配台目前仅对管理员开放。"));
            return;
        }
        SeasonalFishingService service = SeasonalFishingService.instance();
        if (service == null) {
            player.sendMessage(line("<#ffb4a8>季节性钓鱼系统尚未初始化。"));
            return;
        }

        int rodSlot = findInitialRodSlot(player, service.gearItemFactory());
        Holder holder = new Holder(rodSlot);
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.TACKLE.title(player, SIZE, "钓具装配台"));
        holder.inventory = inv;

        refresh(player, service, holder);
        player.openInventory(inv);
    }

    private static void refresh(Player player, SeasonalFishingService service, Holder holder) {
        Inventory inv = holder.inventory;
        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        FishingGearConfig gear = service.gearConfig();
        FishingGearItemFactory factory = service.gearItemFactory();
        ItemStack rodItem = holder.rodSlot >= 0 ? player.getInventory().getItem(holder.rodSlot) : null;
        if (!factory.isSeasonalRod(rodItem)) {
            holder.rodSlot = findInitialRodSlot(player, factory);
            rodItem = holder.rodSlot >= 0 ? player.getInventory().getItem(holder.rodSlot) : null;
        }

        if (rodItem != null && factory.isSeasonalRod(rodItem)) {
            factory.refreshRodLore(rodItem, gear);
            FishingGearItemFactory.EquippedTackle eq = factory.readTackle(rodItem);
            FishingGearConfig.RodDef rodDef = eq != null ? gear.rod(eq.rodId()) : null;
            inv.setItem(SLOT_ROD, rodItem.clone());

            if (rodDef != null) {
                // 鱼漂槽
                if (!rodDef.allowBobber()) {
                    inv.setItem(SLOT_BOBBER, icon(Material.IRON_BARS,
                            "<#ffb4a8>鱼漂槽（未解锁）",
                            "<#aab8b0>当前鱼竿不支持装配鱼漂",
                            "<#71877a>请升级至更高级的鱼竿"));
                } else if (eq.bobberId() != null && gear.bobber(eq.bobberId()) != null) {
                    ItemStack display = factory.createBobber(gear.bobber(eq.bobberId()), 1);
                    appendHint(display, "<#ffd166>点击卸下鱼漂");
                    inv.setItem(SLOT_BOBBER, display);
                } else {
                    inv.setItem(SLOT_BOBBER, icon(Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                            "<#6ad8ff>鱼漂槽（空）",
                            "<#aab8b0>点击背包中的【鱼漂】即可装上"));
                }

                // 鱼钩槽
                if (!rodDef.allowHook()) {
                    inv.setItem(SLOT_HOOK, icon(Material.IRON_BARS,
                            "<#ffb4a8>鱼钩槽（未解锁）",
                            "<#aab8b0>当前鱼竿不支持装配鱼钩",
                            "<#71877a>请升级至大师竿或传说竿"));
                } else if (eq.hookId() != null && gear.hook(eq.hookId()) != null) {
                    ItemStack display = factory.createHook(gear.hook(eq.hookId()), 1);
                    appendHint(display, "<#ffd166>点击卸下鱼钩");
                    inv.setItem(SLOT_HOOK, display);
                } else {
                    inv.setItem(SLOT_HOOK, icon(Material.YELLOW_STAINED_GLASS_PANE,
                            "<#ffd166>鱼钩槽（空）",
                            "<#aab8b0>点击背包中的【鱼钩】即可装上"));
                }

                // 鱼饵槽
                if (!rodDef.allowBait()) {
                    inv.setItem(SLOT_BAIT, icon(Material.IRON_BARS,
                            "<#ffb4a8>鱼饵槽（未解锁）",
                            "<#aab8b0>当前鱼竿不支持装配鱼饵"));
                } else if (eq.baitId() != null && eq.baitCount() > 0 && gear.bait(eq.baitId()) != null) {
                    ItemStack display = factory.createBait(gear.bait(eq.baitId()), eq.baitCount());
                    appendHint(display, "<#b8ffde>剩余数量：" + eq.baitCount() + " / 64", "<#ffd166>点击取出全部鱼饵");
                    inv.setItem(SLOT_BAIT, display);
                } else {
                    inv.setItem(SLOT_BAIT, icon(Material.LIME_STAINED_GLASS_PANE,
                            "<#b8ffde>鱼饵槽（空）",
                            "<#aab8b0>点击背包中的【鱼饵】装填（最多 64 个）"));
                }
            }
        } else {
            inv.setItem(SLOT_ROD, icon(Material.FISHING_ROD,
                    "<#ffb4a8>未检测到季节鱼竿",
                    "<#aab8b0>请先前往【钓具商店】购买一把鱼竿",
                    "<#71877a>背包中有多把鱼竿时，点击背包中的鱼竿可切换"));
            inv.setItem(SLOT_BOBBER, icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<#71877a>请先选择鱼竿"));
            inv.setItem(SLOT_HOOK, icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<#71877a>请先选择鱼竿"));
            inv.setItem(SLOT_BAIT, icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<#71877a>请先选择鱼竿"));
        }

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场垂钓"));
        inv.setItem(SLOT_SHOP, modelIcon("mlc:crops/farm_icon_shop",
                "<#ffd166><b>打开钓具商店",
                "<#aab8b0>购买鱼竿、鱼漂、鱼钩与各类鱼饵"));
        inv.setItem(SLOT_CODEX, modelIcon("mlc:crops/farm_icon_codex",
                "<#6ad8ff><b>季节垂钓图鉴",
                "<#aab8b0>查看 40 种原创季节鱼出没条件"));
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
        if (!FarmCommand.canOpen(player)) {
            player.closeInventory();
            return;
        }
        SeasonalFishingService service = SeasonalFishingService.instance();
        if (service == null) {
            player.closeInventory();
            return;
        }

        int raw = event.getRawSlot();
        if (raw < 0) {
            return;
        }

        // 点击顶部装配台槽位
        if (raw < SIZE) {
            if (raw == SLOT_BACK) {
                Bukkit.getScheduler().runTask(com.mlc.mlc.Mlc.instance, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder
                            && FarmCommand.canOpen(player)) FarmMenu.openFishing(player);
                });
            } else if (raw == SLOT_SHOP) {
                SeasonalFishingShopMenu.open(player);
            } else if (raw == SLOT_CODEX) {
                SeasonalFishCodexMenu.open(player);
            } else if (raw == SLOT_BOBBER) {
                unequipPart(player, service, holder, FishingGearConfig.GearType.BOBBER);
            } else if (raw == SLOT_HOOK) {
                unequipPart(player, service, holder, FishingGearConfig.GearType.HOOK);
            } else if (raw == SLOT_BAIT) {
                unequipPart(player, service, holder, FishingGearConfig.GearType.BAIT);
            }
            return;
        }

        // 点击玩家自己背包中的鱼竿/配件
        int invSlot = event.getSlot();
        if (invSlot < 0 || invSlot >= 36) {
            return;
        }
        ItemStack clicked = player.getInventory().getItem(invSlot);
        FishingGearItemFactory factory = service.gearItemFactory();
        FishingGearConfig.GearType type = factory.gearType(clicked);
        if (type == null) {
            return;
        }

        if (type == FishingGearConfig.GearType.ROD) {
            holder.rodSlot = invSlot;
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
            refresh(player, service, holder);
            return;
        }

        equipFromInventory(player, service, holder, invSlot, type);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private static void equipFromInventory(Player player, SeasonalFishingService service, Holder holder,
                                           int itemSlot, FishingGearConfig.GearType partType) {
        FishingGearItemFactory factory = service.gearItemFactory();
        FishingGearConfig gear = service.gearConfig();
        ItemStack rodItem = holder.rodSlot >= 0 ? player.getInventory().getItem(holder.rodSlot) : null;
        if (!factory.isSeasonalRod(rodItem)) {
            player.sendMessage(line("<#ffb4a8>请先选择一把季节鱼竿。"));
            return;
        }
        FishingGearItemFactory.EquippedTackle eq = factory.readTackle(rodItem);
        FishingGearConfig.RodDef rodDef = eq != null ? gear.rod(eq.rodId()) : null;
        if (rodDef == null) {
            return;
        }

        ItemStack partStack = player.getInventory().getItem(itemSlot);
        String partId = factory.gearId(partStack);
        if (partId == null) {
            return;
        }

        switch (partType) {
            case BOBBER -> {
                if (!rodDef.allowBobber()) {
                    player.sendMessage(line("<#ffb4a8>当前鱼竿未解锁鱼漂槽。"));
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                    return;
                }
                FishingGearConfig.BobberDef def = gear.bobber(partId);
                if (def == null) return;
                String oldId = eq.bobberId();
                consumeOne(player.getInventory(), itemSlot, partStack);
                if (oldId != null && gear.bobber(oldId) != null) {
                    giveOrDrop(player, factory.createBobber(gear.bobber(oldId), 1));
                }
                factory.writeTackle(rodItem, partId, eq.hookId(), eq.baitId(), eq.baitCount(), gear);
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.8f, 1.3f);
            }
            case HOOK -> {
                if (!rodDef.allowHook()) {
                    player.sendMessage(line("<#ffb4a8>当前鱼竿未解锁鱼钩槽。"));
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                    return;
                }
                FishingGearConfig.HookDef def = gear.hook(partId);
                if (def == null) return;
                String oldId = eq.hookId();
                consumeOne(player.getInventory(), itemSlot, partStack);
                if (oldId != null && gear.hook(oldId) != null) {
                    giveOrDrop(player, factory.createHook(gear.hook(oldId), 1));
                }
                factory.writeTackle(rodItem, eq.bobberId(), partId, eq.baitId(), eq.baitCount(), gear);
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_IRON, 0.8f, 1.3f);
            }
            case BAIT -> {
                if (!rodDef.allowBait()) {
                    player.sendMessage(line("<#ffb4a8>当前鱼竿未解锁鱼饵槽。"));
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                    return;
                }
                FishingGearConfig.BaitDef def = gear.bait(partId);
                if (def == null) return;
                int incoming = partStack.getAmount();
                if (eq.baitId() != null && eq.baitId().equals(partId) && eq.baitCount() > 0) {
                    int space = Math.max(0, 64 - eq.baitCount());
                    if (space <= 0) {
                        player.sendMessage(line("<#ffd166>鱼饵槽已装满（64/64）。"));
                        return;
                    }
                    int move = Math.min(space, incoming);
                    consumeAmount(player.getInventory(), itemSlot, partStack, move);
                    factory.writeTackle(rodItem, eq.bobberId(), eq.hookId(), partId, eq.baitCount() + move, gear);
                } else {
                    if (eq.baitId() != null && eq.baitCount() > 0 && gear.bait(eq.baitId()) != null) {
                        giveOrDrop(player, factory.createBait(gear.bait(eq.baitId()), eq.baitCount()));
                    }
                    int move = Math.min(64, incoming);
                    consumeAmount(player.getInventory(), itemSlot, partStack, move);
                    factory.writeTackle(rodItem, eq.bobberId(), eq.hookId(), partId, move, gear);
                }
                player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.8f, 1.25f);
            }
            default -> {
                return;
            }
        }
        refresh(player, service, holder);
    }

    private static void unequipPart(Player player, SeasonalFishingService service, Holder holder,
                                    FishingGearConfig.GearType partType) {
        FishingGearItemFactory factory = service.gearItemFactory();
        FishingGearConfig gear = service.gearConfig();
        ItemStack rodItem = holder.rodSlot >= 0 ? player.getInventory().getItem(holder.rodSlot) : null;
        if (!factory.isSeasonalRod(rodItem)) {
            return;
        }
        FishingGearItemFactory.EquippedTackle eq = factory.readTackle(rodItem);
        if (eq == null) {
            return;
        }
        boolean changed = false;
        switch (partType) {
            case BOBBER -> {
                if (eq.bobberId() != null && gear.bobber(eq.bobberId()) != null) {
                    giveOrDrop(player, factory.createBobber(gear.bobber(eq.bobberId()), 1));
                    factory.writeTackle(rodItem, null, eq.hookId(), eq.baitId(), eq.baitCount(), gear);
                    changed = true;
                }
            }
            case HOOK -> {
                if (eq.hookId() != null && gear.hook(eq.hookId()) != null) {
                    giveOrDrop(player, factory.createHook(gear.hook(eq.hookId()), 1));
                    factory.writeTackle(rodItem, eq.bobberId(), null, eq.baitId(), eq.baitCount(), gear);
                    changed = true;
                }
            }
            case BAIT -> {
                if (eq.baitId() != null && eq.baitCount() > 0 && gear.bait(eq.baitId()) != null) {
                    giveOrDrop(player, factory.createBait(gear.bait(eq.baitId()), eq.baitCount()));
                    factory.writeTackle(rodItem, eq.bobberId(), eq.hookId(), null, 0, gear);
                    changed = true;
                }
            }
            default -> {
            }
        }
        if (changed) {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.9f);
            refresh(player, service, holder);
        }
    }

    private static int findInitialRodSlot(Player player, FishingGearItemFactory factory) {
        PlayerInventory pInv = player.getInventory();
        int held = pInv.getHeldItemSlot();
        if (factory.isSeasonalRod(pInv.getItem(held))) {
            return held;
        }
        for (int i = 0; i < 36; i++) {
            if (factory.isSeasonalRod(pInv.getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    private static void consumeOne(PlayerInventory inv, int slot, ItemStack stack) {
        consumeAmount(inv, slot, stack, 1);
    }

    private static void consumeAmount(PlayerInventory inv, int slot, ItemStack stack, int amount) {
        int left = stack.getAmount() - amount;
        if (left <= 0) {
            inv.setItem(slot, null);
        } else {
            stack.setAmount(left);
            inv.setItem(slot, stack);
        }
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(item);
        for (ItemStack extra : overflow.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), extra);
        }
    }

    private static void appendHint(ItemStack item, String... hints) {
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(line(" "));
        for (String h : hints) {
            lore.add(line(h));
        }
        meta.lore(lore);
        item.setItemMeta(meta);
    }

    private static ItemStack modelIcon(String modelKey, String name, String... loreLines) {
        ItemStack item = icon(Material.PAPER, name, loreLines);
        NamespacedKey key = NamespacedKey.fromString(modelKey);
        if (key != null) {
            ItemMeta meta = item.getItemMeta();
            meta.setItemModel(key);
            item.setItemMeta(meta);
        }
        return item;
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
}
