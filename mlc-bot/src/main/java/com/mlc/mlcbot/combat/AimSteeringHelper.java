package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

/** Shared rotation smoothing, lead prediction, autonomous locomotion steering, and hotbar helpers. */
final class AimSteeringHelper {

    private AimSteeringHelper() {}

    static void aimAt(Player bot, Location targetPoint, float maxTurnDeg) {
        if (targetPoint == null || !targetPoint.getWorld().equals(bot.getWorld())) return;
        Location eye = bot.getEyeLocation();
        Vector delta = targetPoint.toVector().subtract(eye.toVector());
        if (delta.lengthSquared() < 1e-6) return;

        float desiredYaw = (float) Math.toDegrees(Math.atan2(-delta.getX(), delta.getZ()));
        double horiz = Math.hypot(delta.getX(), delta.getZ());
        float desiredPitch = (float) -Math.toDegrees(Math.atan2(delta.getY(), Math.max(1e-5, horiz)));
        desiredPitch = Math.max(-89.0f, Math.min(89.0f, desiredPitch));

        float curYaw = eye.getYaw();
        float curPitch = eye.getPitch();
        float yawDiff = wrapDegrees(desiredYaw - curYaw);
        float pitchDiff = desiredPitch - curPitch;

        float newYaw = curYaw + clamp(yawDiff, -maxTurnDeg, maxTurnDeg);
        float newPitch = Math.max(-89.0f, Math.min(89.0f, curPitch + clamp(pitchDiff, -maxTurnDeg, maxTurnDeg)));
        bot.setRotation(newYaw, newPitch);
    }

    static Location predictBodyPoint(LivingEntity target, CombatState state, int ticksAhead) {
        Location base = target.getLocation().add(0, target.getHeight() * 0.55, 0);
        if (ticksAhead <= 0 || state.targetVelocity.lengthSquared() < 1e-4) return base;
        return base.add(state.targetVelocity.clone().multiply(ticksAhead));
    }

    static void steerToward(
            BotSession session,
            Player bot,
            Location goal,
            long tick,
            boolean sprint,
            boolean allowStrafe,
            double strafeWeight,
            int strafeSign) {
        if (goal == null || !goal.getWorld().equals(bot.getWorld())) {
            session.handle.steer(new Vector(), false);
            bot.setSprinting(false);
            return;
        }
        Location at = bot.getLocation();
        Vector toGoal = goal.toVector().subtract(at.toVector());
        double horizDistSq = toGoal.getX() * toGoal.getX() + toGoal.getZ() * toGoal.getZ();

        Vector dir;
        boolean navJump = false;
        if (horizDistSq > 49.0 || !hasDirectClearance(bot, goal)) {
            dir = session.navigator.direction(at, goal, tick);
            navJump = session.navigator.shouldJump(at);
            if (dir.lengthSquared() < 1e-4 && horizDistSq > 1.0) {
                dir = toGoal.clone().setY(0).normalize();
            }
        } else {
            dir = horizDistSq > 0.04 ? toGoal.clone().setY(0).normalize() : new Vector();
        }

        if (allowStrafe && dir.lengthSquared() > 0.01 && strafeWeight > 0.0) {
            Vector side = new Vector(-dir.getZ() * strafeSign, 0, dir.getX() * strafeSign);
            dir = dir.multiply(1.0 - Math.min(0.65, strafeWeight * 0.5))
                    .add(side.multiply(strafeWeight))
                    .normalize();
        }

        // Apply multi-bot spread repulsion so multiple bots fan out instead of clumping.
        Vector spread = TerrainMobilityModule.multiBotSpreadForce(bot);
        if (spread.lengthSquared() > 0.001) {
            dir = dir.add(spread.multiply(0.55));
            if (dir.lengthSquared() > 0.001) dir.normalize();
        }

        boolean inWater = bot.isInWater();
        boolean stepJump = shouldStepJump(session, bot, dir) || navJump || (inWater && !bot.getEyeLocation().getBlock().getType().isSolid());
        boolean canSprint = sprint && bot.getFoodLevel() > 6 && !bot.isHandRaised() && !bot.isSneaking()
                && dir.lengthSquared() > 0.01;
        bot.setSprinting(canSprint);
        session.handle.steer(dir, stepJump);
    }

