package com.mlc.mlcbot.combat;

import org.bukkit.Location;
import org.bukkit.util.Vector;

/** Mutable per-bot combat timers, movement cadence, and target kinematics tracking. */
final class CombatState {
    long lastHitTakenMs;
    long lastHitByPlayerMs;
    long lastAttackTick;
    long wTapUntilTick;
    long sTapUntilTick;
    long shieldUntilTick;
    long retreatUntilTick;
    long healCooldownUntilTick;
    long potionCooldownUntilTick;
    long buffCheckUntilTick;
    long pearlCooldownUntilTick;
    long crystalCooldownUntilTick;
    long anchorCooldownUntilTick;
    long maceCooldownUntilTick;
    long rangedCooldownUntilTick;
    long escapeCooldownUntilTick;
    long nextStrafeFlipTick;
    long jumpCritCooldownUntilTick;
    long knockbackUntilTick;
    long maceLaunchUntilTick;
    long cobwebCooldownUntilTick;
    long mlgCooldownUntilTick;
    long comboBreakUntilTick;
    long elytraBoostUntilTick;
    long elytraTakeoffUntilTick;
    long waterPickupAtTick;
    long blockClutchCooldownUntilTick;
    long chorusCooldownUntilTick;
    long mendingCooldownUntilTick;
    long shulkerCooldownUntilTick;
    long cartCooldownUntilTick;
    long riptideCooldownUntilTick;
    long stunSlamUntilTick;
    long enemyPearlCatchUntilTick;
    long jumpResetCooldownUntilTick;
    int explosiveDryTicks;
    int consecutiveHitsTaken;
    boolean elytraActive;
    boolean stunSlamFollowUp;

    org.bukkit.block.Block placedWaterBlock;
    org.bukkit.block.Block placedShulkerBlock;
    Location enemyPearlLanding;
    org.bukkit.inventory.ItemStack savedChestplate;

    int strafeSign = 1;
    int savedMeleeSlot = -1;
    boolean shieldBreakPending;
    boolean critJumpArmed;
    double damageWindowScore;

    Location lastTargetPos;
    Vector targetVelocity = new Vector();

    void updateTargetKinematics(Location targetLoc) {
        if (targetLoc == null) return;
        if (lastTargetPos != null && lastTargetPos.getWorld().equals(targetLoc.getWorld())) {
            Vector delta = targetLoc.toVector().subtract(lastTargetPos.toVector());
            // Clamp spikes across teleports/pearls.
            if (delta.lengthSquared() <= 9.0) {
                targetVelocity.multiply(0.5).add(delta.multiply(0.5));
            } else {
                targetVelocity.zero();
            }
        } else {
            targetVelocity.zero();
        }
        lastTargetPos = targetLoc.clone();
    }

    void onHit(double damage, boolean byPlayer, long nowMs, long currentTick) {
        if (nowMs - lastHitTakenMs <= 1100) consecutiveHitsTaken++;
        else consecutiveHitsTaken = 1;
        lastHitTakenMs = nowMs;
        if (byPlayer) lastHitByPlayerMs = nowMs;
        knockbackUntilTick = currentTick + 5;
        if (consecutiveHitsTaken >= 2) {
            comboBreakUntilTick = currentTick + 10;
            strafeSign = -strafeSign;
        }
        damageWindowScore = Math.min(40.0, damageWindowScore + damage);
    }

    void onKnockback(long currentTick) {
        knockbackUntilTick = currentTick + 6;
    }

    void resetTransient() {
        wTapUntilTick = 0;
        sTapUntilTick = 0;
        shieldUntilTick = 0;
        retreatUntilTick = 0;
        knockbackUntilTick = 0;
        maceLaunchUntilTick = 0;
        comboBreakUntilTick = 0;
        stunSlamUntilTick = 0;
        stunSlamFollowUp = false;
        elytraTakeoffUntilTick = 0;
        enemyPearlCatchUntilTick = 0;
        enemyPearlLanding = null;
        explosiveDryTicks = 0;
        consecutiveHitsTaken = 0;
        critJumpArmed = false;
        shieldBreakPending = false;
        savedMeleeSlot = -1;
        lastTargetPos = null;
        targetVelocity.zero();
    }
}
