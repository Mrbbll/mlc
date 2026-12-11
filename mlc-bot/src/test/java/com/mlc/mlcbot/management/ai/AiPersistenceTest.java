package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AiPersistenceTest {
    @TempDir Path dir;
    @Test void importsLegacyOnceAndStoresModeChangesInSqlite() throws Exception {
        Files.writeString(dir.resolve("ai-players.yml"), "players:\n  probe:\n    name: Probe\n    modes:\n      auto-eat: false\n");
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(dir.toFile());
        try (var ignored = Files.list(dir)) { assertTrue(ignored.findAny().isPresent()); }
        AiPersistence state = new AiPersistence(plugin);
        assertTrue(state.contains("Probe"));
        assertFalse(state.mode("Probe", "auto-eat", true));
        try (var files = Files.list(dir)) { assertTrue(files.anyMatch(p -> p.getFileName().toString().startsWith("ai-players.yml.legacy-"))); }
        assertFalse(Files.readString(dir.resolve("ai-players.yml")).contains("players:"));
        state.modes("Probe", true, false, true, false);
        state.defeatCooldown("Probe", 987654321L);
        state.save(); state.close();
        AiPersistence restored = new AiPersistence(plugin);
        assertTrue(restored.contains("Probe"));
        assertTrue(restored.mode("Probe", "auto-eat", false));
        assertEquals(987654321L, restored.defeatCooldown("Probe"));
        assertFalse(restored.mode("Probe", "collect-drops", true));
        restored.close();
    }
}
