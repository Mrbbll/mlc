package com.mlc.mlcbot.management.pvp;

import org.bukkit.Location;

/** The wilderness spawner only needs lifecycle state and combat spawning. */
public interface WildBotAccess {
    boolean isClosed();
    void spawnWild(Location at);
}
