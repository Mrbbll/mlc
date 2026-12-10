package com.mlc.mlcbot.management.command;

import com.mlc.mlcbot.management.bot.BotControl;

import com.mlc.mlcbot.management.npc.NpcCommands;

import com.mlc.mlcbot.management.ai.AiCommands;
import com.mlc.mlcbot.BotType;
import com.mlc.mlcbot.BotStrength;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class BotCommand implements BasicCommand, Listener {
    private final JavaPlugin plugin;
    private final BotControl manager;
    private final NpcCommands npcs;
    private final AiCommands aiPlayers;
    private final WaypointManager waypoints = new WaypointManager();

    public BotCommand(JavaPlugin plugin, BotControl manager, NpcCommands npcs) {
        this(plugin, manager, npcs, null);
    }

    public BotCommand(JavaPlugin plugin, BotControl manager, NpcCommands npcs, AiCommands aiPlayers) {
        this.plugin = plugin;
        this.manager = manager;
        this.npcs = npcs;
        this.aiPlayers = aiPlayers;
    }

    public LiteralCommandNode<CommandSourceStack> tree() {
        var pvp = Commands.literal("pvp").executes(this::dispatch)
                .then(Commands.argument("类型", StringArgumentType.word())
                        .suggests(this::suggestArguments).executes(this::dispatch)
                        .then(Commands.argument("难度", StringArgumentType.word())
                                .suggests(this::suggestArguments).executes(this::dispatch)));
        var npc = Commands.literal("npc").executes(this::dispatch)
                .then(Commands.argument("名称", StringArgumentType.word()).executes(this::dispatch));
        var spawn = Commands.literal("spawn").executes(this::dispatch)
                .then(Commands.literal("afk").executes(this::dispatch))
                .then(npc).then(pvp)
                .then(Commands.argument("旧版参数", StringArgumentType.greedyString()).executes(this::dispatch));
        var root = Commands.literal("mlcbot").requires(source -> source.getSender().hasPermission(permission()))
                .executes(this::dispatch).then(spawn);
        for (String name : List.of("ai", "npc", "waypoint", "list", "remove")) root.then(managementBranch(name));
        return root.build();
    }

    private LiteralArgumentBuilder<CommandSourceStack> managementBranch(String name) {
        return Commands.literal(name).executes(this::dispatch)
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
        if (!(sender instanceof Player player)) {
            sender.sendMessage("该指令只能由玩家执行。");
            return;
        }
        if (!player.hasPermission("mlc.bot")) {
            player.sendMessage("你没有使用机器人的权限 (mlc.bot)。");
            return;
        }
        try {
            switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
                case "spawn" -> spawn(player, args);
                case "ai" -> {
                    if (args.length < 2) throw new IllegalArgumentException("用法: /mlcbot ai <reload|status|migrate>");
                    if (!player.hasPermission("mlc.op")) throw new IllegalArgumentException("管理 AI 玩家需要 mlc.op 权限。");
                    if (aiPlayers == null) throw new IllegalArgumentException("AI 玩家服务不可用。");
                    if (args.length == 2 && args[1].equalsIgnoreCase("status")) aiPlayers.showStatus(player);
                    else if (args.length == 2 && args[1].equalsIgnoreCase("reload")) { aiPlayers.reload(player); player.sendMessage("正在读取 AI 玩家配置……"); }
                    else if (args.length == 4 && args[1].equalsIgnoreCase("migrate")) aiPlayers.migrateMemory(player, args[2], args[3]);
                    else if (args.length == 4 && args[1].equalsIgnoreCase("forget")) aiPlayers.forgetSocialMemory(player, args[2], args[3]);
                    else throw new IllegalArgumentException("用法: /mlcbot ai <reload|status>、migrate <当前AI名称> <旧名称> 或 forget <当前AI名称> <玩家UUID>");
                }
                case "npc" -> npcs.manage(player, args);
                case "waypoint" -> waypoints.waypoint(player, args);
                case "list" -> list(player, args);
                case "remove" -> remove(player, args);
                default -> showUsage(player);
            }
        } catch (IllegalArgumentException e) {
            player.sendMessage(e.getMessage());
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, "mlc-bot 指令执行失败", e);
            player.sendMessage("机器人指令执行失败，请查看服务器日志。");
        }
    }

    private void spawn(Player player, String[] args) {
        if (args.length == 1 || args.length == 2 && (args[1].equalsIgnoreCase("afk") || args[1].equalsIgnoreCase("idle"))) {
            BotControl.SpawnedIdle bot = manager.spawnIdle(player);
            player.sendMessage("已生成挂机机器人 #" + bot.id() + " " + bot.name() + "。");
            return;
        }
        if (args[1].equalsIgnoreCase("ai")) {
            if (args.length != 3) throw new IllegalArgumentException("用法: /mlcbot spawn ai <名称>");
            if (aiPlayers == null) throw new IllegalArgumentException("AI 玩家服务不可用。");
            Player bot = aiPlayers.spawn(player, args[2]);
            player.sendMessage("已生成 AI 玩家 " + bot.getName() + "，可使用 /mlcbot list 和 remove 管理。");
            return;
        }
        if (args[1].equalsIgnoreCase("npc")) {
            if (args.length != 3) throw new IllegalArgumentException("用法: /mlcbot spawn npc <名称>");
            npcs.spawn(player, args[2]);
            return;
        }
        if (args[1].equalsIgnoreCase("pvp")) {
            if (args.length != 4) throw new IllegalArgumentException("用法: /mlcbot spawn pvp <类型> <难度>");
            spawnPvp(player, args[2], args[3]);
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("route")) {
            boolean loop = args.length == 3 && args[2].equalsIgnoreCase("loop");
            if (args.length > 3 || (args.length == 3 && !loop && !args[2].equalsIgnoreCase("once"))) {
                throw new IllegalArgumentException("用法: /mlcbot spawn route [once|loop]");
            }
            List<Location> route = waypoints.route(player.getUniqueId());
            long id = manager.spawnRoute(player, route, loop);
            player.sendMessage("已生成路线机器人 #" + id + "，途经点 " + route.size() + " 个，"
                    + (loop ? "循环行走。" : "走完后停止。"));
            return;
        }
        if (args.length != 3) {
            showUsage(player);
            return;
        }
        spawnPvp(player, args[1], args[2]);
    }

    private void spawnPvp(Player player, String typeName, String difficulty) {
        BotType type = BotType.parse(typeName);
        BotStrength strength = BotStrength.parse(difficulty);
        long id = manager.spawnOwnedPvp(player, type, strength);
        player.sendMessage("已生成 " + type.name().toLowerCase(Locale.ROOT) + " 机器人 #" + id + "，强度 "
                + strength.name().toLowerCase(Locale.ROOT) + "，使用固定默认 kits。");
    }

    private void list(Player player, String[] args) {
        if (args.length != 1) {
            player.sendMessage("用法: /mlcbot list");
            return;
        }
        List<BotControl.CommandBot> bots = manager.list(player.getUniqueId());
        if (bots.isEmpty()) player.sendMessage("你没有机器人。");
        for (BotControl.CommandBot bot : bots) {
            player.sendMessage("#" + bot.id() + " " + bot.mode().toLowerCase(Locale.ROOT) + " " + coordinates(bot.location()));
        }
    }

    private void remove(Player player, String[] args) {
        UUID owner = player.getUniqueId();
        if (args.length == 1) {
            player.sendMessage(manager.remove(owner) ? "已移除你最新生成的机器人。" : "你没有机器人。");
        } else if (args.length == 2 && args[1].equalsIgnoreCase("all")) {
            player.sendMessage("已移除 " + manager.removeAll(owner) + " 个机器人。");
        } else if (args.length == 2) {
            long id;
            try {
                id = Long.parseLong(args[1]);
            } catch (NumberFormatException ignored) {
                throw new IllegalArgumentException("机器人编号应为数字，可用 /mlcbot list 查看。");
            }
            player.sendMessage(manager.remove(owner, id) ? "已移除机器人 #" + id + "。" : "你没有编号为 #" + id + " 的机器人。");
        } else {
            player.sendMessage("用法: /mlcbot remove [编号|all]");
        }
    }

    private static String coordinates(Location at) {
        return at.getWorld().getName() + " (" + at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ() + ")";
    }

    private static void showUsage(Player player) {
        player.sendMessage("AI 玩家: /mlcbot spawn ai <名称>；配置与状态: /mlcbot ai <reload|status>");
        player.sendMessage("挂机: /mlcbot spawn [afk]");
        player.sendMessage("NPC: /mlcbot spawn npc <名称>。" + NpcCommands.USAGE);
        player.sendMessage("PvP: /mlcbot spawn pvp <normal|cpvp|anchor|mace|advanced|dummy> <easy|normal|hard|expert>");
        player.sendMessage("查看: /mlcbot list。移除: /mlcbot remove [编号|all]，省略时移除最新一个。");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        waypoints.remove(event.getPlayer().getUniqueId());
    }

    public void clearWaypoints() {
        waypoints.clear();
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (!source.getSender().hasPermission("mlc.bot")) return List.of();
        List<String> options;
        if (args.length <= 1) options = List.of("spawn", "ai", "npc", "list", "remove");
        else if (args[0].equalsIgnoreCase("ai") && args.length == 2 && source.getSender().hasPermission("mlc.op")) options = List.of("reload", "status", "migrate", "forget");
        else if (args[0].equalsIgnoreCase("remove") && args.length == 2) options = List.of("all");
        else if (args[0].equalsIgnoreCase("npc")) options = suggestNpc(args);
        else if (args[0].equalsIgnoreCase("waypoint") && args.length == 2) options = List.of("add", "list", "undo", "clear");
        else if (!args[0].equalsIgnoreCase("spawn")) options = List.of();
        else if (args.length == 2) options = List.of("afk", "ai", "npc", "pvp");
        else if (args.length == 3 && args[1].equalsIgnoreCase("pvp")) options = List.of("normal", "cpvp", "anchor", "mace", "advanced", "dummy");
        else if (args.length == 4 && args[1].equalsIgnoreCase("pvp")) options = List.of("easy", "normal", "hard", "expert");
        else if (args.length == 3 && args[1].equalsIgnoreCase("route")) options = List.of("once", "loop");
        else if (args.length == 3 && !args[1].equalsIgnoreCase("npc") && !args[1].equalsIgnoreCase("afk")
                && !args[1].equalsIgnoreCase("idle")) options = List.of("easy", "normal", "hard", "expert");
        else options = List.of();
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(value -> value.startsWith(prefix)).toList();
    }

    private static List<String> suggestNpc(String[] args) {
        if (args.length == 2) return List.of("list");
        if (args.length == 3) return List.of("waypoint", "start", "stop", "skin", "despawn", "delete");
        if (args.length != 4) return List.of();
        return switch (args[2].toLowerCase(Locale.ROOT)) {
            case "waypoint" -> List.of("add", "list", "undo", "clear");
            case "start" -> List.of("once", "loop");
            case "skin" -> List.of("default");
            default -> List.of();
        };
    }

    @Override
    public String permission() {
        return "mlc.bot";
    }
}
