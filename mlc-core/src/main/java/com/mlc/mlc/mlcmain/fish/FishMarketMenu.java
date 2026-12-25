package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.fish.FishDatabase.PlayerFishEntry;
import com.mlc.mlc.mlcmain.fish.FishDatabase.ServerFishRecord;
import com.mlc.mlc.mlcmain.fish.FishTreasureConfig.MilestoneReward;
import com.mlc.mlc.mlcmain.hook.economy.Moneyfilemanager;
import com.mlc.mlc.mlcmain.menu.Mlcmenu;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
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
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 渔市综合菜单（出售鱼获 / 钓鱼图鉴与全服纪录 / 副手鱼饵商店），从 /menu 进入。
 */
public final class FishMarketMenu implements Listener {

    public enum Tab {
        SELL,
        CODEX,
        BAIT_SHOP;

        public Tab next() {
            Tab[] values = values();
            return values[(ordinal() + 1) % values.length];
        }

        public Tab prev() {
            Tab[] values = values();
            return values[(ordinal() - 1 + values.length) % values.length];
        }
    }

    private static final int SIZE = 54;
    private static final int PAGE_SIZE = 28;
    private static final int SLOT_SWITCH_TAB = 2;
    private static final int SLOT_HEADER = 4;
    private static final int SLOT_BALANCE = 6;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_PREV = 48;
    private static final int SLOT_SELL_ALL = 49;
    private static final int SLOT_NEXT = 50;

    private static final int[] MILESTONE_SLOTS = {46, 47, 51, 52};
    private static final int[] BAIT_SLOTS = {20, 21, 22, 23, 24};

    private static FishDatabase sharedDatabase;

    public FishMarketMenu(FishDatabase database) {
        sharedDatabase = database;
    }

    private record FishSlotEntry(int storageSlot, ItemStack stack, double price, boolean featured) {
    }

    private static final class Holder implements InventoryHolder {
        private final Tab tab;
        private final int page;
        private final List<FishSlotEntry> sellEntries;
        private final List<FishSpecies> codexSpecies;
        private final List<MilestoneReward> milestones;
        private Inventory inventory;

        private Holder(Tab tab, int page, List<FishSlotEntry> sellEntries,
                       List<FishSpecies> codexSpecies, List<MilestoneReward> milestones) {
            this.tab = tab;
            this.page = page;
            this.sellEntries = sellEntries;
            this.codexSpecies = codexSpecies;
            this.milestones = milestones;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        open(player, Tab.SELL, 0);
    }

