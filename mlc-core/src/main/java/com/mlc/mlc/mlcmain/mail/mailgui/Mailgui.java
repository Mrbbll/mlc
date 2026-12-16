package com.mlc.mlc.mlcmain.mail.mailgui;

import com.mlc.mlc.mlcmain.mail.MailService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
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
    public static final int SIZE = 45, PREV = 45, ALL = 49, REFRESH = 51, NEXT = 53;
    private static final TextColor MINT = TextColor.color(0xB8FFDE);
    private static final TextColor GOLD = TextColor.color(0xFFD580);
    private static final TextColor MUTED = TextColor.color(0xA0AEA9);
    private static final TextColor LIGHT = TextColor.color(0xE4F3EE);
    public final int count;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());
    private final Inventory inventory;
    private final long[] ids = new long[SIZE];
    public final UUID owner;
    public final int page;
    public final int pages;

    private Mailgui(UUID owner, int requested) throws IOException {
        this.owner = owner;
        count = MailService.getUnreadCount(owner);
        pages = Math.max(1, (count + SIZE - 1) / SIZE);
        page = Math.clamp(requested, 0, pages - 1);
        inventory = Bukkit.createInventory(this, 54, line("我的邮箱", TextColor.color(0x246451))
                .append(line("  ·  " + (page + 1) + "/" + pages, TextColor.color(0x53655F)))
                .append(line("  ·  待领 " + count, TextColor.color(0x80521B))));
        int slot = 0;
        for (var entry : MailService.page(owner, page * SIZE, SIZE)) {
            ItemStack icon = entry.item();
            ids[slot] = entry.id();
            icon.editMeta(meta -> {
                var original = meta.lore();
                List<Component> lore = original == null ? new ArrayList<>() : new ArrayList<>(original);
                if (!lore.isEmpty()) lore.add(Component.empty());
                lore.add(line("◆ " + entry.title(), GOLD));
                lore.add(line("来自  ", MUTED).append(line(entry.sender(), LIGHT)));
                lore.add(line("时间  " + TIME.format(Instant.ofEpochMilli(entry.created())), MUTED));
                if (!entry.body().isBlank()) {
                    lore.add(Component.empty());
                    for (String paragraph : entry.body().split("\\R")) {
                        int remaining = paragraph.codePointCount(0, paragraph.length());
                        for (int start = 0; remaining > 0; remaining -= 20) {
                            int end = paragraph.offsetByCodePoints(start, Math.min(20, remaining));
                            lore.add(line(paragraph.substring(start, end), LIGHT));
                            start = end;
                        }
                    }
                }
                lore.add(Component.empty());
                lore.add(line("点击领取此附件", MINT));
                meta.lore(lore);
            });
            inventory.setItem(slot++, icon);
        }
        if (count == 0) {
            button(22, Material.PAPER, line("暂无待领附件", MINT), line("收到邮件后，点击下方时钟刷新", MUTED));
        }
        for (int index : new int[]{46, 48, 50, 52}) {
            button(index, Material.GRAY_STAINED_GLASS_PANE, Component.empty());
        }
        if (page > 0) button(PREV, Material.SPECTRAL_ARROW, line("← 上一页", MINT),
                line("前往第 " + page + " 页", MUTED));
        else button(PREV, Material.GRAY_DYE, line("已是首页", MUTED));
        button(47, Material.WRITABLE_BOOK, line("邮箱概览", MINT),
                line("本页  " + slot + " 个附件", LIGHT), line("全部  " + count + " 个附件", GOLD),
                Component.empty(), line("悬停查看邮件，点击领取附件", MUTED));
        if (count > 0) button(ALL, Material.CHEST, line("一键领取", GOLD),
                line("领取所有页面的 " + count + " 个附件", LIGHT), line("背包装不下的附件会留在邮箱", MUTED));
        else button(ALL, Material.HOPPER, line("没有可领取的附件", MUTED));
        button(REFRESH, Material.CLOCK, line("刷新邮箱", MINT), line("在当前页查看最新状态", MUTED));
        if (page + 1 < pages) button(NEXT, Material.SPECTRAL_ARROW, line("下一页 →", MINT),
                line("前往第 " + (page + 2) + " 页", MUTED));
        else button(NEXT, Material.GRAY_DYE, line("已是末页", MUTED));
    }

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private void button(int slot, Material type, Component name, Component... lore) {
        ItemStack icon = new ItemStack(type);
        icon.editMeta(meta -> {
            meta.displayName(name);
            if (lore.length > 0) meta.lore(List.of(lore));
        });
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
