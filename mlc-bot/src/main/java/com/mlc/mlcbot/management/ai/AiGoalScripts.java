package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.navigation.BotNavigator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Local scripts use body actions for movement, collection, placement and transfers. */
final class AiGoalScripts {
    private AiGoalScripts() {}

    static int supplies(Player bot) {
        int count = 0;
        for (ItemStack item : bot.getInventory().getStorageContents())
            if (AiItemPolicy.ordinary(item) && (item.getType() == Material.DIRT
                    || item.getType() == Material.COBBLESTONE || item.getType().name().endsWith("_PLANKS")))
                count += item.getAmount();
        return count;
    }

    static boolean moveToEntrance(Player bot, AiBody body, long tick) {
        Location here = bot.getLocation().getBlock().getLocation().add(.5,0,.5);
        for (int radius = 2; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx),Math.abs(dz)) != radius) continue;
                Location at = here.clone().add(dx,0,dz);
                if (!at.isChunkLoaded() || !bot.getWorld().getWorldBorder().isInside(at)) continue;
                Material floor = at.getBlock().getRelative(0,-1,0).getType();
                if (floor != Material.STONE && floor != Material.GRASS_BLOCK && floor != Material.DIRT
                        && floor != Material.DEEPSLATE) continue;
                if (!BotNavigator.canStand(at)) continue;
                body.move(at,tick);
                return true;
            }
        }
        return false;
    }

    static boolean explore(Player bot, AiBody body, long tick) {
        var random = ThreadLocalRandom.current();
        for (int i = 0; i < 24; i++) {
            int x = random.nextInt(-10,11), z = random.nextInt(-10,11);
            if (x*x+z*z < 16) continue;
            for (int dy : new int[]{0,1,-1}) {
                Location at = bot.getLocation().add(x,dy,z);
                if (at.isChunkLoaded() && bot.getWorld().getWorldBorder().isInside(at) && BotNavigator.canStand(at)) {
                    body.move(at,tick);
                    return true;
                }
            }
        }
        return false;
    }

    static boolean cook(Player bot, AiBody body, long tick) {
        if (!bot.getInventory().contains(Material.COAL) && !bot.getInventory().contains(Material.CHARCOAL)) return false;
        for (Material item : List.of(Material.BEEF,Material.CHICKEN,Material.MUTTON,Material.PORKCHOP,
                Material.COD,Material.SALMON,Material.POTATO,Material.RABBIT)) {
            int count = AiGoalManager.count(bot,item);
            if (count <= 0 || AiFacilities.forSmelting(bot.getLocation(),12,item) == null) continue;
            body.smelt(item,null,Math.min(count,8),null,tick);
            return true;
        }
        return false;
    }

    static boolean findFood(Player bot, AiBody body, long tick, boolean hunt) {
        var view = AiPerception.capture(bot,"FOOD",12,false);
        for (var seen : view.entities()) {
            if (Bukkit.getEntity(java.util.UUID.fromString(seen.id())) instanceof Item item && item.getPickupDelay() <= 0
                    && (item.getOwner() == null || bot.getUniqueId().equals(item.getOwner()))
                    && AiBody.nutrition(item.getItemStack()) > 0) {
                body.move(item.getLocation(), tick);
                return true;
            }
        }
        if (hunt) for (var seen : view.entities()) {
            if (List.of("COW","PIG","SHEEP","RABBIT").contains(seen.kind())
                    && Bukkit.getEntity(java.util.UUID.fromString(seen.id())) instanceof Animals animal && animal.isAdult()
                    && animal.customName() == null && !animal.isLeashed()) {
                body.hunt(animal.getUniqueId(),tick);
                return body.taskId() != null;
            }
        }
        return explore(bot,body,tick);
    }

    static Material surplus(Player bot) {
        for (Material m : List.of(Material.COBBLED_DEEPSLATE, Material.COBBLESTONE, Material.DIRT,
                Material.TUFF, Material.GRANITE, Material.DIORITE, Material.ANDESITE))
            if (AiGoalManager.count(bot,m) > 16) return m;
        return null;
    }

    static boolean registerChest(Player bot, Location at) {
        if (at == null || !(at.getBlock().getState() instanceof org.bukkit.block.Chest chest)) return false;
        chest.getPersistentDataContainer().set(new org.bukkit.NamespacedKey("mlc","ai_storage"),
                PersistentDataType.STRING,bot.getName());
        return chest.update(false,false);
    }
    static boolean owned(Player bot, Location at) {
        return at.isChunkLoaded() && at.getBlock().getState() instanceof org.bukkit.block.Chest chest
                && chest.getInventory().getSize() == 27 && bot.getName().equals(chest.getPersistentDataContainer()
                .get(new org.bukkit.NamespacedKey("mlc","ai_storage"),PersistentDataType.STRING));
    }

    static Material share(Player donor, Player recipient) {
        if (!AiBody.hasFood(recipient)) {
            for (ItemStack stack : donor.getInventory().getStorageContents())
                if (AiItemPolicy.ordinary(stack) && stack.getAmount() >= 4 && AiBody.nutrition(stack) > 0)
                    return stack.getType();
        }
        for (Material material : List.of(Material.IRON_PICKAXE, Material.STONE_PICKAXE, Material.WOODEN_PICKAXE))
            if (AiGoalManager.count(donor,material) >= 2 && AiGoalManager.tier(recipient,false) == 0) return material;
        for (Material material : List.of(Material.COBBLESTONE, Material.OAK_PLANKS, Material.COAL))
            if (AiGoalManager.count(donor,material) >= 16 && AiGoalManager.count(recipient,material) < 4)
                return material;
        return null;
    }
}
