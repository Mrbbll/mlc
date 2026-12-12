package com.mlc.mlcbot.management.command;

import com.mlc.mlcbot.BotIdentity;
import com.mlc.mlcbot.management.ai.AiCommands;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Standalone /aibot command for creating and managing independent AI players. */
public final class AiBotCommand implements BasicCommand {
    private final JavaPlugin plugin;
    private final AiCommands aiPlayers;

    public AiBotCommand(JavaPlugin plugin, AiCommands aiPlayers) {
        this.plugin = plugin;
        this.aiPlayers = aiPlayers;
    }

    public LiteralCommandNode<CommandSourceStack> tree() {
        var root = Commands.literal("aibot")
                .executes(this::dispatch);
        for (String name : List.of("spawn", "remove", "list", "tp", "status", "reload", "migrate", "forget", "affinity", "goal")) {
            root.then(subBranch(name));
        }
        return root.build();
    }

    private LiteralArgumentBuilder<CommandSourceStack> subBranch(String name) {
        return Commands.literal(name).requires(source -> "affinity".equals(name) || source.getSender().hasPermission(permission())).executes(this::dispatch)
                .then(Commands.argument("参数", StringArgumentType.greedyString())
                        .suggests(this::suggestArguments).executes(this::dispatch));
    }

    private int dispatch(CommandContext<CommandSourceStack> context) {
        execute(context.getSource(), commandArguments(context.getInput().stripTrailing()));
        return 1;
    }

    private CompletableFuture<Suggestions> suggestArguments(CommandContext<CommandSourceStack> context,
                                                            SuggestionsBuilder builder) {
        String input = builder.getInput();
        int start = input.lastIndexOf(' ') + 1;
        SuggestionsBuilder current = builder.createOffset(start);
        suggest(context.getSource(), commandArguments(input)).forEach(current::suggest);
        return current.buildFuture();
    }

