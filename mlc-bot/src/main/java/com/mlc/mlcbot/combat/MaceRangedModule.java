package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;
import org.bukkit.util.Vector;

/**
 * Mace smash / Wind Charge vertical burst, Ender Pearl chase & escape,
 * and long-range bow fallback controller.
 */
final class MaceRangedModule {

    private MaceRangedModule() {}

    static boolean tick(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        double dist = bot.getLocation().distance(target.getLocation());
        double hp = bot.getHealth();
        boolean visible = AimSteeringHelper.hasLineOfSight(bot.getEyeLocation(), target.getEyeLocation());

        // 0. Incoming arrow/trident perpendicular dodge.
        if (profile.strafeEnabled() && tryDodgeIncomingProjectile(session, bot)) {
            return true;
        }

        // 0b. Enemy Pearl Catch: race/pearl to the predicted landing point of an opponent's thrown pearl.
        if (state.enemyPearlLanding != null && tick < state.enemyPearlCatchUntilTick
                && state.enemyPearlLanding.getWorld().equals(bot.getWorld())) {
            double catchDist = bot.getLocation().distance(state.enemyPearlLanding);
            if (catchDist > 10.0 && catchDist <= 38.0 && profile.pearlEnabled()
                    && tick >= state.pearlCooldownUntilTick
                    && AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.ENDER_PEARL) >= 0) {
                Vector shot = state.enemyPearlLanding.toVector().subtract(bot.getEyeLocation().toVector());
                double horiz = Math.hypot(shot.getX(), shot.getZ());
                shot.setY(shot.getY() + horiz * 0.24);
                AimSteeringHelper.aimAt(bot, state.enemyPearlLanding, 90.0f);
                if (CombatRuntime.launchPearl(bot, shot.normalize().multiply(1.5)) != null) {
                    state.pearlCooldownUntilTick = tick + profile.pearlCooldownTicks();
                    state.enemyPearlLanding = null;
                    return true;
                }
            } else if (catchDist > 2.5) {
                AimSteeringHelper.aimAt(bot, state.enemyPearlLanding, profile.aimTurnDegPerTick());
                AimSteeringHelper.steerToward(session, bot, state.enemyPearlLanding, tick, true, false, 0.0, 1);
                return true;
            } else {
                state.enemyPearlLanding = null;
            }
        }

        // 1. Urgent Ender Pearl escape when critically low HP.
        if (profile.pearlEnabled() && hp <= profile.pearlEscapeHp() && dist < 8.0
                && tick >= state.pearlCooldownUntilTick) {
            Vector away = bot.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
            if (away.lengthSquared() < 1e-4) away = new Vector(1, 0, 0);
            away.normalize().multiply(1.25).add(new Vector(0, 0.52, 0));
            if (CombatRuntime.launchPearl(bot, away) != null) {
                state.pearlCooldownUntilTick = tick + Math.max(80, profile.pearlCooldownTicks());
                return true;
            }
        }

