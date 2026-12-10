package com.mlc.mlcbot.management.bot;

import com.mlc.mlcbot.BotStrength;
import com.mlc.mlcbot.BotType;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Operations needed by command and menu management. All calls use the server thread. */
public interface BotControl {
    int PLAYER_LIMIT = 3;
    record SpawnedIdle(long id, String name) { }
    record CommandBot(long id, String mode, Location location) { }
    record MenuBot(UUID id, UUID owner, String name, String mode, Location location) { }
    SpawnedIdle spawnIdle(Player owner);
    long spawnOwnedPvp(Player owner, BotType type, BotStrength strength);
    long spawnRoute(Player owner, List<Location> waypoints, boolean loop);
    boolean remove(UUID owner);
    boolean remove(UUID owner, long id);
    int removeAll(UUID owner);
    List<CommandBot> list(UUID owner);
    List<MenuBot> menuBots(UUID owner, boolean all);
    boolean removeFromMenu(Player actor, UUID id);
}
