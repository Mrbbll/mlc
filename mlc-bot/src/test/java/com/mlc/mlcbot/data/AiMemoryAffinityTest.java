package com.mlc.mlcbot.data;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class AiMemoryAffinityTest {
    @TempDir Path directory;

    @Test void initialAndDamageAffinityPersistAcrossRestart() throws Exception {
        UUID player = UUID.randomUUID();
        try (AiMemory memory = new AiMemory(directory)) {
            memory.interaction("ai:test", player, "Alex", "hello");
            assertEquals(50, memory.social("ai:test").getFirst().affinity());
            memory.adjustAffinity("ai:test", player, "Alex", -20, "hit");
            assertEquals(30, memory.social("ai:test").getFirst().affinity());
        }
        try (AiMemory memory = new AiMemory(directory)) {
            assertEquals(30, memory.social("ai:test").getFirst().affinity());
            memory.adjustAffinity("ai:test", player, "Alex", -100, "hit");
            assertEquals(0, memory.social("ai:test").getFirst().affinity());
        }
    }

    @Test void legacyScoresMigrateOnce() throws Exception {
        UUID player = UUID.randomUUID();
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("ai-player-memory.db"));
             var sql = db.createStatement()) {
            sql.execute("CREATE TABLE social (bot TEXT NOT NULL, player TEXT NOT NULL, name TEXT NOT NULL, affinity INTEGER NOT NULL DEFAULT 0, interactions INTEGER NOT NULL DEFAULT 0, impression TEXT NOT NULL DEFAULT '', PRIMARY KEY(bot,player))");
            sql.execute("INSERT INTO social VALUES ('ai:test','" + player + "','Alex',-3,1,'')");
        }
        for (int i = 0; i < 2; i++) try (AiMemory memory = new AiMemory(directory)) {
            assertEquals(47, memory.social("ai:test").getFirst().affinity());
        }
    }

    @Test void firstDamageStartsAtFifty() throws Exception {
        try (AiMemory memory = new AiMemory(directory)) {
            memory.adjustAffinity("ai:test", UUID.randomUUID(), "Alex", -20, "hit");
            assertEquals(30, memory.social("ai:test").getFirst().affinity());
        }
    }
}