    public static void open(Player player, Tab tab, int requestedPage) {
        UUID uid = player.getUniqueId();
        Map<String, PlayerFishEntry> codex = sharedDatabase != null ? sharedDatabase.getPlayerCodex(uid) : Map.of();
        int unlockedCount = countUnlocked(codex);
        List<FishSpecies> allSpecies = FishSpecies.all();

        String title = switch (tab) {
            case SELL -> "<#6ee7ff>渔市中心 <#71877a>· 出售鱼获";
            case CODEX -> "<#ffd166>渔市中心 <#71877a>· 钓鱼图鉴";
            case BAIT_SHOP -> "<#c77dff>渔市中心 <#71877a>· 鱼饵商店";
        };

        List<FishSlotEntry> sellEntries = List.of();
        BigDecimal totalSellValue = BigDecimal.ZERO;
        Set<String> featuredIds = todayFeaturedIds();

        if (tab == Tab.SELL) {
            ItemStack[] storage = player.getInventory().getStorageContents();
            List<FishSlotEntry> list = new ArrayList<>();
            for (int i = 0; i < storage.length; i++) {
                ItemStack item = storage[i];
                if (!FishItemFactory.isCustomFish(item)) continue;
                double price = FishItemFactory.calculateSellPrice(item, featuredIds);
                if (price <= 0.0) continue;
                String fishId = FishItemFactory.getFishId(item);
                boolean isFeatured = fishId != null && featuredIds.contains(fishId);
                list.add(new FishSlotEntry(i, item, price, isFeatured));
                totalSellValue = totalSellValue.add(BigDecimal.valueOf(price));
            }
            sellEntries = list;
        }

        int totalItems = switch (tab) {
            case SELL -> sellEntries.size();
            case CODEX -> allSpecies.size();
            case BAIT_SHOP -> 0;
        };
        int maxPage = totalItems == 0 ? 0 : (totalItems - 1) / PAGE_SIZE;
        int page = Math.max(0, Math.min(requestedPage, maxPage));
        List<MilestoneReward> milestones = FishTreasureConfig.milestones();

        Holder holder = new Holder(tab, page, sellEntries, allSpecies, milestones);
        Inventory inv = Bukkit.createInventory(holder, SIZE, miniMessage.deserialize(title));
        holder.inventory = inv;

        ItemStack border = button(Material.GRAY_STAINED_GLASS_PANE, false, " ");
        for (int slot = 0; slot < SIZE; slot++) {
            if (slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8) {
                inv.setItem(slot, border);
            }
        }

        // 单个界面切换按钮（出售鱼获 <-> 钓鱼图鉴 <-> 鱼饵商店）
        Material switchMat = switch (tab) {
            case SELL -> Material.COD;
            case CODEX -> Material.KNOWLEDGE_BOOK;
            case BAIT_SHOP -> Material.PRISMARINE_CRYSTALS;
        };
        String switchTitle = switch (tab) {
            case SELL -> "<#6ee7ff>界面切换：出售鱼获";
            case CODEX -> "<#ffd166>界面切换：钓鱼图鉴";
            case BAIT_SHOP -> "<#c77dff>界面切换：鱼饵商店";
        };
        inv.setItem(SLOT_SWITCH_TAB, button(
                switchMat,
                true,
                switchTitle,
                (tab == Tab.SELL ? "<#6ee7ff>▶ 出售鱼获" : "<#71877a>  出售鱼获"),
                (tab == Tab.CODEX ? "<#ffd166>▶ 钓鱼图鉴" : "<#71877a>  钓鱼图鉴")
                        + " <#aab8b0>(" + unlockedCount + "/" + allSpecies.size() + ")",
                (tab == Tab.BAIT_SHOP ? "<#c77dff>▶ 鱼饵商店" : "<#71877a>  鱼饵商店"),
                " ",
                "<#b8ffde>» 左键切换下一个 · 右键切换上一个"
        ));

        double balance = Moneyfilemanager.getPlayerMoney(uid);
        inv.setItem(SLOT_BALANCE, button(
                Material.EMERALD,
                false,
                "<#7CFF4D>当前钱包余额",
                "<#ffd166>" + FishItemFactory.formatPrice(balance) + " " + FishItemFactory.MONEY_SPRITE
        ));

        inv.setItem(SLOT_BACK, button(
                Material.ARROW,
                false,
                "<#b8ffde>« 返回快捷菜单",
                "<#aab8b0>返回 MLC 主菜单"
        ));

        if (page > 0) {
            inv.setItem(SLOT_PREV, button(Material.SPECTRAL_ARROW, false, "<#b8ffde>上一页"));
        }
        if ((page + 1) * PAGE_SIZE < totalItems) {
            inv.setItem(SLOT_NEXT, button(Material.SPECTRAL_ARROW, false, "<#b8ffde>下一页"));
        }

        switch (tab) {
            case SELL -> renderSellTab(inv, page, sellEntries, totalSellValue);
            case CODEX -> renderCodexTab(inv, uid, page, allSpecies, codex, unlockedCount, milestones);
            case BAIT_SHOP -> renderBaitShopTab(inv);
        }

        player.openInventory(inv);
    }

