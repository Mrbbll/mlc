package com.mlc.mlcbot;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.Optional;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

public final class MlcBot {
    private static BotManager manager;
    private static WildCampSpawner campSpawner;
    private static BotCommand command;
    private static PersistentNpcs npcs;
    private MlcBot() { }

    public static void init(JavaPlugin plugin) {
        initWithCommands(plugin);
        if (manager == null || campSpawner != null) return;
        campSpawner = new WildCampSpawner(plugin, manager);
        plugin.getServer().getPluginManager().registerEvents(campSpawner, plugin);
        plugin.getLogger().info("mlc-bot loaded (embedded NPC, fixed kits)");
    }

    /** Starts the service and registers the in-game test command. */
    public static void initWithCommands(JavaPlugin plugin) {
        initLibrary(plugin);
        if (manager == null || command != null) return;
        npcs = new PersistentNpcs(plugin, manager);
        BotCommand registered = new BotCommand(plugin, manager, npcs);
        command = registered;
        plugin.getServer().getPluginManager().registerEvents(registered, plugin);
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            if (command == registered) event.registrar().register(registered.tree(), "管理挂机、NPC 和 PvP 机器人");
        });
    }

    /** Starts the shared service for the host plugin. */
    public static void initLibrary(JavaPlugin plugin) {
        if (manager != null) return;
        if (!plugin.getServer().getMinecraftVersion().equals("26.3")) {
            plugin.getLogger().warning("mlc-bot 的内部假人实现目前仅适配 Paper 26.3，模块未启用。");
            return;
        }
        manager = new BotManager(plugin);
    }

    /** Empty before startup, after shutdown, or on unsupported server versions. */
    public static Optional<BotService> service() {
        return Optional.ofNullable(manager);
    }

    public static void shutdown() {
        if (npcs != null) {
            npcs.close();
            npcs = null;
        }
        if (command != null) {
            HandlerList.unregisterAll(command);
            command.clearWaypoints();
            command = null;
        }
        if (campSpawner != null) {
            HandlerList.unregisterAll(campSpawner);
            campSpawner = null;
        }
        if (manager != null) { manager.close(); manager = null; }
    }
}
