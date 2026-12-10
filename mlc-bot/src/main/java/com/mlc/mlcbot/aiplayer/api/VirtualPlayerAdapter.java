package com.mlc.mlcbot.aiplayer.api;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.bukkit.inventory.InventoryView;

/** Entity engine boundary. All methods must be called on the server thread. */
public interface VirtualPlayerAdapter {
    UUID uniqueId();
    String name();
    Player player();
    Location eyeLocation();
    void steer(Vector direction, boolean jump);
    void stop();
    /** Sends chat only; command strings must be rejected by implementations. */
    void sendChat(String message);
    /** Creates an unattached server crafting view for cancellable crafting events. */
    InventoryView craftingView();
    void look(float yaw, float pitch);
    void swingMainHand();
    void attack(Entity target);
}
