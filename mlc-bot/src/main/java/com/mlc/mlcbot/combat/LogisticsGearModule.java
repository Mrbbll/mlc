package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import com.mlc.mlcbot.management.pvp.TotemInventory;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.util.Vector;

/**
 * Combat logistics & gear durability module:
 * dynamic best/spare armor swapping, Mending XP bottle armor repair,
 * shulker box mid-fight restock, and enemy shulker box raiding.
 */
final class LogisticsGearModule {

    private LogisticsGearModule() {}

    static boolean tick(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        PlayerInventory inv = bot.getInventory();
        double distSq = bot.getLocation().distanceSquared(target.getLocation());

        // 1. Periodic dynamic armor upgrade / broken-armor swap (respecting active elytra).
        if (tick % 15 == 0) {
            equipBetterOrFresherArmor(inv, state.elytraActive);
        }

        // 2. Break back our own placed shulker box once restock is done.
        if (state.placedShulkerBlock != null && tick >= state.shulkerCooldownUntilTick) {
            Block shulker = state.placedShulkerBlock;
            state.placedShulkerBlock = null;
            if (shulker.getWorld().equals(bot.getWorld())
                    && Tag.SHULKER_BOXES.isTagged(shulker.getType())
                    && shulker.getLocation().distanceSquared(bot.getLocation()) <= 20.25) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.NETHERITE_PICKAXE, Material.DIAMOND_PICKAXE);
                CombatRuntime.breakBlock(bot, shulker);
            }
        }

        // 3. Mending armor repair via Experience Bottles when safe or retreating.
        if (distSq > 30.0 && tick >= state.mendingCooldownUntilTick
                && needsMendingRepair(inv)
                && AimSteeringHelper.findInventorySlot(inv, Material.EXPERIENCE_BOTTLE) >= 0) {
            AimSteeringHelper.selectOrSwapMaterial(bot, Material.EXPERIENCE_BOTTLE);
            bot.setRotation(bot.getLocation().getYaw(), 86.0f);
            if (CombatRuntime.launchExpBottle(bot, new Vector(0, -0.75, 0)) != null) {
                state.mendingCooldownUntilTick = tick + 4;
                AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, false);
                return true;
            }
        }

        // 4. Raid any nearby enemy-placed shulker box within reach.
        if (tick % 10 == 0 && distSq > 16.0) {
            Block nearbyShulker = findNearbyShulker(bot, 4);
            if (nearbyShulker != null && !nearbyShulker.equals(state.placedShulkerBlock)) {
                if (lootShulker(inv, nearbyShulker)) {
                    return true;
                }
            }
        }

        // 5. Shulker Box restock when critical supplies run dry and enemy is at safe distance.
        if (distSq > 42.0 && tick >= state.shulkerCooldownUntilTick && state.placedShulkerBlock == null
                && needsSupplyRestock(inv, profile)) {
            int shulkerSlot = findShulkerInInventory(inv);
            if (shulkerSlot >= 0) {
                Block spot = findSafeShulkerSpot(bot);
                ItemStack shulkerItem = inv.getItem(shulkerSlot);
                if (spot != null && shulkerItem != null) {
                    AimSteeringHelper.aimAt(bot, spot.getLocation().add(0.5, 0.5, 0.5), 90.0f);
                    if (CombatRuntime.place(bot, spot, shulkerItem.getType())) {
                        lootShulker(inv, spot);
                        state.placedShulkerBlock = spot;
                        state.shulkerCooldownUntilTick = tick + 15;
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private static void equipBetterOrFresherArmor(PlayerInventory inv, boolean keepElytra) {
        checkArmorSlot(inv, EquipmentSlot.HEAD);
        if (!keepElytra && (inv.getChestplate() == null || inv.getChestplate().getType() != Material.ELYTRA)) {
            checkArmorSlot(inv, EquipmentSlot.CHEST);
        }
        checkArmorSlot(inv, EquipmentSlot.LEGS);
        checkArmorSlot(inv, EquipmentSlot.FEET);
    }

    private static void checkArmorSlot(PlayerInventory inv, EquipmentSlot slot) {
        ItemStack worn = inv.getItem(slot);
        int wornScore = armorEffectiveScore(worn, slot);
        int bestIdx = -1;
        int bestScore = wornScore;
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            int score = armorEffectiveScore(contents[i], slot);
            if (score > bestScore + 5) {
                bestScore = score;
                bestIdx = i;
            }
        }
        if (bestIdx >= 0) {
            ItemStack better = contents[bestIdx].clone();
            inv.setItem(bestIdx, worn == null || worn.getType().isAir() ? null : worn.clone());
            inv.setItem(slot, better);
        }
    }

    private static int armorEffectiveScore(ItemStack item, EquipmentSlot slot) {
        if (item == null || item.getType().isAir()) return 0;
        String name = item.getType().name();
        String suffix = switch (slot) {
            case HEAD -> "_HELMET";
            case CHEST -> "_CHESTPLATE";
            case LEGS -> "_LEGGINGS";
            case FEET -> "_BOOTS";
            default -> "";
        };
        if (suffix.isEmpty() || !name.endsWith(suffix)) return 0;
        int base = name.startsWith("NETHERITE_") ? 100
                : name.startsWith("DIAMOND_") ? 85
                : name.startsWith("IRON_") ? 60
                : name.startsWith("CHAINMAIL_") ? 50
                : name.startsWith("GOLDEN_") ? 40 : 25;
        base += item.getEnchantmentLevel(Enchantment.PROTECTION) * 6;
        base += item.getEnchantmentLevel(Enchantment.BLAST_PROTECTION) * 5;
        double ratio = durabilityRatio(item);
        if (ratio < 0.20) base -= 45; // Strongly prefer swapping near-broken armor!
        return base;
    }

    private static boolean needsMendingRepair(PlayerInventory inv) {
        for (ItemStack piece : inv.getArmorContents()) {
            if (piece == null || piece.getType().isAir()) continue;
            if (piece.getItemMeta() != null && piece.getItemMeta().isUnbreakable()) continue;
            if (piece.getEnchantmentLevel(Enchantment.MENDING) > 0 && durabilityRatio(piece) < 0.35) {
                return true;
            }
        }
        return false;
    }

    private static double durabilityRatio(ItemStack item) {
        if (item == null || item.getType().getMaxDurability() <= 0) return 1.0;
        if (item.getItemMeta() instanceof Damageable dmg) {
            if (item.getItemMeta().isUnbreakable()) return 1.0;
            int max = item.getType().getMaxDurability();
            return Math.max(0.0, (double) (max - dmg.getDamage()) / max);
        }
        return 1.0;
    }

    private static boolean needsSupplyRestock(PlayerInventory inv, CombatProfile profile) {
        if (TotemInventory.count(inv) <= 1) return true;
        if (countMaterial(inv, Material.GOLDEN_APPLE) <= 2) return true;
        if (profile.crystalEnabled() && countMaterial(inv, Material.END_CRYSTAL) <= 4) return true;
        return false;
    }

    private static int countMaterial(PlayerInventory inv, Material mat) {
        int total = 0;
        for (ItemStack item : inv.getStorageContents()) {
            if (item != null && item.getType() == mat) total += item.getAmount();
        }
        return total;
    }

    private static int findShulkerInInventory(PlayerInventory inv) {
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] != null && Tag.SHULKER_BOXES.isTagged(contents[i].getType())) return i;
        }
        return -1;
    }

    private static Block findNearbyShulker(Player bot, int radius) {
        Location origin = bot.getLocation();
        int ox = origin.getBlockX(), oy = origin.getBlockY(), oz = origin.getBlockZ();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Block b = origin.getWorld().getBlockAt(ox + dx, oy + dy, oz + dz);
                    if (Tag.SHULKER_BOXES.isTagged(b.getType())) return b;
                }
            }
        }
        return null;
    }

    private static Block findSafeShulkerSpot(Player bot) {
        Block origin = bot.getLocation().getBlock();
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block b = origin.getRelative(face);
            if (b.getType().isAir() && b.getRelative(BlockFace.DOWN).getType().isSolid()
                    && b.getRelative(BlockFace.UP).getType().isAir()) {
                return b;
            }
        }
        return null;
    }

    private static boolean lootShulker(PlayerInventory botInv, Block shulkerBlock) {
        if (!(shulkerBlock.getState(false) instanceof ShulkerBox box)) return false;
        Inventory boxInv = box.getInventory();
        boolean tookAny = false;
        for (int i = 0; i < boxInv.getSize(); i++) {
            ItemStack item = boxInv.getItem(i);
            if (item == null || item.getType().isAir()) continue;
            Material m = item.getType();
            if (m == Material.TOTEM_OF_UNDYING || m == Material.GOLDEN_APPLE || m == Material.ENCHANTED_GOLDEN_APPLE
                    || m == Material.END_CRYSTAL || m == Material.OBSIDIAN || m == Material.ENDER_PEARL
                    || m == Material.EXPERIENCE_BOTTLE || m == Material.SPLASH_POTION || m == Material.WIND_CHARGE
                    || m == Material.RESPAWN_ANCHOR || m == Material.GLOWSTONE) {
                var overflow = botInv.addItem(item.clone());
                if (overflow.isEmpty()) {
                    boxInv.setItem(i, null);
                    tookAny = true;
                } else {
                    ItemStack left = overflow.values().iterator().next();
                    if (left.getAmount() < item.getAmount()) {
                        boxInv.setItem(i, left);
                        tookAny = true;
                    }
                }
            }
        }
        return tookAny;
    }
}
