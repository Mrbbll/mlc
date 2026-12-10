package com.mlc.mlcbot.management.ai;

import org.bukkit.entity.Player;

/** AI operations exposed to the command router. */
public interface AiCommands {
    Player spawn(Player owner, String name);
    void showStatus(Player requester);
    void reload(Player requester);
    void migrateMemory(Player requester, String currentName, String legacyName);
    void forgetSocialMemory(Player requester, String currentName, String playerId);
}
