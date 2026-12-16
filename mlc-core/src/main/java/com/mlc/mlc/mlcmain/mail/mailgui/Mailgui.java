package com.mlc.mlc.mlcmain.mail.mailgui;

import com.mlc.mlc.mlcmain.mail.MailService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;

import java.io.File;
import java.io.IOException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.logging.Level;

import static com.mlc.mlc.Mlc.instance;

public final class Mailgui implements InventoryHolder {
    public static final int SIZE = 45, PREV = 45, ALL = 49, NEXT = 53;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());
    private final Inventory inventory;
    private final long[] ids = new long[SIZE];
    public final UUID owner;
    public final int page;
    public final int pages;

    private Mailgui(UUID owner, int requested) throws IOException {
        this.owner = owner;
        int count = MailService.getUnreadCount(owner);
        pages = Math.max(1, (count + SIZE - 1) / SIZE);
        page = Math.clamp(requested, 0, pages - 1);
        inventory = Bukkit.createInventory(this, 54, Component.text(
                "邮箱 · " + (page + 1) + "/" + pages + " · " + count + " 个附件", NamedTextColor.GREEN));
        int slot = 0;
        for (var entry : MailService.page(owner, page * SIZE, SIZE)) {
            ItemStack icon = entry.item();
            ids[slot] = entry.id();
            icon.editMeta(meta -> {
                var original = meta.lore();
                List<Component> lore = original == null ? new ArrayList<>() : new ArrayList<>(original);
                lore.add(Component.empty());
                lore.add(Component.text(entry.title() + " · " + entry.sender(), NamedTextColor.GOLD));
                if (!entry.body().isBlank()) lore.add(Component.text(entry.body(), NamedTextColor.WHITE));
                lore.add(Component.text(TIME.format(Instant.ofEpochMilli(entry.created())), NamedTextColor.GRAY));
                lore.add(Component.text("点击领取", NamedTextColor.GREEN));
                meta.lore(lore);
            });
            inventory.setItem(slot++, icon);
        }
        if (page > 0) button(PREV, Material.ARROW, "上一页");
        button(ALL, Material.CHEST, "一键领取所有页面 · 放不下的附件将保留");
        if (page + 1 < pages) button(NEXT, Material.ARROW, "下一页");
    }

    private void button(int slot, Material type, String text) {
        ItemStack icon = new ItemStack(type);
        icon.editMeta(meta -> meta.displayName(Component.text(text, NamedTextColor.YELLOW)));
        inventory.setItem(slot, icon);
    }

    public long id(int slot) { return ids[slot]; }
    @Override public Inventory getInventory() { return inventory; }

    public static void open(Player player) { open(player, 0); }
    public static void open(Player player, File ignored) { open(player); }

    public static void open(Player player, int page) {
        try {
            player.openInventory(new Mailgui(player.getUniqueId(), page).inventory);
        } catch (IOException | RuntimeException e) {
            instance.getLogger().log(Level.SEVERE, "打开邮箱失败 " + player.getUniqueId(), e);
            player.sendMessage("暂时无法打开邮箱，请联系管理员");
        }
    }
}
