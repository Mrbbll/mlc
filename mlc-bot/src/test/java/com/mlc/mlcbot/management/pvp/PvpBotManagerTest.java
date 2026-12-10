package com.mlc.mlcbot.management.pvp;

import com.mlc.mlcbot.BotService;
import com.mlc.mlcbot.BotStrength;
import com.mlc.mlcbot.BotType;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.HandlerList;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PvpBotManagerTest {
    @Test void wildernessSpawnDelegatesCombatCreationToTheEntityService() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        BotService entities = mock(BotService.class);
        World world = mock(World.class);
        Location location = new Location(world, 1, 64, 2);
        try (var bukkit = mockStatic(Bukkit.class); var handlers = mockStatic(HandlerList.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(mock(PluginManager.class));
            PvpBotManager manager = new PvpBotManager(plugin, id -> null, entities, () -> true);
            assertTrue(manager.isClosed());
            manager.spawnWild(location);
            verify(entities).spawnPvp(eq(location), any(BotType.class), any(BotStrength.class));
            manager.close();
        }
    }

    @Test void handlesTotemEventsOnlyForRegisteredCombatSessions() {
        UUID id = UUID.randomUUID();
        BotSession session = new BotSession(null, BotType.NORMAL, BotStrength.EASY, null);
        session.totems = mock(TotemSupply.class);
        LivingEntity entity = mock(LivingEntity.class);
        when(entity.getUniqueId()).thenReturn(id);
        EntityResurrectEvent event = mock(EntityResurrectEvent.class);
        when(event.getEntity()).thenReturn(entity);
        when(event.getHand()).thenReturn(EquipmentSlot.OFF_HAND);

        try (var bukkit = mockStatic(Bukkit.class); var handlers = mockStatic(HandlerList.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(mock(PluginManager.class));
            PvpBotManager manager = new PvpBotManager(mock(JavaPlugin.class), key -> id.equals(key) ? session : null, mock(BotService.class), () -> false);
            when(session.totems.remaining()).thenReturn(0, 1);
            manager.checkTotemSupply(event);
            verify(event).setCancelled(true);
            manager.checkTotemSupply(event);
            manager.consumeTotemSupply(event);
            verify(event, times(1)).setCancelled(true);
            verify(session.totems).consume();

            when(entity.getUniqueId()).thenReturn(UUID.randomUUID());
            manager.checkTotemSupply(event);
            manager.consumeTotemSupply(event);
            verify(session.totems, times(2)).remaining();
            verifyNoMoreInteractions(session.totems);
            manager.close();
            handlers.verify(() -> HandlerList.unregisterAll(manager));
        }
    }
}
