package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

class BreathingPocketSafetyTest {
    private Block roof(Material type, Material above, Material side) {
        Block roof = mock(Block.class), top = mock(Block.class), adjacent = mock(Block.class);
        when(roof.getType()).thenReturn(type);
        when(top.getType()).thenReturn(above);
        when(adjacent.getType()).thenReturn(side);
        when(roof.getRelative(BlockFace.UP)).thenReturn(top);
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST})
            when(roof.getRelative(face)).thenReturn(adjacent);
        return roof;
    }
    @Test void refusesIndestructibleDangerousOrFloodingRoofs() {
        assertFalse(AiBody.safeBreathingTarget(roof(Material.BEDROCK, Material.AIR, Material.STONE)));
        assertFalse(AiBody.safeBreathingTarget(roof(Material.OBSIDIAN, Material.AIR, Material.STONE)));
        assertFalse(AiBody.safeBreathingTarget(roof(Material.DIRT, Material.GRAVEL, Material.STONE)));
        assertFalse(AiBody.safeBreathingTarget(roof(Material.DIRT, Material.LAVA, Material.STONE)));
        assertFalse(AiBody.safeBreathingTarget(roof(Material.DIRT, Material.AIR, Material.WATER)));
        assertTrue(AiBody.safeBreathingTarget(roof(Material.DIRT, Material.AIR, Material.STONE)));
        assertTrue(AiBody.safeBreathingTarget(roof(Material.ICE, Material.AIR, Material.STONE)));
        assertTrue(AiBody.safeBreathingTarget(roof(Material.STONE_BRICKS, Material.AIR, Material.STONE)));
        assertTrue(AiBody.safeBreathingTarget(roof(Material.GLASS, Material.AIR, Material.STONE)));
    }
}
