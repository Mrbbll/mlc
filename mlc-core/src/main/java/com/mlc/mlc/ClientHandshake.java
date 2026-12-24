package com.mlc.mlc;

import com.mlc.common.ClientProtocol;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerUnregisterChannelEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.mlc.common.ClientProtocol.CHANNEL;

public final class ClientHandshake implements Listener, PluginMessageListener {
    private enum State { PENDING, CONNECTED }

    private final JavaPlugin plugin;
    private final Map<UUID, State> states = new HashMap<>();

    ClientHandshake(JavaPlugin plugin) {
        this.plugin = plugin;
        var messenger = plugin.getServer().getMessenger();
        messenger.registerIncomingPluginChannel(plugin, CHANNEL, this);
        messenger.registerOutgoingPluginChannel(plugin, CHANNEL);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getOnlinePlayers().forEach(this::request);
    }

    // 客户端自报的协议能力仅用于界面增强，不能用于权限判断。
    public boolean isConnected(Player player) {
        return states.get(player.getUniqueId()) == State.CONNECTED;
    }

    private void request(Player player) {
        if (player.getListeningPluginChannels().contains(CHANNEL)
                && states.putIfAbsent(player.getUniqueId(), State.PENDING) == null) {
            player.sendPluginMessage(plugin, CHANNEL, new byte[]{ClientProtocol.VERSION});
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        request(event.getPlayer());
    }

    @EventHandler
    public void onRegister(PlayerRegisterChannelEvent event) {
        if (CHANNEL.equals(event.getChannel())) request(event.getPlayer());
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (CHANNEL.equals(channel) && ClientProtocol.compatible(message)
                && states.replace(player.getUniqueId(), State.PENDING, State.CONNECTED)) {
            plugin.getLogger().info(player.getName() + " 已连接 MLC 客户端，协议版本 " + ClientProtocol.VERSION);
        }
    }

    @EventHandler
    public void onUnregister(PlayerUnregisterChannelEvent event) {
        if (CHANNEL.equals(event.getChannel())) states.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        states.remove(event.getPlayer().getUniqueId());
    }

    void shutdown() {
        var messenger = plugin.getServer().getMessenger();
        messenger.unregisterIncomingPluginChannel(plugin, CHANNEL, this);
        messenger.unregisterOutgoingPluginChannel(plugin, CHANNEL);
        states.clear();
    }
}