    private static void renderSellTab(Inventory inv, int page, List<FishSlotEntry> entries, BigDecimal totalValue) {
        List<FishSpecies> featuredList = FishSpecies.dailyFeatured(LocalDate.now());
        String multText = FishItemFactory.formatPrice(FishSpecies.pricing().featuredMultiplier()) + "x";
        List<String> featuredLore = new ArrayList<>();
        featuredLore.add("<#aab8b0>今日以下鱼种收购价享 <#ffd166>" + multText + " <#aab8b0>加成：");
        if (featuredList.isEmpty()) {
            featuredLore.add("<#71877a>今日暂未开启高价收购榜");
        } else {
            for (FishSpecies species : featuredList) {
                featuredLore.add(species.rarity().colorTag() + "· " + species.displayName()
                        + " <#71877a>(" + species.conditionLabel() + ")");
            }
        }
        featuredLore.add("<#71877a>» 点击上方或自己背包中的鱼即可单条出售");
        inv.setItem(SLOT_HEADER, button(
                Material.GOLD_INGOT,
                false,
                "<#ffd166>今日高价收购榜 (" + multText + ")",
                featuredLore.toArray(String[]::new)
        ));

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < entries.size(); i++) {
            FishSlotEntry entry = entries.get(start + i);
            ItemStack icon = entry.stack.clone();
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(line(" "));
            lore.add(line(entry.featured
                    ? "<#ffd166>★ 今日高价收购 (" + multText + ")：" + FishItemFactory.formatPrice(entry.price) + " " + FishItemFactory.MONEY_SPRITE
                    : "<#b8ffde>当前收购价：<#ffd166>" + FishItemFactory.formatPrice(entry.price) + " " + FishItemFactory.MONEY_SPRITE));
            lore.add(line("<#7CFF4D>» 点击立即出售此鱼"));
            meta.lore(lore);
            icon.setItemMeta(meta);
            inv.setItem(contentSlot(i), icon);
        }

        String totalText = FishItemFactory.formatPrice(totalValue.setScale(2, RoundingMode.HALF_UP).doubleValue());
        inv.setItem(SLOT_SELL_ALL, button(
                entries.isEmpty() ? Material.BUCKET : Material.CHEST,
                false,
                entries.isEmpty() ? "<#aab8b0>背包暂无可出售的鱼" : "<#ffd166>一键出售全部鱼获",
                "<#aab8b0>待售鱼获：<#d8e3dc>" + entries.size() + " 条",
                "<#aab8b0>预计收入：<#ffd166>" + totalText + " " + FishItemFactory.MONEY_SPRITE,
                entries.isEmpty() ? "<#71877a>去水边钓几条鱼再来吧" : "<#7CFF4D>» 点击全部卖出"
        ));
    }

