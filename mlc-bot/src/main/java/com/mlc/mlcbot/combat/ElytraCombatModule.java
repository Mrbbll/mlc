package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

/**
 * Elytra aerial combat module:
 * equips elytra for long-range pursuit or dive setup, boosts with fireworks,
 * guards against forward terrain collisions, performs aerial mace smashes,
 * and swaps back to armor chestplate right before touchdown.
 */
final class ElytraCombatModule {

    private ElytraCombatModule() {}

    static boolean tick(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        PlayerInventory inv = bot.getInventory();
        boolean wearingElytra = isElytra(inv.getChestplate());
        int elytraSlot = wearingElytra ? -2 : AimSteeringHelper.findInventorySlot(inv, Material.ELYTRA);
        if (elytraSlot == -1 && !wearingElytra) return false;

        boolean grounded = session.handle.onGround();
        double dist = bot.getLocation().distance(target.getLocation());
        double dy = target.getLocation().getY() - bot.getLocation().getY();

        // Restore chestplate immediately upon landing (outside the takeoff jump grace window).
        if (wearingElytra && tick >= state.elytraTakeoffUntilTick
                && (grounded || (!bot.isGliding() && dist < 8.0 && dy < 2.0))) {
            restoreChestplate(inv, state);
            bot.setGliding(false);
            state.elytraActive = false;
            return false;
        }

        // Active flight steering, obstacle avoidance, firework boost, and dive smash.
        if (wearingElytra && bot.isGliding()) {
            Location predicted = AimSteeringHelper.predictBodyPoint(target, state, 3);
            double horiz = Math.hypot(predicted.getX() - bot.getLocation().getX(),
                    predicted.getZ() - bot.getLocation().getZ());

            // Pre-landing chestplate swap when close to ground and not climbing.
            if (heightAboveSolidGround(bot) <= 2.2 && bot.getVelocity().getY() < -0.15 && horiz < 4.5) {
                restoreChestplate(inv, state);
                bot.setGliding(false);
                state.elytraActive = false;
                return false;
            }

            // Obstacle guard: pull pitch up if solid block lies directly along flight path.
            Location aimPoint = predicted.clone();
            if (obstacleAhead(bot)) {
                aimPoint.add(0, 8.0, 0);
            } else if (horiz > 7.0 && bot.getLocation().getY() < target.getLocation().getY() + 6.0) {
                aimPoint.add(0, 6.0, 0);
            }
            AimSteeringHelper.aimAt(bot, aimPoint, 55.0f);

            // Firework boost when speed drops or climbing.
            if (bot.getVelocity().length() < 1.05 && tick >= state.elytraBoostUntilTick
                    && AimSteeringHelper.findInventorySlot(inv, Material.FIREWORK_ROCKET) >= 0) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.FIREWORK_ROCKET);
                if (CombatRuntime.boostElytraFirework(bot)) {
                    state.elytraBoostUntilTick = tick + 24;
                }
            }

