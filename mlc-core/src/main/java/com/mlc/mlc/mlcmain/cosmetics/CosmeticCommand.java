package com.mlc.mlc.mlcmain.cosmetics;

import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.SlotType;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 时装中心命令：
 * - 玩家执行 `/cosmetic` 打开已解锁时装菜单；
 * - 管理员（`mlc.op` / OP）执行 `/cosmetic give|take|list` 管理玩家解锁权限。
 */
public final class CosmeticCommand implements CommandExecutor, TabCompleter {

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sendUsage(sender);
                return true;
            }
            CosmeticMenu.open(player);
            return true;
        }

        if (!isAdmin(sender)) {
            sender.sendMessage(msg("<#ffb4a8>你没有管理时装权限的指令权限。"));
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        return switch (sub) {
            case "give", "add", "grant" -> handleModify(sender, args, true);
            case "take", "remove", "revoke" -> handleModify(sender, args, false);
            case "list", "info" -> handleList(sender, args);
            case "help" -> {
                sendUsage(sender);
                yield true;
            }
            default -> {
                sendUsage(sender);
                yield true;
            }
        };
    }

    private static boolean handleModify(CommandSender sender, String[] args, boolean give) {
        if (args.length < 3 || args.length > 4) {
            sendUsage(sender);
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null || !target.isOnline()) {
            sender.sendMessage(msg("<#ffb4a8>玩家未在线或不存在：<#ffffff>" + args[1]));
            return true;
        }

        String catRaw = args[2].toLowerCase(Locale.ROOT);
        boolean allSlots = catRaw.equals("all") || catRaw.equals("*");
        SlotType slot = allSlots ? null : SlotType.parse(catRaw);
        if (!allSlots && slot == null) {
            sender.sendMessage(msg("<#ffb4a8>未知分类「" + args[2] + "」，可用：back、aura、trail、all"));
            return true;
        }

        String idRaw = args.length >= 4 ? args[3] : (allSlots ? "all" : null);
        if (idRaw == null || idRaw.isBlank()) {
            sendUsage(sender);
            return true;
        }

        boolean allItems = idRaw.equalsIgnoreCase("all") || idRaw.equals("*");
        if (allSlots) {
            if (!allItems) {
                sender.sendMessage(msg("<#ffb4a8>当分类为 all 时，物品参数只能省略或填 all。"));
                return true;
            }
            int changed = 0;
            for (SlotType s : SlotType.values()) {
                changed += give ? CosmeticStore.grantAll(target, s) : CosmeticStore.revokeAll(target, s);
            }
            CosmeticService.refreshPlayer(target);
            CosmeticMenu.refreshIfOpen(target);
            if (give) {
                sender.sendMessage(msg("<#53ff24>已为玩家 <#ffffff>" + target.getName() + " <#53ff24>解锁全部时装（新增 <#ffffff>" + changed + " <#53ff24>项）。"));
                if (!sender.equals(target)) target.sendMessage(msg("<#b8ffde>管理员已为你解锁全部时装。"));
            } else {
                sender.sendMessage(msg("<#ffb4a8>已取消玩家 <#ffffff>" + target.getName() + " <#ffb4a8>的全部内置时装解锁（移除 <#ffffff>" + changed + " <#ffb4a8>项）。"));
                if (!sender.equals(target)) target.sendMessage(msg("<#ffb4a8>你的全部时装权限已被管理员取消。"));
                warnIfAdminBypass(sender, target);
            }
            return true;
        }

        if (allItems) {
            int changed = give ? CosmeticStore.grantAll(target, slot) : CosmeticStore.revokeAll(target, slot);
            CosmeticService.refreshPlayer(target);
            CosmeticMenu.refreshIfOpen(target);
            if (give) {
                sender.sendMessage(msg("<#53ff24>已为玩家 <#ffffff>" + target.getName() + " <#53ff24>解锁全部" + slot.displayName() + "（新增 <#ffffff>" + changed + " <#53ff24>项）。"));
                if (!sender.equals(target)) target.sendMessage(msg("<#b8ffde>管理员已为你解锁全部" + slot.displayName() + "。"));
            } else {
                sender.sendMessage(msg("<#ffb4a8>已取消玩家 <#ffffff>" + target.getName() + " <#ffb4a8>的全部" + slot.displayName() + "权限（移除 <#ffffff>" + changed + " <#ffb4a8>项）。"));
                if (!sender.equals(target)) target.sendMessage(msg("<#ffb4a8>你的全部" + slot.displayName() + "权限已被管理员取消。"));
                warnIfAdminBypass(sender, target);
            }
            return true;
        }

        if (!CosmeticCatalog.exists(slot, idRaw)) {
            sender.sendMessage(msg("<#ffb4a8>在「" + slot.displayName() + "」下找不到 ID：<#ffffff>" + idRaw));
            return true;
        }

        if (give) {
            boolean added = CosmeticStore.grant(target, slot, idRaw);
            CosmeticMenu.refreshIfOpen(target);
            if (added) {
                sender.sendMessage(msg("<#53ff24>已授予 <#ffffff>" + target.getName() + " <#53ff24>" + slot.displayName() + "：<#ffffff>" + idRaw));
                if (!sender.equals(target)) target.sendMessage(msg("<#b8ffde>你已解锁" + slot.displayName() + "：<#ffffff>" + idRaw));
            } else {
                sender.sendMessage(msg("<#ffd166>玩家 <#ffffff>" + target.getName() + " <#ffd166>已拥有该" + slot.displayName() + "权限：<#ffffff>" + idRaw));
            }
        } else {
            boolean removed = CosmeticStore.revoke(target, slot, idRaw);
            CosmeticService.refreshPlayer(target);
            CosmeticMenu.refreshIfOpen(target);
            if (removed) {
                sender.sendMessage(msg("<#ffb4a8>已取消 <#ffffff>" + target.getName() + " <#ffb4a8>的" + slot.displayName() + "权限：<#ffffff>" + idRaw));
                if (!sender.equals(target)) target.sendMessage(msg("<#ffb4a8>你的" + slot.displayName() + "权限已被取消：<#ffffff>" + idRaw));
            } else {
                sender.sendMessage(msg("<#ffd166>玩家 <#ffffff>" + target.getName() + " <#ffd166>的内置记录中未解锁：<#ffffff>" + idRaw));
            }
            warnIfAdminBypass(sender, target);
        }
        return true;
    }

    private static boolean handleList(CommandSender sender, String[] args) {
        if (args.length < 2 || args.length > 3) {
            sendUsage(sender);
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null || !target.isOnline()) {
            sender.sendMessage(msg("<#ffb4a8>玩家未在线或不存在：<#ffffff>" + args[1]));
            return true;
        }

        SlotType filter = args.length == 3 ? SlotType.parse(args[2]) : null;
        if (args.length == 3 && filter == null) {
            sender.sendMessage(msg("<#ffb4a8>未知分类「" + args[2] + "」，可用：back、aura、trail"));
            return true;
        }

        sender.sendMessage(msg("<#b8ffde>=== " + target.getName() + " 的时装解锁状态 ==="));
        if (CosmeticStore.hasAllAccess(target)) {
            sender.sendMessage(msg("<#ffd166>全权限状态：是（OP / mlc.op / mlc.cosmetic.*，可直接使用全部时装）"));
        } else {
            sender.sendMessage(msg("<#aab8b0>全权限状态：否（仅可使用下方已授权饰品）"));
        }

        for (SlotType s : SlotType.values()) {
            if (filter != null && filter != s) continue;
            Set<String> stored = CosmeticStore.storedUnlocked(target, s);
            List<String> effective = CosmeticCatalog.idsFor(s).stream()
                    .filter(id -> CosmeticStore.isUnlocked(target, s, id))
                    .toList();
            sender.sendMessage(msg("<#6ee7ff>" + s.displayName()
                    + " <#aab8b0>(当前可用 " + effective.size() + " / " + CosmeticCatalog.idsFor(s).size()
                    + "，指令授权记录 " + stored.size() + ")"));
            if (!stored.isEmpty()) {
                sender.sendMessage(msg("<#aab8b0>  已授权 ID： <#ffffff>" + String.join(", ", stored)));
            }
        }
        return true;
    }

    private static void warnIfAdminBypass(CommandSender sender, Player target) {
        if (CosmeticStore.hasAllAccess(target)) {
            sender.sendMessage(msg("<#ffd166>提示：" + target.getName() + " 拥有 OP / mlc.op / mlc.cosmetic.* 管理员全解锁权限，仍可使用全部时装。"));
        }
    }

    private static void sendUsage(CommandSender sender) {
        sender.sendMessage(msg("<#b8ffde>=== 时装管理指令 ==="));
        sender.sendMessage(msg("<#ffd166>/cosmetic <#aab8b0>- 打开时装中心"));
        if (isAdmin(sender)) {
            sender.sendMessage(msg("<#ffd166>/cosmetic give <玩家> <back|aura|trail|all> [id|all] <#aab8b0>- 授予时装权限"));
            sender.sendMessage(msg("<#ffd166>/cosmetic take <玩家> <back|aura|trail|all> [id|all] <#aab8b0>- 取消时装权限"));
            sender.sendMessage(msg("<#ffd166>/cosmetic list <玩家> [back|aura|trail] <#aab8b0>- 查看玩家已解锁列表"));
        }
    }

    private static boolean isAdmin(CommandSender sender) {
        return sender.isOp() || sender.hasPermission("mlc.op") || sender.hasPermission("mlc.cosmetic.admin");
    }

    private static Component msg(String text) {
        return miniMessage.deserialize(text);
    }

    @Override
    public @NotNull List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                               @NotNull String alias, @NotNull String[] args) {
        if (!isAdmin(sender)) return List.of();
        if (args.length == 1) {
            return filterPrefix(List.of("give", "take", "revoke", "list", "help"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && (sub.equals("give") || sub.equals("add") || sub.equals("grant")
                || sub.equals("take") || sub.equals("remove") || sub.equals("revoke")
                || sub.equals("list") || sub.equals("info"))) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
            return filterPrefix(names, args[1]);
        }
        if (args.length == 3) {
            if (sub.equals("list") || sub.equals("info")) {
                return filterPrefix(List.of("back", "aura", "trail"), args[2]);
            }
            if (!sub.equals("help")) {
                return filterPrefix(List.of("back", "aura", "trail", "all"), args[2]);
            }
        }
        if (args.length == 4 && !sub.equals("list") && !sub.equals("info") && !sub.equals("help")) {
            SlotType slot = SlotType.parse(args[2]);
            if (slot == null) {
                return filterPrefix(List.of("all"), args[3]);
            }
            List<String> options = new ArrayList<>();
            options.add("all");
            options.addAll(CosmeticCatalog.idsFor(slot));
            return filterPrefix(options, args[3]);
        }
        return List.of();
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(opt);
            }
        }
        return out;
    }
}
