package com.mlc.mlcbot.management.ai;

import org.junit.jupiter.api.Test;
import org.bukkit.Material;
import static org.junit.jupiter.api.Assertions.*;

class AiBreakFailureTest {
    @Test void distinguishesCancelledAndUnchangedBlocksFromSuccess() {
        assertEquals("BREAK_CANCELLED", AiBody.breakFailure(true, true, false));
        assertEquals("BREAK_DENIED", AiBody.breakFailure(false, false, true));
        assertEquals("BREAK_DENIED", AiBody.breakFailure(false, true, true));
        assertNull(AiBody.breakFailure(false, true, false));
    }

    @Test void navigationMiningTargetsNaturalBlocksRatherThanContainers() {
        assertTrue(AiBody.naturalNavigationObstacle(Material.STONE));
        assertTrue(AiBody.naturalNavigationObstacle(Material.OAK_LOG));
        assertFalse(AiBody.naturalNavigationObstacle(Material.CHEST));
        assertFalse(AiBody.naturalNavigationObstacle(Material.BEDROCK));
    }
    @Test void bridgeMaterialsExcludeFallingAndValuableBlocks() {
        assertTrue(AiBody.bridgeMaterial(Material.COBBLESTONE));
        assertTrue(AiBody.bridgeMaterial(Material.OAK_PLANKS));
        assertFalse(AiBody.bridgeMaterial(Material.SAND));
        assertFalse(AiBody.bridgeMaterial(Material.DIAMOND_BLOCK));
    }
}
