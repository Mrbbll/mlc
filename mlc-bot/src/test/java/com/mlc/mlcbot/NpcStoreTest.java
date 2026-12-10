package com.mlc.mlcbot;

import com.mlc.mlcbot.management.bot.BotManager;

import com.mlc.mlcbot.data.NpcStore;
import com.mlc.mlcbot.data.NpcData;

import com.mlc.mlcbot.data.NpcData.Motion;
import com.mlc.mlcbot.data.NpcData.Npc;
import com.mlc.mlcbot.data.NpcData.Point;
import com.mlc.mlcbot.data.NpcData.Skin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class NpcStoreTest {
    @TempDir Path files;

    @Test void npcRoundTripsSkinAndOrderedWaypointsWithoutAnOnlineWorld() throws Exception {
        UUID world = UUID.randomUUID();
        Point spawn = new Point(world, 1.5, 70, -6.5, 90, 0);
        Point first = new Point(world, -3, 70, -6, 0, 0);
        Point second = new Point(world, -3, 71, -8, 0, 0);
        Npc npc = new Npc("Robin", UUID.randomUUID(), spawn, List.of(first, second),
                new Skin("signed-texture", "signature"), Motion.LOOP, true);
        NpcStore store = new NpcStore(files);
        store.save(npc);
        assertTrue(Files.isRegularFile(files.resolve("npc-robin.yml")));
        assertEquals(npc, store.load(Logger.getAnonymousLogger()).get("robin"));

        Npc paused = npc.withRoute(npc.waypoints(), Motion.STOPPED).withEnabled(false);
        store.save(paused);
        assertEquals(paused, store.load(Logger.getAnonymousLogger()).get("robin"));
    }

    @Test void namesFitPlayerProfilesAndCannotEscapeTheirDirectory() {
        assertEquals("Alex_bot_1", BotManager.uniqueName("Alex", "_bot", name -> false));
        assertEquals("abcdefghij_bot_1", BotManager.uniqueName("abcdefghijklmnop", "_bot", name -> false));
        assertEquals("Alex_bot_3", BotManager.uniqueName("Alex", "_bot",
                name -> name.equals("Alex_bot_1") || name.equals("Alex_bot_2")));
        assertEquals("abcdefghij_bot_2", BotManager.uniqueName("abcdefghijklmnop", "_bot",
                name -> name.equals("abcdefghij_bot_1")));
        assertThrows(IllegalArgumentException.class, () -> NpcData.key("../npc"));
    }

    @Test void deletingOneNpcRemovesOnlyItsFileAndPreventsItsRestoration() throws Exception {
        UUID owner = UUID.randomUUID();
        Point spawn = new Point(UUID.randomUUID(), 3, 70, -5, 0, 0);
        Npc robin = new Npc("Robin", owner, spawn, List.of(), Skin.DEFAULT, Motion.STOPPED, true);
        Npc linus = new Npc("Linus", owner, spawn, List.of(), Skin.DEFAULT, Motion.STOPPED, false);
        NpcStore store = new NpcStore(files);
        store.save(robin);
        store.save(linus);

        assertThrows(IllegalArgumentException.class, () -> store.delete("../npc-linus"));
        store.delete("ROBIN");
        assertFalse(Files.exists(files.resolve("npc-robin.yml")));
        assertEquals(java.util.Map.of("linus", linus), store.load(Logger.getAnonymousLogger()));
    }
}
