package com.mlc.mlcbot.management.command;

import com.mlc.mlcbot.navigation.BotNavigator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Per-player draft routes used by the command router. */
public final class WaypointManager {
    private static final int MAX_WAYPOINTS = 32;
    private final Map<UUID, List<Location>> waypoints = new HashMap<>();

    public List<Location> route(UUID owner) {
        List<Location> route = waypoints.get(owner);
        if (route == null) throw new IllegalArgumentException("请先用 /mlcbot waypoint add 标记途经点。");
        return List.copyOf(route);
    }

    public void remove(UUID owner) { waypoints.remove(owner); }
    public void clear() { waypoints.clear(); }

    public void waypoint(Player player, String[] args) {
        if (args.length != 2) {
            player.sendMessage("用法: /mlcbot waypoint <add|list|undo|clear>");
            return;
        }
        UUID id = player.getUniqueId();
        List<Location> route = waypoints.getOrDefault(id, List.of());
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> addWaypoint(player, route);
            case "list" -> {
                if (route.isEmpty()) player.sendMessage("还没有标记途经点。");
                for (int index = 0; index < route.size(); index++) {
                    player.sendMessage((index + 1) + ". " + coordinates(route.get(index)));
                }
            }
            case "undo" -> {
                if (route.isEmpty()) {
                    player.sendMessage("还没有标记途经点。");
                    return;
                }
                Location removed = route.removeLast();
                if (route.isEmpty()) waypoints.remove(id);
                player.sendMessage("已撤销途经点 " + coordinates(removed) + "。");
            }
            case "clear" -> {
                waypoints.remove(id);
                player.sendMessage("已清空标记的途经点。");
            }
            default -> player.sendMessage("用法: /mlcbot waypoint <add|list|undo|clear>");
        }
    }

    private void addWaypoint(Player player, List<Location> route) {
        Location at = player.getLocation();
        if (!route.isEmpty() && !route.getFirst().getWorld().equals(at.getWorld())) {
            throw new IllegalArgumentException("同一条路线的途经点必须在同一个世界。");
        }
        if (route.size() >= MAX_WAYPOINTS) {
            throw new IllegalArgumentException("一条测试路线最多标记 " + MAX_WAYPOINTS + " 个途经点。");
        }
        if (!BotNavigator.canStand(at) || !at.getWorld().getWorldBorder().isInside(at)) {
            throw new IllegalArgumentException("请站在已加载且可行走的地面上标记途经点。");
        }
        List<Location> saved = waypoints.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayList<>());
        saved.add(at);
        player.sendMessage("已标记途经点 #" + saved.size() + " " + coordinates(at) + "。");
    }

    private static String coordinates(Location at) {
        return at.getWorld().getName() + " (" + at.getBlockX() + ", " + at.getBlockY() + ", " + at.getBlockZ() + ")";
    }

}
