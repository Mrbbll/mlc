package com.mlc.mlcbot.navigation;

import java.util.Set;
import org.bukkit.Material;

/** Shared policy for block actions planned and executed by the AI navigator. */
public final class BlockTraversalPolicy {
    private static final Set<Material> NATURAL = Set.of(
            Material.STONE, Material.DEEPSLATE, Material.DIRT, Material.GRASS_BLOCK, Material.COARSE_DIRT,
            Material.SAND, Material.RED_SAND, Material.GRAVEL, Material.NETHERRACK, Material.END_STONE,
            Material.GRANITE, Material.DIORITE, Material.ANDESITE, Material.TUFF, Material.CALCITE,
            Material.CLAY, Material.MOSS_BLOCK, Material.SNOW_BLOCK, Material.MUD, Material.PODZOL,
            Material.ROOTED_DIRT, Material.SANDSTONE, Material.RED_SANDSTONE, Material.BASALT,
            Material.BLACKSTONE, Material.DRIPSTONE_BLOCK, Material.PACKED_MUD);
    private BlockTraversalPolicy() { }
    public static boolean canMine(Material type) {
        String name = type.name();
        return NATURAL.contains(type) || name.endsWith("_ORE") || name.endsWith("_LOG") || name.endsWith("_STEM")
                || name.endsWith("_WOOD") || name.endsWith("_HYPHAE") || name.endsWith("_LEAVES");
    }
    public static boolean canBuild(Material type) {
        return type == Material.COBBLESTONE || type == Material.COBBLED_DEEPSLATE || type == Material.DIRT
                || type == Material.NETHERRACK || type.name().endsWith("_PLANKS");
    }
}