        // 2. Mace aerial smash strike when falling near target (or holding mace during wind-charge/wind-burst launch).
        if (profile.maceEnabled() && AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.MACE) >= 0) {
            boolean airborne = !session.handle.onGround();
            if (airborne && (bot.getFallDistance() >= 1.2f || tick < state.maceLaunchUntilTick || state.stunSlamFollowUp)) {
                AimSteeringHelper.aimAt(bot, AimSteeringHelper.predictBodyPoint(target, state, 1), 90.0f);
                AimSteeringHelper.steerToward(session, bot, target.getLocation(), tick, true, false, 0.0, 1);
                double hitDist = AimSteeringHelper.eyeToHitboxDistance(bot, target);
                boolean readyToSmash = bot.getFallDistance() >= 1.5f && bot.getVelocity().getY() < -0.10
                        && hitDist <= 3.6 && visible;
                if (readyToSmash) {
                    bot.setSprinting(false);
                    // Stun Slam: if opponent blocks with a shield, crack shield with axe first, then smash NEXT tick!
                    int axeSlot = AimSteeringHelper.findBestAxeSlot(bot.getInventory());
                    if (!state.stunSlamFollowUp && target.isBlocking() && axeSlot >= 0 && tick >= state.stunSlamUntilTick) {
                        selectSlotOrSwap(bot, axeSlot);
                        bot.swingMainHand();
                        bot.attack(target);
                        state.stunSlamFollowUp = true;
                        state.stunSlamUntilTick = tick + 8;
                        state.lastAttackTick = tick;
                        return true;
                    }
                    // Mace smash damage scales from fallDistance (not full 1.9 attack charge), so Stun Slam fires immediately.
                    if (state.stunSlamFollowUp || bot.getAttackCooldown() >= 0.7f) {
                        selectBestMace(bot, bot.getFallDistance());
                        bot.swingMainHand();
                        bot.attack(target);
                        state.lastAttackTick = tick;
                        state.stunSlamFollowUp = false;
                        // Keep aerial tracking active if Wind Burst bounces us back upward.
                        ItemStack hand = bot.getInventory().getItemInMainHand();
                        boolean hasWindBurst = hand != null && hand.getEnchantmentLevel(Enchantment.WIND_BURST) > 0;
                        state.maceLaunchUntilTick = hasWindBurst ? tick + 24 : 0;
                        state.maceCooldownUntilTick = tick + profile.maceCooldownTicks();
                    }
                } else {
                    selectBestMace(bot, bot.getFallDistance());
                }
                return true;
            }
            if (!airborne) {
                state.stunSlamFollowUp = false;
            }

            // Riptide Trident aerial launch in water or rain straight into Mace smash.
            if (tick >= state.riptideCooldownUntilTick
                    && (bot.isInWater() || bot.getWorld().hasStorm())
                    && hasRiptideTrident(bot)) {
                Vector launch = target.getLocation().toVector().subtract(bot.getLocation().toVector()).setY(0);
                if (launch.lengthSquared() > 0.01) launch.normalize();
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.TRIDENT);
                bot.setVelocity(launch.multiply(1.4).add(new Vector(0, 1.35, 0)));
                state.maceLaunchUntilTick = tick + 30;
                state.riptideCooldownUntilTick = tick + 45;
                return true;
            }

            // Launch upward/forward using Wind Charge when in sweet-spot mid-range.
            if (!airborne && dist >= 2.5 && dist <= 10.5 && tick >= state.maceCooldownUntilTick
                    && AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.WIND_CHARGE) >= 0) {
                Vector toTarget = target.getLocation().toVector().subtract(bot.getLocation().toVector()).setY(0);
                if (toTarget.lengthSquared() > 0.01) toTarget.normalize();
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.WIND_CHARGE);
                bot.setRotation((float) Math.toDegrees(Math.atan2(-toTarget.getX(), toTarget.getZ())), 82.0f);
                session.handle.steer(toTarget.clone().multiply(0.55), true);
                Vector downShot = new Vector(toTarget.getX() * -0.18, -0.92, toTarget.getZ() * -0.18).normalize().multiply(1.45);
                if (CombatRuntime.launchWindCharge(bot, downShot) != null) {
                    state.maceLaunchUntilTick = tick + 24;
                    state.maceCooldownUntilTick = tick + profile.maceCooldownTicks();
                    return true;
                }
            }
        }

        // 3. Ender Pearl gap closer when target runs away.
        if (profile.pearlEnabled() && dist >= profile.pearlChaseDistance() && dist <= 40.0
                && visible && tick >= state.pearlCooldownUntilTick) {
            Location predicted = AimSteeringHelper.predictBodyPoint(target, state, 6);
            Vector shot = predicted.toVector().subtract(bot.getEyeLocation().toVector());
            double horiz = Math.hypot(shot.getX(), shot.getZ());
            shot.setY(shot.getY() + horiz * 0.22);
            if (shot.lengthSquared() > 0.01) {
                AimSteeringHelper.aimAt(bot, predicted, profile.aimTurnDegPerTick());
                if (CombatRuntime.launchPearl(bot, shot.normalize().multiply(1.5)) != null) {
                    state.pearlCooldownUntilTick = tick + profile.pearlCooldownTicks();
                    return true;
                }
            }
        }

        // 4. Long-range Crossbow (with Tipped Slow-Falling & Multishot) / Bow shot.
        int arrowSlot = AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.TIPPED_ARROW, Material.ARROW, Material.SPECTRAL_ARROW);
        int crossbowSlot = AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.CROSSBOW);
        int bowSlot = AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.BOW);
        boolean hasCrossbow = crossbowSlot >= 0;
        boolean hasBow = bowSlot >= 0;
        if (profile.rangedEnabled() && dist >= 9.0 && dist <= 32.0 && visible
                && tick >= state.rangedCooldownUntilTick
                && (hasCrossbow || hasBow) && arrowSlot >= 0) {
            Location lead = AimSteeringHelper.predictBodyPoint(target, state, (int) Math.min(10, dist / 3.0));
            Vector arc = lead.toVector().subtract(bot.getEyeLocation().toVector());
            double horiz = Math.hypot(arc.getX(), arc.getZ());
            arc.setY(arc.getY() + horiz * (hasCrossbow ? 0.10 : 0.14));
            AimSteeringHelper.aimAt(bot, lead, profile.aimTurnDegPerTick());
            AimSteeringHelper.selectOrSwapMaterial(bot, hasCrossbow ? Material.CROSSBOW : Material.BOW);

            ItemStack weapon = bot.getInventory().getItemInMainHand();
            ItemStack arrows = bot.getInventory().getItem(arrowSlot);
            if (arrows == null || arrows.getAmount() <= 0) return false;
            PotionType tippedType = null;
            if (arrows.getType() == Material.TIPPED_ARROW && arrows.getItemMeta() instanceof PotionMeta pm) {
                tippedType = pm.getBasePotionType();
            }
            boolean infiniteBow = !hasCrossbow && weapon != null && weapon.getEnchantmentLevel(Enchantment.INFINITY) > 0
                    && arrows.getType() == Material.ARROW;
            if (!infiniteBow) {
                if (arrows.getAmount() == 1) bot.getInventory().setItem(arrowSlot, null);
                else arrows.setAmount(arrows.getAmount() - 1);
            }

            Vector baseVel = arc.normalize().multiply(hasCrossbow ? 2.8 : 2.4);
            boolean multishot = hasCrossbow && weapon != null && weapon.getEnchantmentLevel(Enchantment.MULTISHOT) > 0;
            if (multishot) {
                double spread = Math.toRadians(10.0);
                spawnConfiguredArrow(bot, baseVel, tippedType);
                spawnConfiguredArrow(bot, baseVel.clone().rotateAroundY(spread), tippedType);
                spawnConfiguredArrow(bot, baseVel.clone().rotateAroundY(-spread), tippedType);
            } else {
                spawnConfiguredArrow(bot, baseVel, tippedType);
            }
            state.rangedCooldownUntilTick = tick + (hasCrossbow ? 22 : 28);
            return true;
        }

        return false;
    }

    private static void spawnConfiguredArrow(Player bot, Vector velocity, PotionType tippedType) {
        Arrow arrow = bot.launchProjectile(Arrow.class, velocity);
        if (arrow != null && tippedType != null) {
            arrow.setBasePotionType(tippedType);
        }
    }

    /** Chooses Density Mace for high falls (>= 3.5 blocks) and Breach Mace for low/armor-pierce hits. */
    private static void selectBestMace(Player bot, double fallDistance) {
        PlayerInventory inv = bot.getInventory();
        ItemStack[] contents = inv.getStorageContents();
        int bestSlot = -1;
        int bestScore = -1;
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() != Material.MACE) continue;
            int density = item.getEnchantmentLevel(Enchantment.DENSITY);
            int breach = item.getEnchantmentLevel(Enchantment.BREACH);
            int score = fallDistance >= 3.5 ? (density * 10 + breach) : (breach * 10 + density);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        if (bestSlot >= 0) selectSlotOrSwap(bot, bestSlot);
    }

    private static void selectSlotOrSwap(Player bot, int slot) {
        PlayerInventory inv = bot.getInventory();
        if (slot < 9) {
            if (inv.getHeldItemSlot() != slot) inv.setHeldItemSlot(slot);
        } else {
            int held = inv.getHeldItemSlot();
            ItemStack cur = inv.getItem(held);
            inv.setItem(held, inv.getItem(slot));
            inv.setItem(slot, cur);
        }
    }

    private static boolean hasRiptideTrident(Player bot) {
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (item != null && item.getType() == Material.TRIDENT
                    && item.getEnchantmentLevel(Enchantment.RIPTIDE) > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean tryDodgeIncomingProjectile(BotSession session, Player bot) {
        Location eye = bot.getEyeLocation();
        for (Entity entity : bot.getWorld().getNearbyEntities(eye, 9.0, 5.0, 9.0)) {
            if (!(entity instanceof AbstractArrow proj) || proj.isInBlock() || !proj.isValid()) continue;
            if (bot.equals(proj.getShooter())) continue;
            Vector vel = proj.getVelocity();
            if (vel.lengthSquared() < 0.25) continue;
            Vector toBot = eye.toVector().subtract(proj.getLocation().toVector());
            if (vel.clone().normalize().dot(toBot.clone().normalize()) > 0.85) {
                Vector dodge = new Vector(-vel.getZ(), 0, vel.getX());
                if (dodge.lengthSquared() < 1e-4) dodge = new Vector(1, 0, 0);
                session.handle.steer(dodge.normalize(), false);
                return true;
            }
        }
        return false;
    }
}
