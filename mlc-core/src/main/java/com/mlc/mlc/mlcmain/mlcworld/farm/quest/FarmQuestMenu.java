package com.mlc.mlc.mlcmain.mlcworld.farm.quest;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmCommand;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmMenuSkin;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * {@code /farm quest} 每日季节委托板 GUI。
 */
public final class FarmQuestMenu implements Listener {
    private static final int SIZE = 27;
    private static final int SLOT_HEADER = 4;
    private static final int[] QUEST_SLOTS = {11, 13, 15};
    private static final int SLOT_BACK = 22;

    private static final class Holder implements InventoryHolder {
        private final Map<Integer, FarmQuest> questMap = new HashMap<>();
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        if (!FarmCommand.canOpen(player)) {
            player.sendMessage(line("<#ffb4a8>每日季节委托板目前仅对管理员开放。"));
            return;
        }
        FarmQuestService service = FarmQuestService.instance();
        if (service == null) {
            player.sendMessage(line("<#ffb4a8>委托板系统尚未初始化。"));
            return;
        }

        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, SIZE, FarmMenuSkin.QUEST.title(player, SIZE, "每日委托 · " + service.currentSeason().displayName() + "季"));
        holder.inventory = inv;

        refresh(player, service, holder);
        player.openInventory(inv);
    }

    private static void refresh(Player player, FarmQuestService service, Holder holder) {
        Inventory inv = holder.inventory;
        holder.questMap.clear();
        ItemStack border = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, border);
        }

        List<FarmQuest> quests = service.todayQuests();
        Set<Integer> completed = service.completedToday(player.getUniqueId());
        FarmQuestDatabase.PlayerQuestStats stats = service.playerStats(player.getUniqueId());

        ItemStack header = icon(Material.PAPER,
                "<#ffd166><b>今日委托板（" + completed.size() + " / " + quests.size() + "）",
                "<#aab8b0>每日凌晨随现实日期自动刷新 3 份当季订单",
                "<#aab8b0>收购价远高于日常行情，是致富首选！",
                "<#71877a>累计完成：<#b8ffde>" + stats.totalCompleted() + " 单",
                "<#71877a>累计赏金：<#ffd166>" + String.format(Locale.ROOT, "%.0f", stats.totalEarned()) + " 水晶币");
        ItemMeta hMeta = header.getItemMeta();
        hMeta.setItemModel(NamespacedKey.fromString("mlc:crops/farm_quest_badge"));
        header.setItemMeta(hMeta);
        inv.setItem(SLOT_HEADER, header);

        for (int i = 0; i < Math.min(quests.size(), QUEST_SLOTS.length); i++) {
            FarmQuest quest = quests.get(i);
            int slot = QUEST_SLOTS[i];
            boolean done = completed.contains(quest.slotIndex());
            int holding = service.countPlayerHolding(player, quest);
            holder.questMap.put(slot, quest);
            inv.setItem(slot, buildQuestCard(quest, done, holding));
        }

        inv.setItem(SLOT_BACK, icon(Material.ARROW, "<#b8ffde>« 返回农场菜单"));
    }

    private static ItemStack buildQuestCard(FarmQuest quest, boolean done, int holding) {
        ItemStack item = ItemStack.of(done ? Material.LIME_DYE : Material.PAPER, 1);
        ItemMeta meta = item.getItemMeta();
        if (!done && quest.itemModel() != null && !quest.itemModel().isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(quest.itemModel());
            if (key != null) {
                meta.setItemModel(key);
            }
        }
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        if (done) {
            meta.itemName(line("<#b8ffde><b>✔ [已完成] " + quest.requesterName() + "的委托"));
        } else {
            meta.itemName(line("<" + quest.colorHex() + "><b>" + quest.requesterName()
                    + "的委托：" + quest.targetName() + " ×" + quest.requiredAmount()));
            if (holding >= quest.requiredAmount()) {
                meta.setEnchantmentGlintOverride(true);
            }
        }

        List<Component> lore = new ArrayList<>();
        lore.add(line("<#aab8b0>“" + quest.flavorText() + "”"));
        lore.add(line(" "));
        lore.add(line("<#71877a>委托类型：<#d8e3dc>" + quest.kind().label()));
        lore.add(line("<#71877a>需要交付：<#ffd166>" + quest.targetName() + " ×" + quest.requiredAmount()));
        lore.add(line("<#71877a>赏金报酬：<#ffd166>+" + String.format(Locale.ROOT, "%.0f", quest.rewardMoney()) + " 水晶币"));
        lore.add(line(" "));
        if (done) {
            lore.add(line("<#b8ffde>今日已完成，明天将刷新新委托"));
        } else if (holding >= quest.requiredAmount()) {
            lore.add(line("<#b8ffde>背包已备齐（" + holding + " / " + quest.requiredAmount() + "）"));
            lore.add(line("<#ffd166>▶ 点击立即交付并领取赏金"));
        } else {
            lore.add(line("<#ffb4a8>当前持有：" + holding + " / " + quest.requiredAmount()));
            lore.add(line("<#71877a>集齐后点击此处交付"));
        }
        meta.lore(lore);
        FarmMenuSkin.decorate(meta, item.getType());
        item.setItemMeta(meta);
        return item;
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
        int slot = event.getRawSlot();
        if (slot == SLOT_BACK) {
            FarmMenu.open(player);
            return;
        }
        FarmQuest quest = holder.questMap.get(slot);
        if (quest == null) {
            return;
        }
        FarmQuestService service = FarmQuestService.instance();
        if (service != null) {
            service.submit(player, quest);
            refresh(player, service, holder);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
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
