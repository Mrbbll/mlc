package com.mlc.mlcbot;

import com.mlc.mlcbot.management.bot.BotManager;

import com.mlc.mlcbot.management.command.BotCommand;
import com.mlc.mlcbot.management.bot.BotControl;

import com.mlc.mlcbot.management.npc.PersistentNpcs;

import com.mlc.mlcbot.navigation.BotNavigator;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BotCommandTest {
    private final BotManager manager = mock(BotManager.class);
    private final PersistentNpcs npcs = mock(PersistentNpcs.class);
    private final BotCommand command = new BotCommand(mock(JavaPlugin.class), manager, npcs);

    @Test
    void dispatchesIdlePvpAndRemoveThroughTheOwnedBotSlot() {
        Player player = player();
        when(manager.spawnIdle(player)).thenReturn(new BotControl.SpawnedIdle(1, "Alex_bot_2"));
        execute(player, "spawn");
        execute(player, "spawn", "pvp", "normal", "easy");
        execute(player, "spawn", "npc", "Robin");
        execute(player, "remove");
        execute(player, "remove", "5");
        execute(player, "remove", "all");

        verify(manager).spawnIdle(player);
        verify(player).sendMessage("已生成挂机机器人 #1 Alex_bot_2。");
        verify(manager).spawnOwnedPvp(player, BotType.NORMAL, BotStrength.EASY);
        verify(npcs).spawn(player, "Robin");
        verify(manager).remove(player.getUniqueId());
        verify(manager).remove(player.getUniqueId(), 5);
        verify(manager).removeAll(player.getUniqueId());
    }

    @Test
    void sendsOrderedWaypointsAndKeepsPlayersRoutesSeparate() {
        Player first = player();
        Player second = player();
        World world = mock(World.class);
        WorldBorder border = mock(WorldBorder.class);
        Location a = new Location(world, 1, 64, 1);
        Location b = new Location(world, 4, 64, 1);
        when(world.getWorldBorder()).thenReturn(border);
        when(border.isInside(any(Location.class))).thenReturn(true);
        when(first.getLocation()).thenReturn(a, b);

        try (var navigator = mockStatic(BotNavigator.class)) {
            navigator.when(() -> BotNavigator.canStand(any(Location.class))).thenReturn(true);
            execute(first, "waypoint", "add");
            execute(first, "waypoint", "add");
        }
        execute(second, "spawn", "route");
        verify(manager, never()).spawnRoute(eq(second), any(), eq(false));

        execute(first, "spawn", "route", "loop");
        verify(manager).spawnRoute(first, List.of(a, b), true);

        execute(first, "waypoint", "undo");
        execute(first, "spawn", "route");
        verify(manager).spawnRoute(first, List.of(a), false);

        PlayerQuitEvent quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(first);
        command.onQuit(quit);
        execute(first, "spawn", "route", "loop");
        verify(manager, never()).spawnRoute(first, List.of(a), true);
    }

    private void execute(Player player, String... args) {
        CommandSourceStack source = mock(CommandSourceStack.class);
        when(source.getSender()).thenReturn(player);
        command.execute(source, args);
    }

    private static Player player() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getName()).thenReturn("TestPlayer");
        when(player.hasPermission("mlc.bot")).thenReturn(true);
        return player;
    }
}