            // Aerial Mace / Sword strike during pass-by dive.
            if (dist <= 3.8 && AimSteeringHelper.hasLineOfSight(bot.getEyeLocation(), target.getEyeLocation())) {
                if (profile.maceEnabled() && AimSteeringHelper.findInventorySlot(inv, Material.MACE) >= 0) {
                    AimSteeringHelper.selectOrSwapMaterial(bot, Material.MACE);
                } else {
                    int sword = AimSteeringHelper.findBestSwordSlot(inv);
                    if (sword >= 0 && sword < 9) inv.setHeldItemSlot(sword);
                }
                if (bot.getAttackCooldown() >= 0.75f) {
                    bot.swingMainHand();
                    bot.attack(target);
                    state.lastAttackTick = tick;
                }
            }
            return true;
        }

        // Takeoff trigger when target is far or elevated and bot has rockets.
        boolean wantsTakeoff = (dist > 18.0 || dy > 4.5)
                && AimSteeringHelper.findInventorySlot(inv, Material.FIREWORK_ROCKET) >= 0;
        if (wantsTakeoff && tick >= state.elytraBoostUntilTick) {
            if (!wearingElytra && elytraSlot >= 0) {
                equipElytra(inv, elytraSlot, state);
            }
            if (grounded) {
                Vector toward = target.getLocation().toVector().subtract(bot.getLocation().toVector()).setY(0);
                if (toward.lengthSquared() > 0.01) toward.normalize();
                AimSteeringHelper.aimAt(bot, target.getLocation().add(0, 8.0, 0), 90.0f);
                session.handle.steer(toward.multiply(0.8), true);
                state.elytraTakeoffUntilTick = tick + 6;
            } else if (!bot.isGliding() && bot.getVelocity().getY() < 0.25) {
                bot.setGliding(true);
                state.elytraActive = true;
                AimSteeringHelper.aimAt(bot, target.getLocation().add(0, 8.0, 0), 90.0f);
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.FIREWORK_ROCKET);
                if (CombatRuntime.boostElytraFirework(bot)) {
                    state.elytraBoostUntilTick = tick + 24;
                }
            }
            return true;
        }

        return false;
    }

    static void restoreChestplate(PlayerInventory inv, CombatState state) {
        if (!isElytra(inv.getChestplate())) return;
        ItemStack elytra = inv.getChestplate().clone();
        if (state.savedChestplate != null && !state.savedChestplate.getType().isAir()) {
            int savedSlot = AimSteeringHelper.findInventorySlot(inv, state.savedChestplate.getType());
            if (savedSlot >= 0) {
                ItemStack chest = inv.getItem(savedSlot).clone();
                inv.setItem(savedSlot, elytra);
                inv.setChestplate(chest);
                state.savedChestplate = null;
                return;
            }
        }
        int bestChest = AimSteeringHelper.findInventorySlot(inv,
                Material.NETHERITE_CHESTPLATE, Material.DIAMOND_CHESTPLATE,
                Material.IRON_CHESTPLATE, Material.CHAINMAIL_CHESTPLATE, Material.GOLDEN_CHESTPLATE, Material.LEATHER_CHESTPLATE);
        if (bestChest >= 0) {
            ItemStack chest = inv.getItem(bestChest).clone();
            inv.setItem(bestChest, elytra);
            inv.setChestplate(chest);
        }
        state.savedChestplate = null;
    }

    private static void equipElytra(PlayerInventory inv, int elytraSlot, CombatState state) {
        ItemStack currentChest = inv.getChestplate();
        ItemStack elytra = inv.getItem(elytraSlot);
        if (elytra == null || !isElytra(elytra)) return;
        state.savedChestplate = (currentChest != null && !currentChest.getType().isAir()) ? currentChest.clone() : null;
        inv.setItem(elytraSlot, state.savedChestplate);
        inv.setChestplate(elytra.clone());
    }

    private static boolean isElytra(ItemStack item) {
        return item != null && item.getType() == Material.ELYTRA;
    }

    private static boolean obstacleAhead(Player bot) {
        Location eye = bot.getEyeLocation();
        Vector dir = eye.getDirection();
        if (dir.lengthSquared() < 1e-4) return false;
        dir.normalize();
        for (int step = 2; step <= 6; step++) {
            Block b = eye.clone().add(dir.clone().multiply(step)).getBlock();
            if (b.getType().isSolid()) return true;
        }
        return false;
    }

    private static double heightAboveSolidGround(Player bot) {
        Location loc = bot.getLocation();
        int bx = loc.getBlockX(), bz = loc.getBlockZ();
        int startY = loc.getBlockY();
        int minY = Math.max(loc.getWorld().getMinHeight(), startY - 12);
        for (int y = startY; y >= minY; y--) {
            if (loc.getWorld().getBlockAt(bx, y, bz).getType().isSolid()) {
                return loc.getY() - (y + 1.0);
            }
        }
        return 12.0;
    }
}