    static void steerRetreat(
            BotSession session,
            Player bot,
            Player threat,
            int strafeSign,
            boolean allowJump) {
        Location at = bot.getLocation();
        Vector away = at.toVector().subtract(threat.getLocation().toVector()).setY(0);
        if (away.lengthSquared() < 1e-4) away = new Vector(1, 0, 0);
        away.normalize();
        Vector strafe = new Vector(-away.getZ() * strafeSign, 0, away.getX() * strafeSign).multiply(0.35);
        Vector move = away.add(strafe).normalize();
        boolean jump = allowJump && (shouldStepJump(session, bot, move) || bot.isInWater());
        bot.setSprinting(!bot.isHandRaised() && bot.getFoodLevel() > 6);
        session.handle.steer(move, jump);
    }

    static boolean selectOrSwapMaterial(Player bot, Material... preferred) {
        PlayerInventory inv = bot.getInventory();
        for (Material mat : preferred) {
            ItemStack main = inv.getItemInMainHand();
            if (main != null && main.getType() == mat) return true;
        }
        int slot = findInventorySlot(inv, preferred);
        if (slot < 0) return false;
        if (slot < 9) {
            inv.setHeldItemSlot(slot);
            return true;
        }
        int held = inv.getHeldItemSlot();
        ItemStack previous = inv.getItem(held);
        inv.setItem(held, inv.getItem(slot));
        inv.setItem(slot, previous);
        return true;
    }

    static int findInventorySlot(PlayerInventory inv, Material... materials) {
        ItemStack[] contents = inv.getStorageContents();
        for (Material mat : materials) {
            for (int i = 0; i < contents.length; i++) {
                ItemStack stack = contents[i];
                if (stack != null && stack.getType() == mat && stack.getAmount() > 0) return i;
            }
        }
        return -1;
    }

    static int findBestSwordSlot(PlayerInventory inv) {
        return findInventorySlot(inv,
                Material.NETHERITE_SWORD, Material.DIAMOND_SWORD,
                Material.IRON_SWORD, Material.STONE_SWORD, Material.WOODEN_SWORD, Material.GOLDEN_SWORD);
    }

    static int findBestAxeSlot(PlayerInventory inv) {
        return findInventorySlot(inv,
                Material.NETHERITE_AXE, Material.DIAMOND_AXE,
                Material.IRON_AXE, Material.STONE_AXE, Material.WOODEN_AXE, Material.GOLDEN_AXE);
    }

    private static boolean hasDirectClearance(Player bot, Location goal) {
        if (Math.abs(goal.getY() - bot.getLocation().getY()) > 2.2) return false;
        Vector dir = goal.toVector().subtract(bot.getLocation().toVector()).setY(0);
        if (dir.lengthSquared() < 0.25) return true;
        dir.normalize();
        Location front = bot.getLocation().add(dir.multiply(1.0));
        Block head = front.getBlock().getRelative(0, 1, 0);
        return head.isPassable();
    }

    private static boolean shouldStepJump(BotSession session, Player bot, Vector dir) {
        if (!session.handle.onGround() || dir.lengthSquared() < 0.01) return false;
        Location front = bot.getLocation().add(dir.clone().setY(0).normalize().multiply(0.85));
        Block feet = front.getBlock();
        Block head = feet.getRelative(0, 1, 0);
        Block above = feet.getRelative(0, 2, 0);
        return !feet.isPassable() && head.isPassable() && above.isPassable();
    }

    /** Computes true vanilla reach distance from bot's eye to the nearest point on target's bounding box. */
    static double eyeToHitboxDistance(Player bot, Player target) {
        Location eye = bot.getEyeLocation();
        var box = target.getBoundingBox();
        double cx = Math.max(box.getMinX(), Math.min(eye.getX(), box.getMaxX()));
        double cy = Math.max(box.getMinY(), Math.min(eye.getY(), box.getMaxY()));
        double cz = Math.max(box.getMinZ(), Math.min(eye.getZ(), box.getMaxZ()));
        double dx = eye.getX() - cx;
        double dy = eye.getY() - cy;
        double dz = eye.getZ() - cz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    static boolean hasLineOfSight(Location from, Location to) {
        if (from == null || to == null || !from.getWorld().equals(to.getWorld())) return false;
        if (!from.getWorld().isChunkLoaded(to.getBlockX() >> 4, to.getBlockZ() >> 4)) return false;
        Vector delta = to.toVector().subtract(from.toVector());
        double dist = delta.length();
        if (dist < 0.05) return true;
        return from.getWorld().rayTraceBlocks(from, delta.multiply(1.0 / dist), dist,
                FluidCollisionMode.NEVER, true) == null;
    }

    private static float wrapDegrees(float deg) {
        float wrapped = deg % 360.0f;
        if (wrapped >= 180.0f) wrapped -= 360.0f;
        if (wrapped < -180.0f) wrapped += 360.0f;
        return wrapped;
    }

    private static float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }
}
