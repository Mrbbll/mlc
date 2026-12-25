package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import com.mlc.mlcbot.management.pvp.TotemInventory;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

/**
 * End Crystal and Respawn Anchor PvP module:
 * selects blast-advantaged crystal/anchor positions, evaluates self vs target damage trade,
 * places obsidian or anchors, charges with glowstone, and detonates safely.
 */
final class ExplosiveCombatModule {

    private ExplosiveCombatModule() {}

    static boolean tick(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        double distSq = bot.getLocation().distanceSquared(target.getLocation());
        if (distSq > 81.0) return false;

        boolean hasCrystals = profile.crystalEnabled() && hasMaterial(bot, Material.END_CRYSTAL);
        boolean hasAnchors = profile.anchorEnabled()
                && bot.getWorld().getEnvironment() != World.Environment.NETHER
                && hasMaterial(bot, Material.RESPAWN_ANCHOR) && hasMaterial(bot, Material.GLOWSTONE);
        boolean hasCartKit = profile.crystalEnabled()
                && hasMaterial(bot, Material.TNT_MINECART)
                && (hasMaterial(bot, Material.RAIL) || hasMaterial(bot, Material.POWERED_RAIL));
        if (!hasCrystals && !hasAnchors && !hasCartKit) return false;

        boolean hasTotem = TotemInventory.count(bot.getInventory()) > 0;
        double botHp = bot.getHealth();

        // 1. Detonate an existing nearby Ender Crystal if the damage trade favors us.
        if (hasCrystals && tick >= state.crystalCooldownUntilTick) {
            EnderCrystal bestCrystal = findBestCrystalToPop(bot, target, profile, hasTotem, botHp);
            if (bestCrystal != null) {
                AimSteeringHelper.aimAt(bot, bestCrystal.getLocation().add(0, 0.5, 0), profile.aimTurnDegPerTick());
                bot.swingMainHand();
                bot.attack(bestCrystal);
                state.crystalCooldownUntilTick = tick + profile.crystalCooldownTicks();
                state.explosiveDryTicks = 0;
                maintainExplosiveSpacing(session, bot, target, state, profile, tick, distSq);
                return true;
            }
        }

        // 2. Respawn Anchor workflow (charge/explode existing or place new near target in safe dimension).
        if (hasAnchors && tick >= state.anchorCooldownUntilTick) {
            if (tryAnchorStep(session, bot, target, state, profile, hasTotem, botHp, tick)) {
                state.explosiveDryTicks = 0;
                maintainExplosiveSpacing(session, bot, target, state, profile, tick, distSq);
                return true;
            }
        }

        // 3. Crystal + Obsidian placement when off cooldown.
        if (hasCrystals && tick >= state.crystalCooldownUntilTick) {
            if (tryPlaceCrystalAndObsidian(bot, target, state, profile, hasTotem, botHp, tick)) {
                state.explosiveDryTicks = 0;
                maintainExplosiveSpacing(session, bot, target, state, profile, tick, distSq);
                return true;
            }
        }

        // 4. TNT Minecart PvP (rail -> TNT minecart -> flame/ignite).
        if (hasCartKit && tick >= state.cartCooldownUntilTick) {
            if (tryTntMinecartStep(bot, target, state, profile, tick)) {
                state.explosiveDryTicks = 0;
                maintainExplosiveSpacing(session, bot, target, state, profile, tick, distSq);
                return true;
            }
        }

        // 5. Prediction cobweb / head-web trap during explosive pressure.
        if (tick >= state.cobwebCooldownUntilTick && hasMaterial(bot, Material.COBWEB) && distSq >= 6.0 && distSq <= 22.0) {
            Location predicted = AimSteeringHelper.predictBodyPoint(target, state, 4);
            Block webTarget = predicted.getBlock();
            if (!webTarget.getType().isAir()) webTarget = webTarget.getRelative(BlockFace.UP);
            if (webTarget.getType().isAir() && bot.getLocation().distanceSquared(webTarget.getLocation().add(0.5, 0.5, 0.5)) > 3.5) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.COBWEB);
                AimSteeringHelper.aimAt(bot, webTarget.getLocation().add(0.5, 0.2, 0.5), profile.aimTurnDegPerTick());
                if (CombatRuntime.place(bot, webTarget, Material.COBWEB)) {
                    state.cobwebCooldownUntilTick = tick + 80;
                }
            }
        }

        // Hold CPVP/Anchor spacing on cooldown ticks instead of immediately rushing into sword melee
        // (allow sword melee only when finishing a critically low opponent or if explosives can't find spots).
        if (target.getHealth() > 6.0 && ++state.explosiveDryTicks < 35) {
            AimSteeringHelper.aimAt(bot, target.getEyeLocation(), profile.aimTurnDegPerTick());
            maintainExplosiveSpacing(session, bot, target, state, profile, tick, distSq);
            return true;
        }
        return false;
    }

    private static boolean hasMaterial(Player bot, Material mat) {
        return AimSteeringHelper.findInventorySlot(bot.getInventory(), mat) >= 0;
    }

    private static void maintainExplosiveSpacing(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick,
            double distSq) {
        if (distSq < 9.6) { // < ~3.1 blocks: back up so crystal/anchor hits opponent harder than us
            AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, false);
        } else if (distSq > 26.0) { // > ~5.1 blocks: close in to crystal/anchor placement range
            AimSteeringHelper.steerToward(session, bot, target.getLocation(), tick, true,
                    profile.strafeEnabled(), 0.25, state.strafeSign);
        } else {
            AimSteeringHelper.steerToward(session, bot, target.getLocation(), tick, true,
                    profile.strafeEnabled(), 0.65, state.strafeSign);
        }
    }

    private static EnderCrystal findBestCrystalToPop(
            Player bot,
            Player target,
            CombatProfile profile,
            boolean hasTotem,
            double botHp) {
        EnderCrystal best = null;
        double bestScore = -0.10;
        for (Entity entity : bot.getWorld().getNearbyEntities(target.getLocation(), 6.5, 5.5, 6.5)) {
            if (!(entity instanceof EnderCrystal crystal) || !crystal.isValid()) continue;
            if (bot.getEyeLocation().distanceSquared(crystal.getLocation().add(0, 0.5, 0)) > 20.25) continue;

            double targetRisk = blastScore(crystal.getLocation(), target);
            double selfRisk = blastScore(crystal.getLocation(), bot);
            if (targetRisk < 0.20) continue;
            if (!hasTotem && botHp <= 8.0 && selfRisk > 0.35) continue;

            double score = targetRisk - selfRisk * (hasTotem ? profile.selfDamageWeight() * 0.75 : profile.selfDamageWeight());
            if (score > bestScore) {
                bestScore = score;
                best = crystal;
            }
        }
        return best;
    }

    private static boolean tryPlaceCrystalAndObsidian(
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            boolean hasTotem,
            double botHp,
            long tick) {
        Location tLoc = target.getLocation();
        World world = bot.getWorld();
        int tx = tLoc.getBlockX(), ty = tLoc.getBlockY(), tz = tLoc.getBlockZ();

        Block bestExistingBase = null;
        double bestExistingScore = -0.10;
        Block bestObsidianSpot = null;
        double bestObsidianScore = -0.05;

        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Block base = world.getBlockAt(tx + dx, ty + dy, tz + dz);
                    if (!world.isChunkLoaded(base.getX() >> 4, base.getZ() >> 4)) continue;
                    Location center = base.getLocation().add(0.5, 1.0, 0.5);
                    if (bot.getEyeLocation().distanceSquared(center) > 20.25) continue;

                    Block above1 = base.getRelative(BlockFace.UP);
                    Block above2 = above1.getRelative(BlockFace.UP);
                    if (!above1.getType().isAir() || !above2.getType().isAir()) continue;
                    if (isSpaceOccupied(center, bot, target)) continue;

                    double targetRisk = blastScore(center, target);
                    double selfRisk = blastScore(center, bot);
                    if (targetRisk < 0.22) continue;
                    if (!hasTotem && botHp <= 8.0 && selfRisk > 0.35) continue;
                    // Prefer foot-level bases (dy == -1) for maximum vanilla crystal damage.
                    double footBonus = (base.getY() == ty - 1) ? 0.22 : 0.0;
                    double score = targetRisk + footBonus - selfRisk * (hasTotem ? profile.selfDamageWeight() * 0.75 : profile.selfDamageWeight());

                    Material mat = base.getType();
                    if (mat == Material.OBSIDIAN || mat == Material.BEDROCK) {
                        if (score > bestExistingScore) {
                            bestExistingScore = score;
                            bestExistingBase = base;
                        }
                    } else if ((mat.isAir() || base.isReplaceable()) && base.getRelative(BlockFace.DOWN).getType().isSolid()) {
                        if (score > bestObsidianScore) {
                            bestObsidianScore = score;
                            bestObsidianSpot = base;
                        }
                    }
                }
            }
        }

        if (bestExistingBase != null) {
            AimSteeringHelper.selectOrSwapMaterial(bot, Material.END_CRYSTAL);
            AimSteeringHelper.aimAt(bot, bestExistingBase.getLocation().add(0.5, 1.0, 0.5), profile.aimTurnDegPerTick());
            EnderCrystal spawned = CombatRuntime.spawnCrystal(bot, bestExistingBase.getLocation().add(0.5, 1.0, 0.5));
            if (spawned != null) {
                // Fast place->break cadence (1-2 ticks on Hard/Expert) matching ZPP-style crystal combos.
                state.crystalCooldownUntilTick = tick + Math.max(1, profile.crystalCooldownTicks() / 2);
                return true;
            }
        }

        if (bestObsidianSpot != null && hasMaterial(bot, Material.OBSIDIAN)) {
            AimSteeringHelper.selectOrSwapMaterial(bot, Material.OBSIDIAN);
            AimSteeringHelper.aimAt(bot, bestObsidianSpot.getLocation().add(0.5, 0.5, 0.5), profile.aimTurnDegPerTick());
            if (CombatRuntime.place(bot, bestObsidianSpot, Material.OBSIDIAN)) {
                state.crystalCooldownUntilTick = tick + Math.max(2, profile.crystalCooldownTicks() / 2);
                return true;
            }
        }
        state.crystalCooldownUntilTick = tick + 4;
        return false;
    }

    private static boolean tryAnchorStep(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            boolean hasTotem,
            double botHp,
            long tick) {
        Location tLoc = target.getLocation();
        World world = bot.getWorld();
        int tx = tLoc.getBlockX(), ty = tLoc.getBlockY(), tz = tLoc.getBlockZ();

        // Look for an already-placed Respawn Anchor first.
        Block existingAnchor = null;
        double bestExisting = -99.0;
        Block placeCandidate = null;
        double bestPlace = -0.05;

        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Block b = world.getBlockAt(tx + dx, ty + dy, tz + dz);
                    if (!world.isChunkLoaded(b.getX() >> 4, b.getZ() >> 4)) continue;
                    Location center = b.getLocation().add(0.5, 0.5, 0.5);
                    if (bot.getEyeLocation().distanceSquared(center) > 20.25) continue;

                    double targetRisk = blastScore(center, target);
                    double selfRisk = blastScore(center, bot);
                    double score = targetRisk - selfRisk * (hasTotem ? profile.selfDamageWeight() * 0.75 : profile.selfDamageWeight());

                    if (b.getType() == Material.RESPAWN_ANCHOR) {
                        if (score > bestExisting) {
                            bestExisting = score;
                            existingAnchor = b;
                        }
                    } else if ((b.getType().isAir() || b.isReplaceable())
                            && b.getRelative(BlockFace.DOWN).getType().isSolid()
                            && !isSpaceOccupied(center, bot, target)) {
                        if (targetRisk >= 0.22 && score > bestPlace && (hasTotem || botHp > 10.0 || selfRisk < 0.35)) {
                            bestPlace = score;
                            placeCandidate = b;
                        }
                    }
                }
            }
        }

        if (existingAnchor != null && existingAnchor.getBlockData() instanceof RespawnAnchor anchor) {
            Location center = existingAnchor.getLocation().add(0.5, 0.5, 0.5);
            AimSteeringHelper.aimAt(bot, center, profile.aimTurnDegPerTick());
            if (anchor.getCharges() <= 0) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.GLOWSTONE);
                if (CombatRuntime.charge(bot, existingAnchor)) {
                    state.anchorCooldownUntilTick = tick + Math.max(2, profile.anchorCooldownTicks() / 2);
                    return true;
                }
            } else {
                // Step back briefly if too close without totem before exploding.
                double selfRisk = blastScore(center, bot);
                if (!hasTotem && botHp <= 10.0 && selfRisk > 0.4) {
                    AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, false);
                    return true;
                }
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.NETHERITE_SWORD, Material.DIAMOND_SWORD, Material.TOTEM_OF_UNDYING);
                if (CombatRuntime.explodeAnchor(bot, existingAnchor, center)) {
                    state.anchorCooldownUntilTick = tick + profile.anchorCooldownTicks();
                    return true;
                }
            }
        }

        if (placeCandidate != null) {
            AimSteeringHelper.selectOrSwapMaterial(bot, Material.RESPAWN_ANCHOR);
            AimSteeringHelper.aimAt(bot, placeCandidate.getLocation().add(0.5, 0.5, 0.5), profile.aimTurnDegPerTick());
            if (CombatRuntime.place(bot, placeCandidate, Material.RESPAWN_ANCHOR)) {
                state.anchorCooldownUntilTick = tick + Math.max(2, profile.anchorCooldownTicks() / 2);
                return true;
            }
        }
        state.anchorCooldownUntilTick = tick + 4;
        return false;
    }

    private static boolean tryTntMinecartStep(
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        Location tLoc = target.getLocation();
        for (Entity entity : bot.getWorld().getNearbyEntities(tLoc, 5.0, 4.0, 5.0)) {
            if (!(entity instanceof ExplosiveMinecart cart) || !cart.isValid()) continue;
            if (cart.getLocation().distanceSquared(bot.getLocation()) < 6.25) continue;
            if (!hasFlameBow(bot)) break;
            AimSteeringHelper.aimAt(bot, cart.getLocation().add(0, 0.4, 0), profile.aimTurnDegPerTick());
            AimSteeringHelper.selectOrSwapMaterial(bot, Material.BOW);
            Vector shot = cart.getLocation().add(0, 0.4, 0).toVector().subtract(bot.getEyeLocation().toVector());
            if (shot.lengthSquared() > 0.01) {
                Arrow arrow = bot.launchProjectile(Arrow.class, shot.normalize().multiply(2.0));
                arrow.setFireTicks(100);
                state.cartCooldownUntilTick = tick + 35;
                return true;
            }
        }
        Block tFeet = tLoc.getBlock();
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block spot = tFeet.getRelative(face);
            if (bot.getEyeLocation().distanceSquared(spot.getLocation().add(0.5, 0.5, 0.5)) > 20.25) continue;
            if (spot.getType() == Material.RAIL || spot.getType() == Material.POWERED_RAIL) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.TNT_MINECART);
                if (CombatRuntime.spawnTntMinecart(bot, spot) != null) {
                    state.cartCooldownUntilTick = tick + 6;
                    return true;
                }
            } else if (spot.getType().isAir() && spot.getRelative(BlockFace.DOWN).getType().isSolid()) {
                Material railMat = hasMaterial(bot, Material.RAIL) ? Material.RAIL : Material.POWERED_RAIL;
                AimSteeringHelper.selectOrSwapMaterial(bot, railMat);
                if (CombatRuntime.place(bot, spot, railMat)) {
                    state.cartCooldownUntilTick = tick + 3;
                    return true;
                }
            }
        }
        state.cartCooldownUntilTick = tick + 6;
        return false;
    }

    private static boolean hasFlameBow(Player bot) {
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (item != null && item.getType() == Material.BOW
                    && item.getEnchantmentLevel(Enchantment.FLAME) > 0) {
                return true;
            }
        }
        return false;
    }

    private static double blastScore(Location explosion, Player player) {
        Location feet = player.getLocation();
        double dist = explosion.distance(feet);
        if (dist > 6.5) return 0.0;
        double linear = Math.max(0.0, 1.0 - dist / 6.5);
        // Quadratic falloff reflects Minecraft's steep explosion damage drop-off with distance.
        double raw = linear * linear;
        // Crystals/anchors deal significantly less when explosion is above the feet.
        if (explosion.getY() > feet.getY() + 1.2) raw *= 0.65;
        return raw;
    }

    private static boolean isSpaceOccupied(Location center, Player bot, Player target) {
        if (center.distanceSquared(bot.getLocation()) < 1.35 || center.distanceSquared(target.getLocation()) < 1.35) {
            return true;
        }
        for (Entity entity : center.getWorld().getNearbyEntities(center, 0.75, 1.0, 0.75)) {
            if (entity.isValid() && (entity instanceof EnderCrystal || entity instanceof org.bukkit.entity.LivingEntity)) {
                return true;
            }
        }
        return false;
    }
}
