package com.mlc.mlc;

import com.mlc.common.CameraState;
import com.mlc.common.ClientProtocol;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerUnregisterChannelEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static com.mlc.common.ClientProtocol.CHANNEL;

public final class ClientHandshake implements Listener, PluginMessageListener {
    private final JavaPlugin plugin;
    private final Set<UUID> farmHudClients = new HashSet<>();
    private final Set<UUID> connected = new HashSet<>();
    private final List<Consumer<Player>> connectListeners = new CopyOnWriteArrayList<>();

    ClientHandshake(JavaPlugin plugin) {
        this.plugin = plugin;
        var messenger = plugin.getServer().getMessenger();
        messenger.registerIncomingPluginChannel(plugin, CHANNEL, this);
        messenger.registerOutgoingPluginChannel(plugin, CHANNEL);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    void registerCommands() {
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("mlc", "调试客户端镜头", new ExecutorCommand("mlc", "调试客户端镜头",
                        "/mlc cam fixed <玩家> <x> <y> <z> [pitch yaw distance fov lerpMs] 或 /mlc cam normal <玩家> [lerpMs]",
                        "mlc.op", this::command)));
    }

    public boolean supportsFarmHud(Player player) {
        return farmHudClients.contains(player.getUniqueId());
    }

    public boolean isConnected(Player player) {
        return player != null && connected.contains(player.getUniqueId());
    }

    public void addConnectListener(Consumer<Player> listener) {
        if (listener != null) {
            connectListeners.add(listener);
        }
    }

    public void removeConnectListener(Consumer<Player> listener) {
        connectListeners.remove(listener);
    }

    public boolean send(Player player, ClientProtocol.Packet packet) {
        if (!isConnected(player) || packet == null) {
            return false;
        }
        player.sendPluginMessage(plugin, CHANNEL, ClientProtocol.encode(packet));
        return true;
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!CHANNEL.equals(channel) || isConnected(player)) return;
        if (!(ClientProtocol.decode(message).orElse(null) instanceof ClientProtocol.Hello hello)) return;
        boolean ok = hello.clientProtoVer() == ClientProtocol.VERSION && !hello.modVersion().isBlank();
        var ack = new ClientProtocol.Ack(ClientProtocol.VERSION, ok, ok ? "" : "Unsupported client version");
        player.sendPluginMessage(plugin, CHANNEL, ClientProtocol.encode(ack));
        if (ok) {
            connected.add(player.getUniqueId());
            if (hello.farmHud()) farmHudClients.add(player.getUniqueId());
            for (Consumer<Player> listener : connectListeners) {
                listener.accept(player);
            }
        }
    }

    private boolean command(CommandSender sender, Command command, String label, String[] args) {
        if (args.length < 3 || !"cam".equals(args[0])) return false;
        var player = plugin.getServer().getPlayerExact(args[2]);
        if (player == null || !isConnected(player)) {
            sender.sendMessage(player == null ? "玩家不在线" : "目标玩家尚未完成 MLC 客户端握手");
            return true;
        }
        var pos = player.getLocation();
        try {
            var state = CameraState.parse(args[1], Arrays.copyOfRange(args, 3, args.length),
                    pos.getX(), pos.getY(), pos.getZ());
            player.sendPluginMessage(plugin, CHANNEL, ClientProtocol.encode(state));
            sender.sendMessage("已向 " + player.getName() + " 发送镜头指令 " + state.mode());
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @EventHandler
    public void onUnregister(PlayerUnregisterChannelEvent event) {
        if (CHANNEL.equals(event.getChannel())) forget(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        forget(event.getPlayer());
    }

    private void forget(Player player) {
        connected.remove(player.getUniqueId());
        farmHudClients.remove(player.getUniqueId());
    }

    void shutdown() {
        var messenger = plugin.getServer().getMessenger();
        messenger.unregisterIncomingPluginChannel(plugin, CHANNEL, this);
        messenger.unregisterOutgoingPluginChannel(plugin, CHANNEL);
        farmHudClients.clear();
        connected.clear();
        connectListeners.clear();
    }
}
