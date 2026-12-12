package com.mlc.mlcbot.management.ai;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** AI operations exposed to the standalone /aibot command router. */
public interface AiCommands {
    record AiSummary(UUID id, String name, String mode, String task, Location location) { }

    Player spawnNear(Player near, String name);
    Player spawnAt(Location at, String name);
    boolean removeByName(String name);
    int removeAll();
    List<AiSummary> list();
    Optional<Location> location(String name);
    void manageGoal(CommandSender sender, String name, String action, String value);
    void showStatus(CommandSender requester);
    void showAffinity(CommandSender requester, String botName, String playerName);
    void reload(CommandSender requester);
    void migrateMemory(CommandSender requester, String currentName, String legacyName);
    void forgetSocialMemory(CommandSender requester, String currentName, String playerId);
}
