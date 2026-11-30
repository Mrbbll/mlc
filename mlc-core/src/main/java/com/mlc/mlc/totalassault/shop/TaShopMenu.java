package com.mlc.mlc.totalassault.shop;

import com.mlc.mlc.mlcmain.mail.MailService;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.data.Datamanager;
import com.mlc.mlc.totalassault.data.Filereader;
import com.mlc.mlc.totalassault.data.TotalAssaultStorage;
import com.mlc.mlc.totalassault.menu.tamenu;
import com.mlc.mlc.totalassault.reward.RewardItemResolver;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Level;

/** 总力战硬币兑换商店 GUI。 */
public final class TaShopMenu {
    private static final int[] CONTENT = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };
    private static final int INFO = 4, BACK = 45, PREVIOUS = 46, PAGE_ICON = 47, NEXT = 52, CLOSE = 53;

    private static final class Holder implements InventoryHolder {
        private final UUID player;
        private final int page;
        private final List<TaShopConfig.ShopEntry> entries = new ArrayList<>();
        private Inventory inventory;

        private Holder(UUID player, int page) {
            this.player = player;
            this.page = page;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private final JavaPlugin plugin;
    private final Supplier<Filereader.ActivityConfig> activitySupplier;
    private volatile TaShopConfig config;

    public TaShopMenu(JavaPlugin plugin, Supplier<Filereader.ActivityConfig> activitySupplier) {
        this.plugin = plugin;
        this.activitySupplier = activitySupplier;
        this.config = TaShopConfig.load(plugin);
    }

    public void reload() {
        this.config = TaShopConfig.load(plugin);
    }

    public void open(Player player) {
        open(player, 0);
    }

    public void open(Player player, int requestedPage) {
        try {
            Instant now = Instant.now();
            long balance = Datamanager.coinBalance(player.getUniqueId());
            List<TaShopConfig.ShopEntry> all = this.config.entries();
            int pages = Math.max(1, (all.size() + CONTENT.length - 1) / CONTENT.length);
            int page = Math.max(0, Math.min(requestedPage, pages - 1));

            Holder holder = new Holder(player.getUniqueId(), page);
            holder.inventory = Bukkit.createInventory(holder, 54, TaText.line("<#b8ffde>总力战商店"));
            ItemStack border = icon(Material.BLACK_STAINED_GLASS_PANE, " ");
            for (int i = 0; i < 9; i++) {
                holder.inventory.setItem(i, border);
                holder.inventory.setItem(45 + i, border);
            }
            for (int row = 1; row < 5; row++) {
                holder.inventory.setItem(row * 9, border);
                holder.inventory.setItem(row * 9 + 8, border);
            }

            ItemStack coinInfo = icon(Material.ECHO_SHARD, "<#7ce8ff>总力战硬币余额",
                    "<#aab8b0>当前持有：<#ffd166>" + balance + " " + RewardItemResolver.TA_COIN_SPRITE,
                    "<#71877a>本期活动限购在下一期新活动开启前均可兑换",
                    "<#71877a>背包已满时商品会自动发入邮箱");
            coinInfo.editMeta(meta -> meta.setItemModel(org.bukkit.NamespacedKey.fromString("mlc:ta_coin")));
            holder.inventory.setItem(INFO, coinInfo);

            int start = page * CONTENT.length;
            for (int i = start; i < Math.min(start + CONTENT.length, all.size()); i++) {
                TaShopConfig.ShopEntry entry = all.get(i);
                holder.entries.add(entry);
                String scopeKey = scopeKey(entry.limitType(), now);
                int purchased = scopeKey == null ? 0 : Datamanager.shopPurchaseCount(player.getUniqueId(), entry.id(), scopeKey);
                holder.inventory.setItem(CONTENT[i - start], buildShopIcon(entry, balance, purchased));
            }

            holder.inventory.setItem(BACK, icon(Material.ARROW, "<#b8ffde>返回总力战"));
            if (page > 0) holder.inventory.setItem(PREVIOUS, icon(Material.ARROW, "<#b8ffde>上一页"));
            if (page + 1 < pages) holder.inventory.setItem(NEXT, icon(Material.ARROW, "<#b8ffde>下一页"));
            holder.inventory.setItem(PAGE_ICON, icon(Material.MAP, "<#aab8b0>第 " + (page + 1) + " / " + pages + " 页"));
            holder.inventory.setItem(CLOSE, icon(Material.BARRIER, "<#ffb4a8>关闭"));
            player.openInventory(holder.inventory);
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "打开总力战商店失败", exception);
            player.sendMessage(TaText.line("<#ffb4a8>总力战商店暂时无法打开，请稍后再试。"));
        }
    }

    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.player.equals(player.getUniqueId())) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= holder.inventory.getSize()) return;
        if (event.getClick() != ClickType.LEFT) return;

        if (slot == CLOSE) {
            later(player, player::closeInventory);
            return;
        }
        if (slot == BACK) {
            later(player, () -> tamenu.open(player));
            return;
        }
        if (slot == PREVIOUS || slot == NEXT) {
            ItemStack item = holder.inventory.getItem(slot);
            if (item != null && item.getType() == Material.ARROW) {
                int nextPage = holder.page + (slot == PREVIOUS ? -1 : 1);
                later(player, () -> open(player, nextPage));
            }
            return;
        }
        for (int i = 0; i < CONTENT.length && i < holder.entries.size(); i++) {
            if (slot != CONTENT[i]) continue;
            TaShopConfig.ShopEntry entry = holder.entries.get(i);
            int currentPage = holder.page;
            later(player, () -> handlePurchase(player, entry, currentPage));
            return;
        }
    }

    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder holder
                && event.getRawSlots().stream().anyMatch(slot -> slot < holder.inventory.getSize())) {
            event.setCancelled(true);
        }
    }

    public void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
    }

    private void handlePurchase(Player player, TaShopConfig.ShopEntry entry, int page) {
        Optional<ItemStack> resolved = RewardItemResolver.resolve(entry.itemSpec());
        if (resolved.isEmpty()) {
            player.sendMessage(TaText.line("<#ffb4a8>该商品配置无效，请联系管理员检查 shop.yml。"));
            return;
        }
        Instant now = Instant.now();
        String scopeKey = scopeKey(entry.limitType(), now);
        int limit = entry.limitType() == TaShopConfig.LimitType.UNLIMITED ? 0 : entry.limit();
        TotalAssaultStorage.ShopPurchaseResult result;
        try {
            result = Datamanager.purchaseShopItem(player.getUniqueId(), entry.id(), scopeKey, entry.cost(), limit, now);
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "总力战商店兑换扣款失败", exception);
            player.sendMessage(TaText.line("<#ffb4a8>兑换失败，请稍后再试。"));
            return;
        }

        if (result.status() == TotalAssaultStorage.ShopPurchaseStatus.LIMIT_REACHED) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            player.sendMessage(TaText.line("<#ffb4a8>该商品已达到限购上限。"));
            open(player, page);
            return;
        }
        if (result.status() == TotalAssaultStorage.ShopPurchaseStatus.INSUFFICIENT_COINS) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            player.sendMessage(TaText.line("<#ffb4a8>总力战硬币不足（需要 <#ffd166>" + entry.cost() + " " + RewardItemResolver.TA_COIN_SPRITE
                    + "<#ffb4a8>，当前 <#ffd166>" + result.balanceAfter() + " " + RewardItemResolver.TA_COIN_SPRITE + "<#ffb4a8>）。"));
            open(player, page);
            return;
        }

        List<ItemStack> stacks = MailService.normalizeStacks(List.of(resolved.get()));
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack stack : stacks) {
            Map<Integer, ItemStack> left = player.getInventory().addItem(stack);
            overflow.addAll(left.values());
        }
        boolean mailedOverflow = false;
        if (!overflow.isEmpty()) {
            try {
                MailService.sendItems(player.getUniqueId(), overflow, null);
                mailedOverflow = true;
            } catch (IOException exception) {
                plugin.getLogger().log(Level.SEVERE, "总力战商店溢出物品写入邮箱失败，改为掉落地面", exception);
                for (ItemStack stack : overflow) {
                    player.getWorld().dropItemNaturally(player.getLocation(), stack);
                }
            }
        }

        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
        String itemName = RewardItemResolver.describeWithSprite(entry.itemSpec());
        player.sendMessage(TaText.line("<#b8ffde>兑换成功：获得 " + itemName
                + " <#aab8b0>（消耗 <#ffd166>" + entry.cost() + " " + RewardItemResolver.TA_COIN_SPRITE
                + "<#aab8b0>，剩余 <#ffd166>" + result.balanceAfter() + " " + RewardItemResolver.TA_COIN_SPRITE
                + "<#aab8b0>" + (mailedOverflow ? "，背包已满部分已发至邮箱" : "") + "）"));
        open(player, page);
    }

    private ItemStack buildShopIcon(TaShopConfig.ShopEntry entry, long balance, int purchased) {
        Optional<ItemStack> resolved = RewardItemResolver.resolve(entry.itemSpec());
        ItemStack display = resolved.map(ItemStack::clone)
                .orElseGet(() -> icon(Material.BARRIER, "<#ffb4a8>无效商品：" + TaText.escape(entry.id())));
        int displayAmount = Math.max(1, Math.min(display.getAmount(), display.getMaxStackSize()));
        display.setAmount(displayAmount);

        ItemMeta meta = display.getItemMeta();
        if (meta != null) {
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(TaText.line("<#4a5c52>──────────────"));
            if (resolved.isPresent() && resolved.get().getAmount() > displayAmount) {
                lore.add(TaText.line("<#aab8b0>单次获得数量：<#ffffff>x" + resolved.get().getAmount()));
            }
            lore.add(TaText.line("<#aab8b0>兑换价格：<#ffd166>" + entry.cost() + " " + RewardItemResolver.TA_COIN_SPRITE));
            boolean soldOut = false;
            if (entry.limitType() == TaShopConfig.LimitType.UNLIMITED) {
                lore.add(TaText.line("<#aab8b0>限购规则：<#b8ffde>不限购"));
            } else {
                int remaining = Math.max(0, entry.limit() - purchased);
                soldOut = remaining <= 0;
                lore.add(TaText.line("<#aab8b0>" + entry.limitType().label() + "："
                        + (soldOut ? "<#ffb4a8>" : "<#ffffff>") + remaining + " / " + entry.limit()));
            }
            if (soldOut) {
                lore.add(TaText.line("<#ffb4a8>已售罄"));
            } else if (balance < entry.cost()) {
                lore.add(TaText.line("<#ffb4a8>硬币不足"));
            } else {
                lore.add(TaText.line("<#b8ffde>» 左键立即兑换"));
            }
            meta.lore(lore);
            display.setItemMeta(meta);
        }
        return display;
    }

    private String scopeKey(TaShopConfig.LimitType type, Instant now) {
        return switch (type) {
            case ACTIVITY -> "ACT:" + activitySupplier.get().id();
            case DAILY -> "DAY:" + Datamanager.ticketDay(now);
            case LIFETIME -> "LIFETIME";
            case UNLIMITED -> null;
        };
    }

    private void later(Player player, Runnable action) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) action.run();
        });
    }

    private static ItemStack icon(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(TaText.line(name));
        meta.lore(java.util.Arrays.stream(lore).map(TaText::line).toList());
        item.setItemMeta(meta);
        return item;
    }
}
