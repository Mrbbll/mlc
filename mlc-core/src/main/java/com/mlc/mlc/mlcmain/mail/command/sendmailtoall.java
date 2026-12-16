package com.mlc.mlc.mlcmain.mail.command;

import com.mlc.mlc.mlcmain.mail.MailService;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

import static com.mlc.mlc.Mlc.instance;

public class sendmailtoall implements CommandExecutor {
    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player) || !player.hasPermission("mlc.op")) return true;
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir() || item.getAmount() <= 0) {
            player.sendMessage("手上物品为空");
            return true;
        }
        var plugin = instance;
        var logger = plugin.getLogger();
        player.sendMessage("正在群发邮件…");
        MailService.sendToAllAsync(item).whenComplete((count, error) -> {
            if (error != null) logger.log(Level.SEVERE, "群发邮件失败", error);
            if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) player.sendMessage(error == null
                        ? "已发送邮件给 " + count + " 名玩家" : "群发失败，请查看日志");
            });
        });
        return true;
    }

    public static int sendToAll(@NotNull ItemStack item) throws IOException {
        return MailService.sendToAll(item);
    }

    public List<String> findplayernames() throws IOException {
        return Arrays.stream(Bukkit.getOfflinePlayers()).map(OfflinePlayer::getName)
                .filter(Objects::nonNull).distinct().toList();
    }
}
