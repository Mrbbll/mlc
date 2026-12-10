package com.mlc.mlcbot.management.command;

import com.mlc.mlcbot.management.bot.BotControl;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
import org.bukkit.plugin.java.JavaPlugin;

/** Player-owned idle bots and administrative management of server-side bots. */
public final class BotMenu implements Listener {
    private static final int SIZE = 54;
    private static final int PAGE_SIZE = 28;
    private static final int PREVIOUS = 45;
    private static final int BACK = 47;
    private static final int SPAWN = 49;
    private static final int SCOPE = 51;
    private static final int NEXT = 53;
    private static final TextColor MINT = TextColor.color(0xb8ffde);
    private static final TextColor GOLD = TextColor.color(0xffd166);
    private static final TextColor MUTED = TextColor.color(0xaab8b0);
    private static final TextColor RED = TextColor.color(0xffb4a8);

    private final JavaPlugin plugin;
    private final BotControl manager;

    public BotMenu(JavaPlugin plugin, BotControl manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    private static final class Holder implements InventoryHolder {
        final UUID viewer;
        final boolean all;
        final int page;
        final int pages;
        final Consumer<Player> back;
        final Map<Integer, UUID> bots = new HashMap<>();
        Inventory inventory;

        Holder(UUID viewer, boolean all, int page, int pages, Consumer<Player> back) {
            this.viewer = viewer;
            this.all = all;
            this.page = page;
            this.pages = pages;
            this.back = back;
        }

        @Override public Inventory getInventory() { return inventory; }
    }

    public void open(Player player, boolean all, int requestedPage, Consumer<Player> back) {
        boolean admin = player.hasPermission("mlc.op");
        all = all && admin;
        List<BotControl.MenuBot> bots = manager.menuBots(player.getUniqueId(), all);
        int pages = Math.max(1, (bots.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.clamp(requestedPage, 0, pages - 1);
        Holder holder = new Holder(player.getUniqueId(), all, page, pages, back);
        String title = all ? "全服假人" : "我的假人";
        Inventory inventory = Bukkit.createInventory(holder, SIZE, line(title, MINT));
        holder.inventory = inventory;

        ItemStack border = icon(Material.BLACK_STAINED_GLASS_PANE, line(" ", MUTED));
        for (int slot = 0; slot < SIZE; slot++) {
            if (slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8) inventory.setItem(slot, border);
        }

        String count = all ? "全服运行中  " + bots.size() + " 个"
                : admin ? "已拥有  " + bots.size() + " 个"
                : "已使用  " + bots.size() + " / " + BotControl.PLAYER_LIMIT;
        inventory.setItem(4, icon(Material.BOOK, line(title, MINT), line(count, MUTED),
                line("第 " + (page + 1) + " / " + pages + " 页", GOLD)));
        if (bots.isEmpty()) {
            inventory.setItem(22, icon(Material.PAPER, line("暂无假人", MUTED),
                    line(all ? "当前没有运行中的假人。" : "点击下方的绿宝石，在脚下生成挂机假人。", MUTED)));
        }

        int first = page * PAGE_SIZE;
        for (int i = first; i < Math.min(bots.size(), first + PAGE_SIZE); i++) {
            BotControl.MenuBot bot = bots.get(i);
            int offset = i - first;
            int slot = 10 + offset / 7 * 9 + offset % 7;
            holder.bots.put(slot, bot.id());
            inventory.setItem(slot, botIcon(bot, all));
        }

        if (page > 0) inventory.setItem(PREVIOUS, icon(Material.ARROW, line("« 上一页", MINT)));
        if (page + 1 < pages) inventory.setItem(NEXT, icon(Material.ARROW, line("下一页 »", MINT)));
        inventory.setItem(BACK, icon(Material.OAK_DOOR, line("« 返回快捷菜单", MINT)));
        inventory.setItem(SPAWN, icon(Material.EMERALD, line("生成挂机假人", GOLD),
                line("在你脚下的安全地面生成，使用你的皮肤。", MUTED),
                line("你下线后，挂机假人仍会留在原地。", MUTED),
                line("» 左键生成", MINT)));
        if (admin) {
            inventory.setItem(SCOPE, icon(Material.COMPASS, line(all ? "查看我的假人" : "查看全服假人", MINT),
                    line(all ? "查看你创建的假人。" : "查看并移除全服运行中的假人。", MUTED)));
        }
        player.openInventory(inventory);
    }

    private static ItemStack botIcon(BotControl.MenuBot bot, boolean showOwner) {
        String mode = switch (bot.mode()) {
            case "AFK" -> "挂机假人";
            case "AI" -> "AI 玩家";
            case "PVP" -> "对战假人";
            case "NPC" -> "路线假人";
            default -> bot.mode();
        };
        Material material = switch (bot.mode()) {
            case "AFK", "AI" -> Material.PLAYER_HEAD;
            case "PVP" -> Material.IRON_SWORD;
            default -> Material.COMPASS;
        };
        var location = bot.location();
        Component position = line(location.getWorld().getName() + "  "
                + location.getBlockX() + ", " + location.getBlockY() + ", " + location.getBlockZ(), MUTED);
        Component name = line(bot.name(), GOLD);
        Component type = line(mode, MINT);
        Component remove = line("» 左键移除", RED);
        if (!showOwner) return icon(material, name, type, position, Component.empty(), remove);

        String creator = bot.owner() == null ? "系统" : Bukkit.getOfflinePlayer(bot.owner()).getName();
        if (creator == null) creator = bot.owner().toString();
        return icon(material, name, type, line("创建者  " + creator, MUTED), position, Component.empty(), remove);
    }

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack icon(Material type, Component name, Component... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name);
        meta.lore(Arrays.asList(lore));
        meta.setHideTooltip(lore.length == 0 && type == Material.BLACK_STAINED_GLASS_PANE);
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.viewer.equals(player.getUniqueId())) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= SIZE || event.getClick() != ClickType.LEFT) return;
        Bukkit.getScheduler().runTask(plugin, () -> handleClick(player, holder, slot));
    }

    private void handleClick(Player player, Holder holder, int slot) {
        if (!player.isOnline() || player.getOpenInventory().getTopInventory() != holder.inventory) return;
        boolean admin = player.hasPermission("mlc.op");
        if (holder.all && !admin) {
            open(player, false, 0, holder.back);
            return;
        }
        switch (slot) {
            case BACK -> holder.back.accept(player);
            case PREVIOUS -> {
                if (holder.page > 0) open(player, holder.all, holder.page - 1, holder.back);
            }
            case NEXT -> {
                if (holder.page + 1 < holder.pages) open(player, holder.all, holder.page + 1, holder.back);
            }
            case SCOPE -> {
                if (admin) open(player, !holder.all, 0, holder.back);
            }
            default -> {
                UUID botId = holder.bots.get(slot);
                if (slot != SPAWN && botId == null) return;
                try {
                    if (slot == SPAWN) {
                        manager.spawnIdle(player);
                        player.sendMessage(line("已在你脚下生成挂机假人。", MINT));
                    } else if (manager.removeFromMenu(player, botId)) {
                        player.sendMessage(line("假人已移除。", MINT));
                    } else {
                        player.sendMessage(line("假人已不在列表中，或你没有移除权限。", RED));
                    }
                } catch (IllegalArgumentException | IllegalStateException e) {
                    player.sendMessage(line(e.getMessage(), RED));
                }
                open(player, holder.all, holder.page, holder.back);
            }
        }
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder
                && event.getRawSlots().stream().anyMatch(slot -> slot < SIZE)) event.setCancelled(true);
    }

    public void close() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Holder) player.closeInventory();
        }
    }
}
