package com.mlc.mlcbot;

import com.mlc.mlcbot.management.bot.BotManager;
import com.mlc.mlcbot.management.pvp.WildCampSpawner;

import com.mlc.mlcbot.management.command.AiBotCommand;
import com.mlc.mlcbot.management.command.BotCommand;
import com.mlc.mlcbot.management.command.BotMenu;

import com.mlc.mlcbot.management.npc.PersistentNpcs;

import com.mlc.mlcbot.management.ai.AiPlayers;

import com.mlc.mlcbot.data.AiMemory;
import com.mlc.mlcbot.data.NpcStore;
import com.mlc.mlcbot.data.PdcCampSpawnRepository;
import com.mlc.mlcbot.data.YamlAiConfigRepository;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

public final class MlcBot {
    private static BotManager manager;
    private static WildCampSpawner campSpawner;
    private static BotCommand command;
    private static AiBotCommand aiCommand;
    private static PersistentNpcs npcs;
    private static BotMenu menu;
    private static AiPlayers aiPlayers;
    private MlcBot() { }

    public static void init(JavaPlugin plugin) {
        initWithCommands(plugin);
        if (manager == null || campSpawner != null) return;
        campSpawner = new WildCampSpawner(plugin, manager.wildBots(), new PdcCampSpawnRepository(plugin));
        plugin.getServer().getPluginManager().registerEvents(campSpawner, plugin);
        plugin.getLogger().info("mlc-bot loaded (embedded NPC, fixed kits)");
    }

    /** Starts the service and registers the in-game test command. */
    public static void initWithCommands(JavaPlugin plugin) {
        initLibrary(plugin);
        if (manager == null || command != null) return;
        aiPlayers = new AiPlayers(plugin, manager, new AiMemory(plugin.getDataFolder().toPath()), new YamlAiConfigRepository(plugin));
        npcs = new PersistentNpcs(plugin, manager::findPracticeSpawn, new NpcStore(plugin.getDataFolder().toPath().resolve("npc")));
        BotCommand registered = new BotCommand(plugin, manager, npcs);
        AiBotCommand registeredAi = new AiBotCommand(plugin, aiPlayers);
        command = registered;
        aiCommand = registeredAi;
        plugin.getServer().getPluginManager().registerEvents(registered, plugin);
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            if (command == registered) event.registrar().register(registered.tree(), "管理挂机、NPC 和 PvP 机器人");
            if (aiCommand == registeredAi) event.registrar().register(registeredAi.tree(), "创建和管理 AI 玩家");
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
        menu = new BotMenu(plugin, manager);
        plugin.getServer().getPluginManager().registerEvents(menu, plugin);
    }

    /** Empty before startup, after shutdown, or on unsupported server versions. */
    public static Optional<BotService> service() {
        return Optional.ofNullable(manager);
    }

    /** Available when the AI-player subsystem is running. Entity methods require the main thread. */
    public static Optional<com.mlc.mlcbot.aiplayer.api.AiPlayerModule> aiPlayers() {
        return Optional.ofNullable(aiPlayers);
    }

    public static void openMenu(Player player, Consumer<Player> back) {
        if (menu == null) player.sendMessage("假人服务暂不可用。");
        else menu.open(player, false, 0, back);
    }

    public static void shutdown() {
        if (aiPlayers != null) { aiPlayers.close(); aiPlayers = null; }
        if (menu != null) { HandlerList.unregisterAll(menu); menu.close(); menu = null; }
        if (npcs != null) {
            npcs.close();
            npcs = null;
        }
        if (command != null) {
            HandlerList.unregisterAll(command);
            command.clearWaypoints();
            command = null;
        }
        aiCommand = null;
        if (campSpawner != null) {
            HandlerList.unregisterAll(campSpawner);
            campSpawner = null;
        }
        if (manager != null) { manager.close(); manager = null; }
    }
}
