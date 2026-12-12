package com.mlc.mlcbot.management.ai;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.*;

/** Shared main-thread recipe index. Refresh periodically for runtime recipe changes. */
final class AiCookingRecipes {
    private AiCookingRecipes() {}
    private record Key(Material input, Material station) {}
    private static final Map<Key, Optional<CookingRecipe<?>>> matches = new HashMap<>();
    private static final Map<Material, List<CookingRecipe<?>>> stations = new EnumMap<>(Material.class);
    private static final Map<Material, List<FurnaceRecipe>> outputs = new EnumMap<>(Material.class);
    private static int refreshed;
    private static boolean ready;

    static void clear() {
        ready = false;
        matches.clear();
        stations.clear();
        outputs.clear();
    }

    private static void refresh() {
        int tick = Bukkit.getCurrentTick();
        if (ready && tick - refreshed < 600) return;
        clear();
        var recipes = Bukkit.recipeIterator();
        while (recipes.hasNext()) {
            if (!(recipes.next() instanceof CookingRecipe<?> recipe)) continue;
            Material station;
            if (recipe instanceof FurnaceRecipe furnace) {
                station = Material.FURNACE;
                outputs.computeIfAbsent(recipe.getResult().getType(), k -> new ArrayList<>()).add(furnace);
            } else if (recipe instanceof BlastingRecipe) station = Material.BLAST_FURNACE;
            else if (recipe instanceof SmokingRecipe) station = Material.SMOKER;
            else continue;
            stations.computeIfAbsent(station, k -> new ArrayList<>()).add(recipe);
        }
        refreshed = tick;
        ready = true;
    }

    static List<FurnaceRecipe> forOutput(Material output) {
        refresh();
        return outputs.getOrDefault(output, List.of());
    }

    static CookingRecipe<?> lookup(Material input, Material station) {
        if (station != Material.FURNACE && station != Material.SMOKER && station != Material.BLAST_FURNACE) return null;
        refresh();
        return matches.computeIfAbsent(new Key(input, station), key -> {
            var item = new ItemStack(input);
            return stations.getOrDefault(station, List.of()).stream()
                    .filter(recipe -> recipe.getInputChoice().test(item)).findFirst();
        }).orElse(null);
    }
}
