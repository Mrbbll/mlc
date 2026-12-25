package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/**
 * Core melee PvP controller: 1.9+ attack cooldown timing, W-tap / S-tap spacing,
 * axe shield-breaking, directional strafing, shield blocking, and jump crits.
 */
final class MeleeCombatModule {

    private MeleeCombatModule() {}

    static void tick(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        Location eyeGoal = AimSteeringHelper.predictBodyPoint(target, state, 1);
        AimSteeringHelper.aimAt(bot, eyeGoal, profile.aimTurnDegPerTick());

        double distSq = bot.getLocation().distanceSquared(target.getLocation());
        double dist = Math.sqrt(distSq);
        double reachDist = AimSteeringHelper.eyeToHitboxDistance(bot, target);
        boolean visible = AimSteeringHelper.hasLineOfSight(bot.getEyeLocation(), target.getEyeLocation());

        // Raise shield defensively against active ranged draw when not mid-retreat.
        if (profile.shieldEnabled() && dist > 3.8 && target.isHandRaised()
                && bot.getInventory().getItemInOffHand().getType() == Material.SHIELD
                && !bot.isHandRaised() && !bot.hasCooldown(Material.SHIELD)) {
            bot.startUsingItem(EquipmentSlot.OFF_HAND);
            state.shieldUntilTick = tick + 12;
        } else if (bot.isHandRaised() && bot.getHandRaised() == EquipmentSlot.OFF_HAND
                && (tick >= state.shieldUntilTick || dist <= 3.3)) {
            bot.clearActiveItem();
        }

        // Flip strafe periodically or on attack exchange.
        if (tick >= state.nextStrafeFlipTick) {
            state.strafeSign = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
            state.nextStrafeFlipTick = tick + ThreadLocalRandom.current().nextInt(18, 42);
        }

        // Combo break: if taking rapid consecutive hits, step back + juke/shield to reset trade.
        if (tick < state.comboBreakUntilTick && dist < 4.5) {
            if (profile.shieldEnabled() && bot.getInventory().getItemInOffHand().getType() == Material.SHIELD
                    && !bot.isHandRaised() && !bot.hasCooldown(Material.SHIELD)) {
                bot.startUsingItem(EquipmentSlot.OFF_HAND);
                state.shieldUntilTick = tick + 10;
            }
            AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, true);
            return;
        }

