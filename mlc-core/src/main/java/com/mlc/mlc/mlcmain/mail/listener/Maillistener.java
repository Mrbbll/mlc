package com.mlc.mlc.mlcmain.mail.listener;

import com.mlc.mlc.mlcmain.mail.MailService;
import com.mlc.mlc.mlcmain.mail.mailgui.Mailgui;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.IOException;
import java.util.logging.Level;

import static com.mlc.mlc.Mlc.instance;

public final class Maillistener implements Listener {
    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Mailgui) event.setCancelled(true);
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Mailgui menu)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !menu.owner.equals(player.getUniqueId())) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= 54 || event.getCurrentItem() == null) return;
        if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT) return;
        Bukkit.getScheduler().runTask(instance, () -> {
            if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder() != menu) return;
            int page = menu.page;
            try {
                if (slot == Mailgui.PREV && page > 0) page--;
                else if (slot == Mailgui.NEXT && page + 1 < menu.pages) page++;
                else if (slot == Mailgui.ALL && menu.count > 0) claimAll(player);
                else if (slot < Mailgui.SIZE && menu.id(slot) != 0) {
                    if (!MailService.claim(player, menu.id(slot))) player.sendMessage("背包空间不足或附件已领取");
                } else if (slot != Mailgui.REFRESH) return;
                Mailgui.open(player, page);
            } catch (IOException | RuntimeException e) {
                failure(player, e);
            }
        });
    }

    public static void claimAll(Player player) {
        try {
            int count = MailService.claimAll(player);
            int left = MailService.getUnreadCount(player.getUniqueId());
            player.sendMessage("已领取 " + count + " 个附件" + (left > 0 ? "，邮箱还剩 " + left + " 个附件" : ""));
        } catch (IOException | RuntimeException e) {
            failure(player, e);
        }
    }

    private static void failure(Player player, Exception e) {
        instance.getLogger().log(Level.SEVERE, "领取失败 " + player.getUniqueId(), e);
        player.sendMessage("领取异常，请联系管理员核查");
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        try {
            int count = MailService.getUnreadCount(player.getUniqueId());
            if (count > 0) player.sendMessage("你有 " + count + " 个附件待领取，输入 /mail 查看");
        } catch (IOException e) {
            instance.getLogger().log(Level.WARNING, "读取邮箱数量失败", e);
        }
    }
}
