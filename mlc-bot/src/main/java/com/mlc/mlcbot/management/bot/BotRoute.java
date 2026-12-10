package com.mlc.mlcbot.management.bot;

import com.mlc.mlcbot.navigation.BotNavigator;
import com.mlc.mlcbot.nms.BotPlayer;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

final class BotRoute {
    private final List<Location> waypoints;
    private final boolean loop;
    private final BotNavigator navigator = new BotNavigator(true);
    private int index;

    BotRoute(World world, List<Location> waypoints, boolean loop) {
        if (waypoints.isEmpty()) throw new IllegalArgumentException("路线至少需要一个途经点。");
        this.waypoints = waypoints.stream().map(point -> {
            point.checkFinite();
            if (!world.equals(point.getWorld())) throw new IllegalArgumentException("途经点必须与生成位置在同一世界。");
            return new Location(world, point.getBlockX() + 0.5, point.getBlockY(), point.getBlockZ() + 0.5);
        }).toList();
        this.loop = loop;
    }

    void tick(BotPlayer handle, long tick) {
        if (index == waypoints.size()) return;
        Player bot = handle.getBukkitEntity();
        Location at = bot.getLocation();
        Location target = waypoints.get(index);
        if (!at.getWorld().equals(target.getWorld())) {
            navigator.stop();
            handle.steer(new Vector(), false);
            return;
        }
        if (BotNavigator.hasReached(at, target)) {
            navigator.stop();
            handle.steer(new Vector(), false);
            index++;
            if (loop && index == waypoints.size()) index = 0;
            return;
        }
        Vector direction = navigator.direction(at, target, tick);
        if (direction.lengthSquared() > 0) {
            bot.setRotation((float) Math.toDegrees(Math.atan2(-direction.getX(), direction.getZ())), 0);
        }
        handle.steer(direction, navigator.shouldJump(at));
    }
}