    private static String[] commandArguments(String input) {
        int separator = input.indexOf(' ');
        return separator < 0 ? new String[0] : input.substring(separator + 1).stripLeading().split("\\s+", -1);
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!sender.hasPermission(permission()) && (args.length == 0 || !"affinity".equalsIgnoreCase(args[0]))) {
            sender.sendMessage("管理 AI 玩家需要 " + permission() + " 权限。");
            return;
        }
        try {
            switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
                case "affinity" -> {
                    if (args.length == 2 && sender instanceof Player player) aiPlayers.showAffinity(sender, args[1], player.getName());
                    else if (args.length == 3 && sender.hasPermission(permission())) aiPlayers.showAffinity(sender, args[1], args[2]);
                    else throw new IllegalArgumentException("用法: /aibot affinity <AI名称> [在线玩家，管理员可指定]");
                }
                case "spawn" -> spawn(sender, args);
                case "remove" -> remove(sender, args);
                case "list" -> list(sender, args);
                case "tp" -> teleport(sender, args);
                case "goal" -> {
                    if (args.length < 2 || args.length > 4) throw new IllegalArgumentException("用法 /aibot goal <名字> [queue|pause|resume|cancel|home|focus|assist] [参数]");
                    aiPlayers.manageGoal(sender, args[1], args.length > 2 ? args[2] : "status", args.length > 3 ? args[3] : "");
                }
                case "status" -> {
                    if (args.length != 1) throw new IllegalArgumentException("用法: /aibot status");
                    aiPlayers.showStatus(sender);
                }
                case "reload" -> {
                    if (args.length != 1) throw new IllegalArgumentException("用法: /aibot reload");
                    aiPlayers.reload(sender);
                    sender.sendMessage("正在读取 AI 玩家配置……");
                }
                case "migrate" -> {
                    if (args.length != 3) throw new IllegalArgumentException("用法: /aibot migrate <当前AI名称> <旧名称>");
                    aiPlayers.migrateMemory(sender, args[1], args[2]);
                }
                case "forget" -> {
                    if (args.length != 3) throw new IllegalArgumentException("用法: /aibot forget <当前AI名称> <玩家UUID>");
                    aiPlayers.forgetSocialMemory(sender, args[1], args[2]);
                }
                default -> showUsage(sender);
            }
        } catch (IllegalArgumentException e) {
            sender.sendMessage(e.getMessage());
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, "aibot 指令执行失败", e);
            sender.sendMessage("AI 玩家指令执行失败，请查看服务器日志。");
        }
    }

    private void spawn(CommandSender sender, String[] args) {
        if (args.length == 2) {
            if (!(sender instanceof Player player)) {
                throw new IllegalArgumentException("控制台用法: /aibot spawn <名称> <玩家|世界 x y z>");
            }
            Player bot = aiPlayers.spawnNear(player, args[1]);
            sender.sendMessage("已生成 AI 玩家 " + bot.getName() + "（" + coordinates(bot.getLocation()) + "）。");
            return;
        }
        if (args.length == 3) {
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null || BotIdentity.isBot(target)) {
                throw new IllegalArgumentException("找不到在线真人玩家 " + args[2] + "。");
            }
            Player bot = aiPlayers.spawnNear(target, args[1]);
            sender.sendMessage("已在 " + target.getName() + " 附近生成 AI 玩家 " + bot.getName() + "（" + coordinates(bot.getLocation()) + "）。");
            return;
        }
        if (args.length == 6) {
            World world = Bukkit.getWorld(args[2]);
            if (world == null) throw new IllegalArgumentException("找不到世界 " + args[2] + "。");
            double x, y, z;
            try {
                x = Double.parseDouble(args[3]);
                y = Double.parseDouble(args[4]);
                z = Double.parseDouble(args[5]);
            } catch (NumberFormatException ignored) {
                throw new IllegalArgumentException("坐标必须是有效数字。");
            }
            Player bot = aiPlayers.spawnAt(new Location(world, x, y, z), args[1]);
            sender.sendMessage("已生成 AI 玩家 " + bot.getName() + "（" + coordinates(bot.getLocation()) + "）。");
            return;
        }
        throw new IllegalArgumentException("用法: /aibot spawn <名称> [玩家 | 世界 x y z]");
    }

    private void remove(CommandSender sender, String[] args) {
        if (args.length != 2) throw new IllegalArgumentException("用法: /aibot remove <名称|all>");
        if (args[1].equalsIgnoreCase("all")) {
            sender.sendMessage("已移除 " + aiPlayers.removeAll() + " 个 AI 玩家。");
            return;
        }
        boolean removed = aiPlayers.removeByName(args[1]);
        sender.sendMessage(removed ? "已移除 AI 玩家 " + args[1] + "。" : "找不到运行中的 AI 玩家 " + args[1] + "。");
    }

    private void list(CommandSender sender, String[] args) {
        if (args.length != 1) throw new IllegalArgumentException("用法: /aibot list");
        List<AiCommands.AiSummary> active = aiPlayers.list();
        if (active.isEmpty()) {
            sender.sendMessage("当前没有运行中的 AI 玩家。");
            return;
        }
        for (AiCommands.AiSummary bot : active) {
            sender.sendMessage(bot.name() + " [" + bot.mode() + "] 任务=" + bot.task() + " " + coordinates(bot.location()));
        }
    }

    private void teleport(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("该子命令只能由玩家执行。");
            return;
        }
        if (args.length != 2) throw new IllegalArgumentException("用法: /aibot tp <名称>");
        Location target = aiPlayers.location(args[1])
                .orElseThrow(() -> new IllegalArgumentException("找不到运行中的 AI 玩家 " + args[1] + "。"));
        player.teleport(target);
        player.sendMessage("已传送至 AI 玩家 " + args[1] + "。");
    }

    private static String coordinates(Location at) {
        return at.getWorld().getName() + " (" + at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ() + ")";
    }

    private static void showUsage(CommandSender sender) {
        sender.sendMessage("生成: /aibot spawn <名称> [玩家 | 世界 x y z]");
        sender.sendMessage("列表/传送: /aibot list | /aibot tp <名称>");
        sender.sendMessage("移除: /aibot remove <名称|all>");
        sender.sendMessage("/aibot goal <名字> [queue|pause|resume|cancel|home|focus|assist]");
        sender.sendMessage("运维: /aibot status | /aibot reload");
        sender.sendMessage("好感度: /aibot affinity <AI名称> [在线玩家]");
        sender.sendMessage("记忆: /aibot migrate <当前AI名称> <旧名称> | /aibot forget <当前AI名称> <玩家UUID>");
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {

        List<String> options = new ArrayList<>();
        if (args.length <= 1 && !source.getSender().hasPermission(permission())) {
            options.add("affinity");
        } else if (args.length <= 1) {
            options.addAll(List.of("spawn", "remove", "list", "tp", "status", "reload", "migrate", "forget", "affinity", "goal"));
        } else {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("goal".equals(sub) && args.length == 3) {
                options.addAll(List.of("status","queue","pause","resume","cancel","home","focus","assist"));
            } else if ("goal".equals(sub) && args.length == 4 && "focus".equals(args[2])) {
                options.addAll(List.of("balanced","mining","building","exploration","farming","social"));
            } else if ("goal".equals(sub) && (args.length == 2 || args.length == 4)) {
                aiPlayers.list().forEach(bot -> options.add(bot.name()));
            } else if ("remove".equals(sub) && args.length == 2) {
                options.add("all");
                aiPlayers.list().forEach(bot -> options.add(bot.name()));
            } else if (("tp".equals(sub) || "migrate".equals(sub) || "forget".equals(sub) || "affinity".equals(sub)) && args.length == 2) {
                aiPlayers.list().forEach(bot -> options.add(bot.name()));
            } else if ("spawn".equals(sub) && args.length == 3) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (!BotIdentity.isBot(online)) options.add(online.getName());
                }
                for (World world : Bukkit.getWorlds()) options.add(world.getName());
            }
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }

    @Override
    public String permission() {
        return "mlc.op";
    }
}