    private static void renderCodexTab(Inventory inv, UUID uid, int page, List<FishSpecies> allSpecies,
                                       Map<String, PlayerFishEntry> codex, int unlockedCount,
                                       List<MilestoneReward> milestones) {
        var bonusCfg = FishTreasureConfig.recordBonus();
        inv.setItem(SLOT_HEADER, button(
                Material.COMPASS,
                false,
                "<#ffd166>图鉴收集进度：" + unlockedCount + " / " + allSpecies.size(),
                "<#aab8b0>· 首次钓获某鱼种创立全服纪录：<#ffd166>+"
                        + FishItemFactory.formatPrice(bonusCfg.firstServerRecord()) + " " + FishItemFactory.MONEY_SPRITE,
                "<#aab8b0>· 打破全服最大体长纪录：<#ffd166>+"
                        + FishItemFactory.formatPrice(bonusCfg.breakServerRecord()) + " " + FishItemFactory.MONEY_SPRITE,
                "<#71877a>· 下方左右两侧可领取图鉴收集阶梯奖励"
        ));

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < allSpecies.size(); i++) {
            FishSpecies species = allSpecies.get(start + i);
            PlayerFishEntry personal = codex.get(species.id());
            ServerFishRecord serverRec = sharedDatabase != null ? sharedDatabase.getServerRecord(species.id()) : null;

            if (personal == null) {
                List<String> lore = new ArrayList<>();
                lore.add("<#71877a>稀有度：" + species.rarity().colorTag() + species.rarity().label());
                lore.add("<#71877a>出没条件：<#d8e3dc>" + species.conditionLabel());
                lore.add("<#71877a>状态：<#ff8a80>未解锁");
                lore.add(" ");
                lore.add(serverRecordLine(serverRec));
                inv.setItem(contentSlot(i), button(
                        Material.GRAY_DYE,
                        false,
                        "<#71877a>??? (" + species.rarity().label() + ")",
                        lore.toArray(String[]::new)
                ));
            } else {
                ItemStack icon = ItemStack.of(species.material());
                ItemMeta meta = icon.getItemMeta();
                meta.itemName(miniMessage.deserialize("<b>" + species.rarity().colorTag() + species.displayName()));
                if (species.itemModel() != null) {
                    var modelKey = org.bukkit.NamespacedKey.fromString(species.itemModel());
                    if (modelKey != null) meta.setItemModel(modelKey);
                }
                if (species.rarity().hasGlint()) {
                    meta.setEnchantmentGlintOverride(true);
                }
                List<Component> lore = new ArrayList<>();
                lore.add(line("<#aab8b0>" + species.flavor()));
                lore.add(line(" "));
                lore.add(line("<#71877a>稀有度：" + species.rarity().colorTag() + species.rarity().label()));
                lore.add(line("<#71877a>出没条件：<#d8e3dc>" + species.conditionLabel()));
                lore.add(line("<#71877a>体长范围：<#d8e3dc>"
                        + formatCm(species.minCm()) + " ~ " + formatCm(species.maxCm())));
                lore.add(line("<#71877a>累计钓获：<#b8ffde>" + personal.catchCount() + " 条"));
                lore.add(line("<#71877a>个人最大：<#6ee7ff>" + formatCm(personal.maxSize())));
                lore.add(line(serverRecordLine(serverRec)));
                meta.lore(lore);
                icon.setItemMeta(meta);
                inv.setItem(contentSlot(i), icon);
            }
        }