        // Cobweb trap against rushing/kiting targets when carrying cobwebs.
        if (dist >= 2.2 && dist <= 4.2 && tick >= state.cobwebCooldownUntilTick
                && AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.COBWEB) >= 0) {
            var feet = target.getLocation().getBlock();
            if (feet.getType().isAir() && feet.getRelative(0, -1, 0).getType().isSolid()
                    && bot.getLocation().distanceSquared(feet.getLocation().add(0.5, 0.5, 0.5)) > 3.2) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.COBWEB);
                AimSteeringHelper.aimAt(bot, feet.getLocation().add(0.5, 0.2, 0.5), profile.aimTurnDegPerTick());
                if (CombatRuntime.place(bot, feet, Material.COBWEB)) {
                    state.cobwebCooldownUntilTick = tick + 90;
                }
            }
        }

        // W-tap & S-tap movement spacing.
        boolean inWTapPause = profile.wTapEnabled() && tick < state.wTapUntilTick;
        boolean inSTapBack = profile.sTapEnabled() && tick < state.sTapUntilTick;

        if (inSTapBack && dist < 3.1) {
            AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, false);
        } else if (dist > profile.meleeReach() - 0.25 || !visible) {
            AimSteeringHelper.steerToward(
                    session, bot, target.getLocation(), tick,
                    !inWTapPause, profile.strafeEnabled() && dist < 8.0,
                    dist < 5.0 ? 0.45 : 0.20, state.strafeSign);
        } else if (dist < 1.9) {
            AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, false);
        } else {
            // Orbit around opponent at sweet-spot reach.
            AimSteeringHelper.steerToward(
                    session, bot, target.getLocation(), tick,
                    !inWTapPause, profile.strafeEnabled(), 0.72, state.strafeSign);
        }

        // Jump Reset on Hard/Expert: brief forward jump right after taking a hit to reduce knockback.
        if (profile.sTapEnabled() && tick < state.knockbackUntilTick && session.handle.onGround()
                && tick >= state.jumpResetCooldownUntilTick && reachDist <= 4.0) {
            state.jumpResetCooldownUntilTick = tick + 25;
            Vector toward = target.getLocation().toVector().subtract(bot.getLocation().toVector()).setY(0);
            if (toward.lengthSquared() > 1e-4) toward.normalize();
            session.handle.steer(toward, true);
        }

        // Shield break if opponent blocks within reach.
        boolean targetBlocking = target.isBlocking() && profile.shieldBreakEnabled() && reachDist <= profile.meleeReach() + 0.35;
        if (targetBlocking && visible) {
            int axeSlot = AimSteeringHelper.findBestAxeSlot(bot.getInventory());
            if (axeSlot >= 0) {
                if (state.savedMeleeSlot < 0) state.savedMeleeSlot = bot.getInventory().getHeldItemSlot();
                selectWeaponSlot(bot, axeSlot);
                if (bot.getAttackCooldown() >= 0.88f) {
                    bot.swingMainHand();
                    bot.attack(target);
                    state.lastAttackTick = tick;
                    state.shieldBreakPending = false;
                    restoreMeleeSlot(bot, state);
                }
                return;
            }
        } else if (state.savedMeleeSlot >= 0) {
            restoreMeleeSlot(bot, state);
        }

        // Equip best sword for consistent melee DPS unless mace is falling.
        int swordSlot = AimSteeringHelper.findBestSwordSlot(bot.getInventory());
        if (swordSlot >= 0 && (!profile.maceEnabled() || bot.getFallDistance() < 1.5f)) {
            selectWeaponSlot(bot, swordSlot);
        }

        if (!visible || reachDist > profile.meleeReach()) {
            state.critJumpArmed = false;
            return;
        }

        // Critical hit jump initiation right before cooldown matures.
        float cooldown = bot.getAttackCooldown();
        boolean grounded = session.handle.onGround();
        if (profile.critChance() > 0.0 && grounded && cooldown >= 0.82f
                && tick >= state.jumpCritCooldownUntilTick && !bot.isInWater()
                && reachDist <= profile.meleeReach() - 0.10
                && ThreadLocalRandom.current().nextDouble() < profile.critChance()) {
            state.jumpCritCooldownUntilTick = tick + 40; // >= 2s spacing between crit jumps
            state.critJumpArmed = true;
            Vector cur = bot.getLocation().getDirection().setY(0);
            if (cur.lengthSquared() < 1e-4) cur = new Vector(0, 0, 1);
            session.handle.steer(cur.normalize().multiply(0.4), true);
            return;
        }

        // Wait until falling to land a true crit if jump-crit was just initiated and target is still in range.
        if (state.critJumpArmed && !grounded && bot.getVelocity().getY() >= -0.05 && reachDist <= profile.meleeReach() - 0.25) {
            return;
        }

        if (cooldown >= profile.attackCooldownThreshold() && tick - state.lastAttackTick >= 4) {
            boolean fallingCrit = !grounded && bot.getFallDistance() > 0.1f && bot.getVelocity().getY() < -0.05;
            if (fallingCrit) {
                // Vanilla 1.9+ requires not sprinting for a critical hit.
                bot.setSprinting(false);
            }
            state.critJumpArmed = false;
            if (bot.isHandRaised() && bot.getHandRaised() == EquipmentSlot.OFF_HAND) {
                bot.clearActiveItem();
            }
            bot.swingMainHand();
            bot.attack(target);
            state.lastAttackTick = tick;
            if (profile.wTapEnabled()) {
                bot.setSprinting(false);
                state.wTapUntilTick = tick + 2;
            }
            if (profile.sTapEnabled() && reachDist < 2.55) {
                state.sTapUntilTick = tick + 2;
            }
        }
    }

    private static void selectWeaponSlot(Player bot, int slot) {
        if (slot < 9) {
            if (bot.getInventory().getHeldItemSlot() != slot) {
                bot.getInventory().setHeldItemSlot(slot);
            }
        } else {
            int held = bot.getInventory().getHeldItemSlot();
            ItemStack cur = bot.getInventory().getItem(held);
            bot.getInventory().setItem(held, bot.getInventory().getItem(slot));
            bot.getInventory().setItem(slot, cur);
        }
    }

    private static void restoreMeleeSlot(Player bot, CombatState state) {
        if (state.savedMeleeSlot >= 0 && state.savedMeleeSlot < 9) {
            bot.getInventory().setHeldItemSlot(state.savedMeleeSlot);
        }
        state.savedMeleeSlot = -1;
    }
}
