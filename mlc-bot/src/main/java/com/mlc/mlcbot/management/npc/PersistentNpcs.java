package com.mlc.mlcbot.management.npc;

import com.mlc.mlcbot.data.NpcData;
import com.mlc.mlcbot.data.NpcRepository;

import com.mlc.mlcbot.data.NpcData.Motion;
import com.mlc.mlcbot.data.NpcData.Npc;
import com.mlc.mlcbot.data.NpcData.Point;
import com.mlc.mlcbot.navigation.BotNavigator;
import com.mlc.mlcbot.nms.BotSkin;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class PersistentNpcs implements NpcCommands, AutoCloseable {
    private static final int MAX_WAYPOINTS = 32;
    private final JavaPlugin plugin;
    private final Function<Player, Location> findSpawn;
    private final NpcRepository store;
    private final Map<String, Npc> definitions;
    private final Map<String, Object> skinRequests = new HashMap<>();
    private final PacketNpcs visuals;
    private volatile boolean closed;

    public PersistentNpcs(JavaPlugin plugin, Function<Player, Location> findSpawn, NpcRepository store) {
        this.plugin = plugin;
        this.findSpawn = findSpawn;
        this.store = store;
        definitions = store.load(plugin.getLogger());
        visuals = new PacketNpcs(plugin);
        definitions.forEach(visuals::apply);
    }

    public void spawn(Player player, String name) {
        String key = NpcData.key(name);
        Npc npc = definitions.get(key);
        if (npc == null) {
            Location at = findSpawn.apply(player);
            npc = new Npc(name, player.getUniqueId(), Point.of(at), List.of(),
                    storedSkin(BotSkin.from(player.getPlayerProfile())), Motion.STOPPED, true);
            save(key, npc);
        } else {
            requireOwner(player, npc);
            if (!npc.enabled()) {
                npc = npc.withEnabled(true);
                save(key, npc);
            }
        }
        Location at = npc.spawnLocation();
        boolean ready = at != null && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.sendMessage(ready ? "NPC " + npc.name() + " 已就位。" : "NPC " + npc.name() + " 已启用，出生点可用时出现。");
    }

    public void manage(Player player, String[] args) {
        if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
            List<Npc> owned = definitions.values().stream().filter(npc -> npc.owner().equals(player.getUniqueId())).toList();
            if (owned.isEmpty()) player.sendMessage("你还没有保存的 NPC。");
            for (Npc npc : owned) {
                player.sendMessage(npc.name() + " · " + (npc.enabled() ? "已启用" : "已隐藏")
                        + " · 途经点 " + npc.waypoints().size());
            }
            return;
        }
        if (args.length < 3 || args.length > 4) throw new IllegalArgumentException(usage());
        String key = NpcData.key(args[1]);
        Npc npc = definitions.get(key);
        if (npc == null) throw new IllegalArgumentException("找不到 NPC " + args[1] + "。");
        requireOwner(player, npc);
        String action = args[2].toLowerCase(Locale.ROOT);
        switch (action) {
            case "waypoint" -> {
                if (args.length != 4) throw new IllegalArgumentException("用法: /mlcbot npc <名称> waypoint <add|list|undo|clear>");
                waypoint(player, key, npc, args[3]);
            }
            case "start" -> {
                if (npc.waypoints().isEmpty()) throw new IllegalArgumentException("请先为 NPC 添加途经点。");
                String mode = args.length == 4 ? args[3].toLowerCase(Locale.ROOT) : "once";
                Motion motion = switch (mode) {
                    case "once" -> Motion.ONCE;
                    case "loop" -> Motion.LOOP;
                    default -> throw new IllegalArgumentException("用法: /mlcbot npc <名称> start [once|loop]");
                };
                save(key, npc.withRoute(npc.waypoints(), motion));
                if (npc.motion() == motion) visuals.restart(key);
                player.sendMessage("已设置 NPC " + npc.name() + (motion == Motion.LOOP ? " 循环行走。" : " 行走一次。"));
            }
            case "stop" -> {
                if (args.length != 3) throw new IllegalArgumentException(usage());
                save(key, npc.withRoute(npc.waypoints(), Motion.STOPPED));
                player.sendMessage("已停止 NPC " + npc.name() + " 行走。");
            }
            case "despawn" -> {
                if (args.length != 3) throw new IllegalArgumentException(usage());
                save(key, npc.withEnabled(false));
                player.sendMessage("已隐藏 NPC " + npc.name() + "，配置已保存。");
            }
            case "delete" -> {
                if (args.length != 3) throw new IllegalArgumentException("用法: /mlcbot npc <名称> delete");
                delete(key, npc);
                player.sendMessage("已永久删除 NPC " + npc.name() + " 及其配置。");
            }
            case "skin" -> {
                if (args.length != 4) throw new IllegalArgumentException("用法: /mlcbot npc <名称> skin <玩家名|default>");
                setSkin(player, key, args[3]);
            }
            default -> throw new IllegalArgumentException(usage());
        }
    }

    private void waypoint(Player player, String key, Npc npc, String action) {
        List<Point> points = new ArrayList<>(npc.waypoints());
        String message;
        switch (action.toLowerCase(Locale.ROOT)) {
            case "add" -> {
                Location at = player.getLocation();
                if (!npc.spawn().world().equals(at.getWorld().getUID())) {
                    throw new IllegalArgumentException("请在 NPC 出生点所在世界标记。");
                }
                if (points.size() >= MAX_WAYPOINTS) throw new IllegalArgumentException("每个 NPC 最多保存 32 个途经点。");
                if (!BotNavigator.canStand(at) || !at.getWorld().getWorldBorder().isInside(at)) {
                    throw new IllegalArgumentException("请站在可行走的地面上标记途经点。");
                }
                points.add(Point.of(at));
                message = "已保存 NPC 途经点 #" + points.size() + "。";
            }
            case "list" -> {
                if (points.isEmpty()) player.sendMessage("此 NPC 还没有途经点。");
                for (int i = 0; i < points.size(); i++) {
                    Point point = points.get(i);
                    player.sendMessage((i + 1) + ". (" + point.x() + ", " + point.y() + ", " + point.z() + ")");
                }
                return;
            }
            case "undo" -> {
                if (points.isEmpty()) throw new IllegalArgumentException("此 NPC 还没有途经点。");
                points.removeLast();
                message = "已撤销 NPC 的最后一个途经点。";
            }
            case "clear" -> {
                points.clear();
                message = "已清空 NPC 途经点。";
            }
            default -> throw new IllegalArgumentException("用法: /mlcbot npc <名称> waypoint <add|list|undo|clear>");
        }
        save(key, npc.withRoute(points, points.isEmpty() ? Motion.STOPPED : npc.motion()));
        player.sendMessage(message);
    }

    private void setSkin(Player operator, String key, String name) {
        skinRequests.remove(key);
        if (name.equalsIgnoreCase("default")) {
            applySkin(operator, key, BotSkin.DEFAULT);
            return;
        }
        if (!name.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("请输入有效的 Minecraft 玩家名。");
        Player online = Bukkit.getPlayerExact(name);
        BotSkin current = online == null ? BotSkin.DEFAULT : BotSkin.from(online.getPlayerProfile());
        if (current.texture() != null) {
            applySkin(operator, key, current);
            return;
        }
        Object request = new Object();
        skinRequests.put(key, request);
        operator.sendMessage("正在查询 " + name + " 的皮肤。");
        Bukkit.createProfile(name).update().whenComplete((profile, failure) -> {
            if (closed || !plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (closed || !skinRequests.remove(key, request)) return;
                BotSkin skin = failure == null && profile != null ? BotSkin.from(profile) : BotSkin.DEFAULT;
                if (skin.texture() == null) {
                    operator.sendMessage("未找到 " + name + " 的皮肤。");
                    return;
                }
                try {
                    applySkin(operator, key, skin);
                } catch (IllegalArgumentException error) {
                    operator.sendMessage(error.getMessage());
                }
            });
        });
    }

    private static NpcData.Skin storedSkin(BotSkin skin) {
        return new NpcData.Skin(skin.texture(), skin.signature());
    }

    private void applySkin(Player operator, String key, BotSkin skin) {
        Npc npc = definitions.get(key).withSkin(storedSkin(skin));
        save(key, npc);
        operator.sendMessage("已保存 NPC " + npc.name() + " 的皮肤。");
    }

    private void save(String key, Npc npc) {
        try {
            store.save(npc);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "无法保存 NPC " + npc.name(), failure);
            throw new IllegalArgumentException("无法保存 NPC，请查看服务器日志。");
        }
        definitions.put(key, npc);
        visuals.apply(key, npc);
    }

    private void delete(String key, Npc npc) {
        try {
            store.delete(npc.name());
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "无法删除 NPC 配置 " + npc.name(), failure);
            throw new IllegalArgumentException("无法删除 NPC 配置，请查看服务器日志。");
        }
        definitions.remove(key);
        skinRequests.remove(key);
        visuals.remove(key);
    }

    private static void requireOwner(Player player, Npc npc) {
        if (!player.getUniqueId().equals(npc.owner())) throw new IllegalArgumentException("此 NPC 由其他玩家管理。");
    }

    public static String usage() {
        return NpcCommands.USAGE;
    }

    @Override
    public void close() {
        closed = true;
        visuals.close();
        skinRequests.clear();
    }
}
