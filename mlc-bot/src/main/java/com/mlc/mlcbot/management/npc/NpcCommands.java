package com.mlc.mlcbot.management.npc;

import org.bukkit.entity.Player;

/** NPC operations exposed to the command router. */
public interface NpcCommands {
    String USAGE = "用法: /mlcbot npc list 或 /mlcbot npc <名称> <waypoint|start|stop|skin|despawn|delete>";
    void spawn(Player player, String name);
    void manage(Player player, String[] args);
}
