package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.BotIdentity;
import com.mlc.mlcbot.management.pvp.BotSession;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

/**
 * Terrain survival & tactical mobility module:
 * water bucket auto-pickup (MLG / fire extinguish / cobweb flush),
 * block clutch over cliffs, jump-place climbing & scaffold bridging,
 * chorus fruit trap escape, and multi-bot spread-out flanking.
 */
final class TerrainMobilityModule {

    private static final Material[] CLUTCH_BLOCKS = {
            Material.COBBLESTONE, Material.OBSIDIAN, Material.NETHERRACK,
            Material.OAK_PLANKS, Material.DIRT, Material.STONE, Material.DEEPSLATE
    };

    private TerrainMobilityModule() {}

    static boolean tick(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        PlayerInventory inv = bot.getInventory();

        // 1. Reclaim previously placed water bucket so bot doesn't trap itself in flowing water.
        if (state.placedWaterBlock != null && tick >= state.waterPickupAtTick) {
            Block water = state.placedWaterBlock;
            state.placedWaterBlock = null;
            if (water.getWorld().equals(bot.getWorld())
                    && water.getLocation().distanceSquared(bot.getLocation()) <= 25.0
                    && water.getType() == Material.WATER) {
                AimSteeringHelper.aimAt(bot, water.getLocation().add(0.5, 0.2, 0.5), 90.0f);
                CombatRuntime.pickupWater(bot, water);
            }
        }

        // 2. Water Bucket MLG clutch when falling fast (excluding intentional Mace dives).
        boolean grounded = session.handle.onGround();
        if (!grounded && bot.getFallDistance() > 4.5f && bot.getVelocity().getY() < -0.45
                && tick >= state.mlgCooldownUntilTick
                && (!profile.maceEnabled() || bot.getLocation().distanceSquared(target.getLocation()) > 20.0)) {
            if (AimSteeringHelper.findInventorySlot(inv, Material.WATER_BUCKET) >= 0) {
                Block feet = bot.getLocation().getBlock();
                Block below1 = feet.getRelative(BlockFace.DOWN);
                Block below2 = below1.getRelative(BlockFace.DOWN);
                if (feet.getType().isAir() && (below1.getType().isSolid() || below2.getType().isSolid())) {
                    AimSteeringHelper.selectOrSwapMaterial(bot, Material.WATER_BUCKET);
                    bot.setRotation(bot.getLocation().getYaw(), 89.0f);
                    if (CombatRuntime.placeWater(bot, feet)) {
                        state.placedWaterBlock = feet;
                        state.waterPickupAtTick = tick + 6;
                        state.mlgCooldownUntilTick = tick + 30;
                        return true;
                    }
                }
            } else if (tick >= state.blockClutchCooldownUntilTick && tryBlockClutch(bot)) {
                state.blockClutchCooldownUntilTick = tick + 12;
                return true;
            }
        }

        // Do not interrupt active golden apple / potion eating for non-lethal terrain actions.
        if (bot.isHandRaised()) {
            return false;
        }

        // 3. Fire extinguish with water bucket (auto-reclaimed after 5 ticks).
        if (bot.getFireTicks() > 20 && grounded && !bot.hasPotionEffect(org.bukkit.potion.PotionEffectType.FIRE_RESISTANCE)
                && state.placedWaterBlock == null && tick >= state.mlgCooldownUntilTick
                && AimSteeringHelper.findInventorySlot(inv, Material.WATER_BUCKET) >= 0) {
            Block feet = bot.getLocation().getBlock();
            if (feet.getType().isAir() || feet.isReplaceable()) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.WATER_BUCKET);
                bot.setRotation(bot.getLocation().getYaw(), 88.0f);
                if (CombatRuntime.placeWater(bot, feet)) {
                    state.placedWaterBlock = feet;
                    state.waterPickupAtTick = tick + 5;
                    state.mlgCooldownUntilTick = tick + 40;
                    return true;
                }
            }
        }

        // 4. Cobweb instant flush with water bucket (faster than sword breaking).
        Block feetBlock = bot.getLocation().getBlock();
        if (feetBlock.getType() == Material.COBWEB && state.placedWaterBlock == null
                && tick >= state.mlgCooldownUntilTick
                && AimSteeringHelper.findInventorySlot(inv, Material.WATER_BUCKET) >= 0) {
            AimSteeringHelper.selectOrSwapMaterial(bot, Material.WATER_BUCKET);
            bot.setRotation(bot.getLocation().getYaw(), 88.0f);
            if (CombatRuntime.placeWater(bot, feetBlock)) {
                state.placedWaterBlock = feetBlock;
                state.waterPickupAtTick = tick + 6;
                state.mlgCooldownUntilTick = tick + 30;
                return true;
            }
        }

        // 5. Chorus Fruit escape when boxed into a 1x1 obsidian/bedrock trap.
        if (tick >= state.chorusCooldownUntilTick && !bot.isHandRaised()
                && isBoxedIn(bot) && AimSteeringHelper.findInventorySlot(inv, Material.CHORUS_FRUIT) >= 0) {
            AimSteeringHelper.selectOrSwapMaterial(bot, Material.CHORUS_FRUIT);
            bot.startUsingItem(EquipmentSlot.HAND);
            state.chorusCooldownUntilTick = tick + 100;
            return true;
        }

        // 6. Jump-place pillar climb or scaffold bridge when chasing elevated/across-gap target.
        double dy = target.getLocation().getY() - bot.getLocation().getY();
        double horizSq = horizontalDistSq(bot.getLocation(), target.getLocation());
        if (profile.blockClearEnabled() && tick >= state.blockClutchCooldownUntilTick
                && AimSteeringHelper.findInventorySlot(inv, CLUTCH_BLOCKS) >= 0) {
            if (dy >= 2.2 && horizSq <= 64.0 && grounded && bot.getLocation().getBlock().getRelative(0, 2, 0).isPassable()) {
                Material blockMat = findFirstClutchBlock(inv);
                if (blockMat != null) {
                    Block feet = bot.getLocation().getBlock();
                    session.handle.steer(new Vector(), true);
                    bot.setRotation(bot.getLocation().getYaw(), 88.0f);
                    if (CombatRuntime.place(bot, feet, blockMat)) {
                        state.blockClutchCooldownUntilTick = tick + 10;
                        return true;
                    }
                }
            } else if (!grounded && dy >= -1.0 && horizSq > 9.0 && bot.getVelocity().getY() < -0.15) {
                if (tryScaffoldAhead(bot, inv)) {
                    state.blockClutchCooldownUntilTick = tick + 8;
                    return true;
                }
            }
        }

        return false;
    }

    /** Computes a horizontal repulsion vector away from nearby friendly bots to prevent clumping. */
    static Vector multiBotSpreadForce(Player bot) {
        Vector force = new Vector();
        Location at = bot.getLocation();
        for (Entity nearby : bot.getWorld().getNearbyEntities(at, 3.2, 2.5, 3.2)) {
            if (!(nearby instanceof Player other) || other == bot || !BotIdentity.isBot(other)) continue;
            Vector away = at.toVector().subtract(other.getLocation().toVector()).setY(0);
            double lenSq = away.lengthSquared();
            if (lenSq > 0.001 && lenSq < 9.0) {
                force.add(away.normalize().multiply(1.0 - Math.sqrt(lenSq) / 3.0));
            }
        }
        return force;
    }

    private static boolean tryBlockClutch(Player bot) {
        Material mat = findFirstClutchBlock(bot.getInventory());
        if (mat == null) return false;
        Block below = bot.getLocation().clone().add(0, -1.0, 0).getBlock();
        if (!below.getType().isAir() && !below.isReplaceable()) return false;
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.DOWN}) {
            if (below.getRelative(face).getType().isSolid()) {
                AimSteeringHelper.selectOrSwapMaterial(bot, mat);
                bot.setRotation(bot.getLocation().getYaw(), 84.0f);
                return CombatRuntime.place(bot, below, mat);
            }
        }
        return false;
    }

    private static boolean tryScaffoldAhead(Player bot, PlayerInventory inv) {
        Material mat = findFirstClutchBlock(inv);
        if (mat == null) return false;
        Block below = bot.getLocation().clone().add(0, -1.0, 0).getBlock();
        if (!below.getType().isAir()) return false;
        Block beneath = below.getRelative(BlockFace.DOWN);
        if (beneath.getType().isSolid()) return false;
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            if (below.getRelative(face).getType().isSolid()) {
                AimSteeringHelper.selectOrSwapMaterial(bot, mat);
                return CombatRuntime.place(bot, below, mat);
            }
        }
        return false;
    }

    private static Material findFirstClutchBlock(PlayerInventory inv) {
        for (Material m : CLUTCH_BLOCKS) {
            if (AimSteeringHelper.findInventorySlot(inv, m) >= 0) return m;
        }
        return null;
    }

    private static boolean isBoxedIn(Player bot) {
        Block feet = bot.getLocation().getBlock();
        int blockedSides = 0;
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block sideFeet = feet.getRelative(face);
            Block sideHead = sideFeet.getRelative(BlockFace.UP);
            if (!sideFeet.isPassable() && !sideHead.isPassable()) blockedSides++;
        }
        return blockedSides >= 4;
    }

    private static double horizontalDistSq(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }
}
