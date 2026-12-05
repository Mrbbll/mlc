package com.mlc.mlcbot;

import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Runtime bots for other modules. Call on the server thread while the library is enabled.
 * Spawn locations must be safe, unoccupied and in loaded chunks. Movement requires chunks
 * that tick entities. Route and PvP bots are removed on chunk unload, and all bots are removed
 * when the library shuts down.
 */
public interface BotService {
    /** Creates an idle bot that participates in Paper's player chunk loading. */
    Player spawnIdle(Location at);

    /** Creates a bot with the selected kit and difficulty that targets nearby survival players. */
    Player spawnPvp(Location at, BotType type, BotStrength strength);

    /**
     * Follows the supplied waypoints in order, using the center of each waypoint block.
     * Waypoints must be in the spawn world. At the end the bot idles, or returns to the
     * first waypoint if looping. The route waits and retries if a waypoint is unreachable.
     */
    Player spawnRoute(Location at, List<Location> waypoints, boolean loop);

    /** Removes a bot by its Bukkit entity UUID, returning false if it is already gone. */
    boolean removeBot(UUID entityId);
}
