package com.mlc.mlcbot;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** A validated main-hand right click on a visible packet NPC. */
public final class NpcInteractEvent extends PlayerEvent {
    private static final HandlerList HANDLERS = new HandlerList();
    private final String npcName;
    private final Location location;

    public NpcInteractEvent(Player player, String npcName, Location location) {
        super(player);
        this.npcName = npcName;
        this.location = location.clone();
    }

    public String getNpcName() { return npcName; }
    public Location getLocation() { return location.clone(); }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
