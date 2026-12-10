package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.aiplayer.api.VirtualPlayerAdapter;
import com.mlc.mlcbot.nms.BotPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import org.bukkit.inventory.InventoryView;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Adapter for the embedded Paper-specific player engine. */
final class EmbeddedAiPlayer implements VirtualPlayerAdapter {
    private final BotPlayer handle;
    EmbeddedAiPlayer(BotPlayer handle) { this.handle = handle; }
    @Override public UUID uniqueId() { return handle.getUUID(); }
    @Override public String name() { return handle.getGameProfile().name(); }
    @Override public Player player() { return handle.getBukkitEntity(); }
    @Override public Location eyeLocation() { return player().getEyeLocation(); }
    @Override public void steer(Vector direction, boolean jump) { handle.steer(direction, jump); }
    @Override public void stop() { handle.steer(new Vector(), false); }
    @Override public void sendChat(String message) {
        if (message == null || message.isBlank() || message.stripLeading().startsWith("/")
                || message.codePoints().anyMatch(c -> Character.isISOControl(c) || c == '§')) {
            throw new IllegalArgumentException("Invalid AI chat message");
        }
        player().chat(message);
    }
    @Override public InventoryView craftingView() { return new CraftingMenu(-1, handle.getInventory()).getBukkitView(); }
    @Override public void look(float yaw, float pitch) { player().setRotation(yaw, pitch); }
    @Override public void swingMainHand() { player().swingMainHand(); }
    @Override public void attack(Entity target) { player().attack(target); }
}
