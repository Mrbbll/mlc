package com.mlc.mlcbot.aiplayer.api;

import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Runtime AI-player service. Invoke entity operations on the server thread. */
public interface AiPlayerModule extends AutoCloseable {
    /** Creates an AI player at a safe location near the reference player. */
    Player spawn(Player near, String name);

    /** Creates an AI player at the given safe location. */
    Player spawn(Location at, String name);

    /** Removes a player created by this service and releases its queued work. */
    boolean remove(UUID entityId);

    /** Runtime entity IDs; this list does not imply the entities are online network players. */
    List<UUID> players();

    @Override void close();
}
