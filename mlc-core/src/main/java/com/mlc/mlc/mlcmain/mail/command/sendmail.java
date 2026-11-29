package com.mlc.mlc.mlcmain.mail.command;

import com.mlc.mlc.mlcmain.mail.MailService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.List;

public class sendmail implements CommandExecutor {

    @Override
    public boolean onCommand(@NotNull CommandSender commandSender, @NotNull Command command, @NotNull String s, @NotNull String @NotNull [] strings) {

        if (strings.length == 0) {
            commandSender.sendMessage(Component.text("需要提供玩家名字", TextColor.color(0xFF4213)));
            return false;
        }
        if (!(commandSender instanceof Player player)) {
            commandSender.sendMessage(Component.text("该命令只能由玩家执行", TextColor.color(0xFF4213)));
            return false;
        }
        // 先监测手上是否为空
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType() == Material.AIR) {
            commandSender.sendMessage(Component.text("手上物品为空", TextColor.color(0xFF4213)));
            return false;
        }

        OfflinePlayer target = Bukkit.getOfflinePlayer(strings[0]);
        Component notice = Component.text(player.getName() + "向你发送了一封邮件")
                .decoration(TextDecoration.BOLD, true)
                .color(TextColor.fromHexString("#7cff4d"));
        try {
            MailService.sendItems(target.getUniqueId(), List.of(item.clone()), notice);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        // 删除手上物品
        player.getInventory().getItemInMainHand().setAmount(0);
        player.sendMessage(Component.text("成功发送邮件到" + strings[0], TextColor.fromHexString("#7cff4d")));
        return true;
    }

    // 保留旧签名，统一委托给 MailService 写入邮箱文件。
    public void savetomailgui(ItemStack item, String player) throws IOException {
        OfflinePlayer target = Bukkit.getOfflinePlayer(player);
        MailService.sendItems(target.getUniqueId(), List.of(item), null);
    }
}
