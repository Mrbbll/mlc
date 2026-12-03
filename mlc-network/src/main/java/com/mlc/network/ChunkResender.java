package com.mlc.network;

import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;

/** Sends a fresh server chunk on the server thread, including light and block entities. */
final class ChunkResender {
    boolean send(Player player, int x, int z) {
        var level = ((CraftWorld) player.getWorld()).getHandle();
        var chunk = level.getChunkIfLoaded(x, z);
        if (chunk == null) return false;
        var packet = new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null, false);
        ((CraftPlayer) player).getHandle().connection.send(packet);
        return true;
    }
}