        Set<String> claimed = sharedDatabase != null ? sharedDatabase.getClaimedMilestones(uid) : Set.of();
        for (int i = 0; i < MILESTONE_SLOTS.length && i < milestones.size(); i++) {
            MilestoneReward m = milestones.get(i);
            boolean isClaimed = claimed.contains(m.id());
            boolean canClaim = !isClaimed && unlockedCount >= m.requiredCount();

            String rewardLine = "<#aab8b0>奖励：<#ffd166>"
                    + (m.money() > 0 ? FishItemFactory.formatPrice(m.money()) + " " + FishItemFactory.MONEY_SPRITE : "")
                    + (m.money() > 0 && m.chests() > 0 ? " <#ffd166>+ " : "")
                    + (m.chests() > 0 ? "沉船宝箱 ×" + m.chests() : "");

            if (isClaimed) {
                inv.setItem(MILESTONE_SLOTS[i], button(
                        Material.LIME_DYE,
                        false,
                        "<#7CFF4D>✓ 已领取 · " + m.title(),
                        "<#71877a>达成条件：解锁 " + m.requiredCount() + " 种鱼",
                        rewardLine
                ));
            } else if (canClaim) {
                inv.setItem(MILESTONE_SLOTS[i], button(
                        Material.CHEST_MINECART,
                        true,
                        "<#ffd166>★ 可领取 · " + m.title(),
                        "<#7CFF4D>已达成条件 (" + unlockedCount + "/" + m.requiredCount() + ")",
                        rewardLine,
                        "<#ffd166>» 点击立即领取奖励"
                ));
            } else {
                inv.setItem(MILESTONE_SLOTS[i], button(
                        Material.GRAY_DYE,
                        false,
                        "<#aab8b0>" + m.title() + " (" + unlockedCount + "/" + m.requiredCount() + ")",
                        "<#71877a>解锁 " + m.requiredCount() + " 种鱼后可领取",
                        rewardLine
                ));
            }
        }
    }

    private static void renderBaitShopTab(Inventory inv) {
        inv.setItem(SLOT_HEADER, button(
                Material.FISHING_ROD,
                false,
                "<#c77dff>副手鱼饵使用说明",
                "<#aab8b0>· 将鱼饵拿在<#d8e3dc>副手<#aab8b0>即可在钓鱼时自动生效",
                "<#aab8b0>· 当鱼咬钩进入拉竿小游戏时即会消耗 1 个鱼饵",
                "<#ff7b39>· 下界岩浆垂钓需手持「下界合金钓竿」并副手携带「耐高温鱼饵」",
                "<#71877a>· 左键购买 1 个 · Shift + 左键购买 16 个"
        ));

        FishBait[] baits = FishBait.values();
        for (int i = 0; i < BAIT_SLOTS.length && i < baits.length; i++) {
            FishBait bait = baits[i];
            double unitPrice = FishTreasureConfig.baitPrice(bait);
            double stackPrice = BigDecimal.valueOf(unitPrice)
                    .multiply(BigDecimal.valueOf(16))
                    .setScale(2, RoundingMode.HALF_UP)
                    .doubleValue();

            ItemStack icon = bait.createItem(1);
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(line(" "));
            lore.add(line("<#aab8b0>单价：<#ffd166>" + FishItemFactory.formatPrice(unitPrice) + " " + FishItemFactory.MONEY_SPRITE));
            lore.add(line("<#aab8b0>16 个打包：<#ffd166>" + FishItemFactory.formatPrice(stackPrice) + " " + FishItemFactory.MONEY_SPRITE));
            lore.add(line("<#7CFF4D>» 左键买 1 个 · Shift+左键买 16 个"));
            meta.lore(lore);
            icon.setItemMeta(meta);
            inv.setItem(BAIT_SLOTS[i], icon);
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int raw = event.getRawSlot();
        if (raw < 0) return;

        if (raw >= SIZE) {
            if (holder.tab == Tab.SELL && event.getClickedInventory() == player.getInventory()) {
                sellSingleSlot(player, event.getSlot(), holder.page);
            }
            return;
        }

        switch (raw) {
            case SLOT_SWITCH_TAB -> {
                Tab nextTab = event.getClick() == ClickType.RIGHT ? holder.tab.prev() : holder.tab.next();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                refresh(player, holder.inventory, nextTab, 0);
            }
            case SLOT_BACK -> Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline()) Mlcmenu.open(player);
            });
            case SLOT_PREV -> {
                if (holder.page > 0) refresh(player, holder.inventory, holder.tab, holder.page - 1);
            }
            case SLOT_NEXT -> {
                int total = holder.tab == Tab.SELL ? holder.sellEntries.size()
                        : (holder.tab == Tab.CODEX ? holder.codexSpecies.size() : 0);
                if ((holder.page + 1) * PAGE_SIZE < total) {
                    refresh(player, holder.inventory, holder.tab, holder.page + 1);
                }
            }
            default -> handleTabContentClick(player, holder, raw, event.getClick());
        }
    }

    private void handleTabContentClick(Player player, Holder holder, int raw, ClickType click) {
        switch (holder.tab) {
            case SELL -> {
                if (raw == SLOT_SELL_ALL) {
                    sellAll(player, holder.page);
                    return;
                }
                int idx = contentIndex(raw);
                if (idx >= 0) {
                    int entryIndex = holder.page * PAGE_SIZE + idx;
                    if (entryIndex < holder.sellEntries.size()) {
                        sellSingleSlot(player, holder.sellEntries.get(entryIndex).storageSlot(), holder.page);
                    }
                }
            }
            case CODEX -> {
                for (int i = 0; i < MILESTONE_SLOTS.length && i < holder.milestones.size(); i++) {
                    if (MILESTONE_SLOTS[i] == raw) {
                        claimMilestone(player, holder.milestones.get(i), holder.page);
                        return;
                    }
                }
            }
            case BAIT_SHOP -> {
                if (click != ClickType.LEFT && click != ClickType.SHIFT_LEFT) return;
                FishBait[] baits = FishBait.values();
                for (int i = 0; i < BAIT_SLOTS.length && i < baits.length; i++) {
                    if (BAIT_SLOTS[i] == raw) {
                        buyBait(player, baits[i], click == ClickType.SHIFT_LEFT ? 16 : 1);
                        return;
                    }
                }
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private void claimMilestone(Player player, MilestoneReward reward, int page) {
        if (sharedDatabase == null) return;
        UUID uid = player.getUniqueId();
        int unlocked = countUnlocked(sharedDatabase.getPlayerCodex(uid));
        if (unlocked < reward.requiredCount()) {
            player.sendMessage(line("<#ff8a80>尚未达成「" + reward.title() + "」（需要解锁 " + reward.requiredCount() + " 种鱼）。"));
            return;
        }
        if (!sharedDatabase.claimMilestone(uid, reward.id())) {
            player.sendMessage(line("<#ffd166>你已经领取过该里程碑奖励了。"));
            return;
        }

        if (reward.money() > 0 && !FishTreasureConfig.depositMoney(uid, reward.money())) {
            player.sendMessage(line("<#ff8a80>发放奖励金额时发生异常，请联系管理员。"));
        }
        if (reward.chests() > 0) {
            giveOrDrop(player, FishTreasureConfig.createTreasureChest(reward.chests()));
        }
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.85f, 1.2f);
        player.sendMessage(line("<#ffd166>★ [钓鱼图鉴] <#d8e3dc>已领取里程碑 <#7CFF4D>「" + reward.title() + "」<#d8e3dc>奖励！"));
        refresh(player, player.getOpenInventory().getTopInventory(), Tab.CODEX, page);
    }

    private void buyBait(Player player, FishBait bait, int qty) {
        UUID uid = player.getUniqueId();
        // 确保新玩家在 money_data 表中已建档，避免 withdrawBalance 返回 false
        Moneyfilemanager.getPlayerMoney(uid);

        double unitPrice = FishTreasureConfig.baitPrice(bait);
        double totalCost = BigDecimal.valueOf(unitPrice)
                .multiply(BigDecimal.valueOf(qty))
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();

        if (totalCost > 0 && !Moneyfilemanager.withdrawBalance(uid, totalCost)) {
            player.sendMessage(line("<#ff8a80>余额不足，需要 <#ffd166>" + FishItemFactory.formatPrice(totalCost)
                    + " " + FishItemFactory.MONEY_SPRITE + "<#ff8a80>。"));
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.7f);
            return;
        }

        giveOrDrop(player, bait.createItem(qty));
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.75f, 1.45f);
        player.sendMessage(line("<#b8ffde>[鱼饵商店] <#d8e3dc>购买了 " + bait.colorTag() + bait.displayName()
                + " ×" + qty + "<#d8e3dc>，花费 <#ffd166>" + FishItemFactory.formatPrice(totalCost)
                + " " + FishItemFactory.MONEY_SPRITE + "<#d8e3dc>。"));
        refresh(player, player.getOpenInventory().getTopInventory(), Tab.BAIT_SHOP, 0);
    }

    private void sellSingleSlot(Player player, int storageSlot, int currentPage) {
        if (storageSlot < 0 || storageSlot >= player.getInventory().getStorageContents().length) return;
        ItemStack item = player.getInventory().getItem(storageSlot);
        if (!FishItemFactory.isCustomFish(item)) return;

        Set<String> featuredIds = todayFeaturedIds();
        double price = FishItemFactory.calculateSellPrice(item, featuredIds);
        if (price <= 0.0) return;

        if (!FishTreasureConfig.depositMoney(player.getUniqueId(), price)) {
            player.sendMessage(line("<#ff8a80>出售失败：经济系统保存异常，请稍后再试。"));
            return;
        }

        player.getInventory().setItem(storageSlot, null);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
        player.sendMessage(line("<#b8ffde>[渔市] <#d8e3dc>已出售 ")
                .append(item.displayName())
                .append(line("<#d8e3dc>，获得 <#ffd166>" + FishItemFactory.formatPrice(price)
                        + " " + FishItemFactory.MONEY_SPRITE + "<#d8e3dc>。")));
        refresh(player, player.getOpenInventory().getTopInventory(), Tab.SELL, currentPage);
    }

    private void sellAll(Player player, int currentPage) {
        Set<String> featuredIds = todayFeaturedIds();
        ItemStack[] storage = player.getInventory().getStorageContents();
        List<Integer> slots = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;

        for (int i = 0; i < storage.length; i++) {
            ItemStack item = storage[i];
            if (!FishItemFactory.isCustomFish(item)) continue;
            double price = FishItemFactory.calculateSellPrice(item, featuredIds);
            if (price <= 0.0) continue;
            slots.add(i);
            total = total.add(BigDecimal.valueOf(price));
        }

        if (slots.isEmpty()) {
            player.sendMessage(line("<#ffd166>你的背包里没有可出售的鱼获。"));
            return;
        }

        double payment = total.setScale(2, RoundingMode.HALF_UP).doubleValue();
        if (!FishTreasureConfig.depositMoney(player.getUniqueId(), payment)) {
            player.sendMessage(line("<#ff8a80>出售失败：经济系统保存异常，请稍后再试。"));
            return;
        }

        for (int slot : slots) {
            storage[slot] = null;
        }
        player.getInventory().setStorageContents(storage);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.75f, 1.35f);
        player.sendMessage(line("<#b8ffde>[渔市] <#d8e3dc>成功出售 <#ffd166>" + slots.size()
                + " 条<#d8e3dc>鱼获，共获得 <#ffd166>" + FishItemFactory.formatPrice(payment)
                + " " + FishItemFactory.MONEY_SPRITE + "<#d8e3dc>！"));
        refresh(player, player.getOpenInventory().getTopInventory(), Tab.SELL, currentPage);
    }

    private static int countUnlocked(Map<String, PlayerFishEntry> codex) {
        if (codex.isEmpty()) return 0;
        int count = 0;
        for (FishSpecies species : FishSpecies.all()) {
            if (codex.containsKey(species.id())) count++;
        }
        return count;
    }

    private static String serverRecordLine(ServerFishRecord record) {
        if (record == null) {
            return "<#71877a>全服纪录：<#555e59>暂无保持者（首钓可获奖金）";
        }
        return "<#71877a>全服纪录：<#ffd166>" + formatCm(record.maxSize())
                + " <#aab8b0>by " + record.holderName();
    }

    private static String formatCm(double cm) {
        return String.format(Locale.ROOT, "%.1f cm", cm);
    }

    private static Set<String> todayFeaturedIds() {
        Set<String> ids = new HashSet<>();
        for (FishSpecies species : FishSpecies.dailyFeatured(LocalDate.now())) {
            ids.add(species.id());
        }
        return ids;
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
        if (!leftover.isEmpty()) {
            Location loc = player.getLocation();
            for (ItemStack rest : leftover.values()) {
                player.getWorld().dropItemNaturally(loc, rest);
            }
        }
    }

    private static void refresh(Player player, Inventory expectedTop, Tab tab, int page) {
        Bukkit.getScheduler().runTask(Mlc.instance, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(expectedTop)) {
                open(player, tab, page);
            }
        });
    }

    private static int contentSlot(int index) {
        return 10 + (index / 7) * 9 + (index % 7);
    }

    private static int contentIndex(int rawSlot) {
        int row = rawSlot / 9;
        int col = rawSlot % 9;
        if (row < 1 || row > 4 || col < 1 || col > 7) return -1;
        return (row - 1) * 7 + (col - 1);
    }

    private static Component line(String text) {
        return miniMessage.deserialize("<!i>" + text);
    }

    private static ItemStack button(Material material, boolean glint, String name, String... loreLines) {
        ItemStack item = ItemStack.of(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name));
        if (glint) {
            meta.setEnchantmentGlintOverride(true);
        }
        if (loreLines.length > 0) {
            List<Component> lore = new ArrayList<>(loreLines.length);
            for (String s : loreLines) {
                lore.add(line(s));
            }
            meta.lore(lore);
        }
        item.setItemMeta(meta);
        return item;
    }
}
