package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import com.mlc.mlcbot.management.pvp.TotemInventory;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.Vector;

/**
 * Handles healing (golden apples, splash potions), offhand totem readiness,
 * active eating kiting, and urgent fire/cobweb recovery.
 */
final class HealGearModule {

    private HealGearModule() {}

    static boolean tick(
            BotSession session,
            Player bot,
            Player target,
            CombatState state,
            CombatProfile profile,
            long tick) {
        PlayerInventory inv = bot.getInventory();
        double hp = bot.getHealth();

        // Offhand management: keep totem in explosive modes or low HP; restore shield in Mace mode once healthy.
        ItemStack offhand = inv.getItemInOffHand();
        if (profile.crystalEnabled() || hp <= 12.0 || !profile.shieldEnabled()) {
            if (offhand.getType() != Material.TOTEM_OF_UNDYING) {
                int totemSlot = AimSteeringHelper.findInventorySlot(inv, Material.TOTEM_OF_UNDYING);
                if (totemSlot >= 0) {
                    ItemStack stack = inv.getItem(totemSlot);
                    if (stack != null && stack.getAmount() == 1) {
                        inv.setItem(totemSlot, offhand.getType().isAir() ? null : offhand.clone());
                        inv.setItemInOffHand(stack.clone());
                    } else if (stack != null && stack.getAmount() > 1 && offhand.getType().isAir()) {
                        TotemInventory.refillOffhand(inv);
                    }
                }
            }
        } else if (profile.shieldEnabled() && hp >= 17.5 && offhand.getType() != Material.SHIELD) {
            int shieldSlot = AimSteeringHelper.findInventorySlot(inv, Material.SHIELD);
            if (shieldSlot >= 0) {
                ItemStack shield = inv.getItem(shieldSlot);
                if (shield != null) {
                    inv.setItem(shieldSlot, offhand.getType().isAir() ? null : offhand.clone());
                    inv.setItemInOffHand(shield.clone());
                }
            }
        }

        // Continue active healing item usage while striding defensively.
        if (bot.isHandRaised()) {
            ItemStack active = bot.getActiveItem();
            Material actType = active != null ? active.getType() : Material.AIR;
            if (actType == Material.GOLDEN_APPLE || actType == Material.ENCHANTED_GOLDEN_APPLE || actType == Material.POTION) {
                AimSteeringHelper.aimAt(bot, target.getEyeLocation(), profile.aimTurnDegPerTick());
                AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, false);
                return true;
            }
        }

        if (!profile.healEnabled()) return false;

        // Instant splash healing if health drops sharply (only when grounded or falling near ground).
        if (hp <= profile.potionHealHp() && tick >= state.potionCooldownUntilTick
                && (session.handle.onGround() || bot.getVelocity().getY() <= 0.1) && !state.elytraActive) {
            int potSlot = findSplashPotionSlot(bot, inv, true);
            if (potSlot >= 0) {
                ItemStack template = inv.getItem(potSlot);
                bot.setRotation(bot.getLocation().getYaw(), 82.0f);
                Vector vel = bot.getVelocity();
                Vector down = new Vector(vel.getX() * 0.4, -0.85, vel.getZ() * 0.4).normalize().multiply(0.5);
                if (CombatRuntime.launchSplashPotion(bot, potSlot, template, down) != null) {
                    state.potionCooldownUntilTick = tick + 24;
                    AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, true);
                    return true;
                }
            }
        }

        // Drink/eat Golden Apple when injured or missing regeneration/absorption.
        if (hp <= profile.gappleHealHp() && tick >= state.healCooldownUntilTick && !bot.isHandRaised()) {
            if (AimSteeringHelper.selectOrSwapMaterial(bot, Material.ENCHANTED_GOLDEN_APPLE, Material.GOLDEN_APPLE)) {
                bot.startUsingItem(EquipmentSlot.HAND);
                state.healCooldownUntilTick = tick + 45;
                state.retreatUntilTick = tick + 34;
                AimSteeringHelper.steerRetreat(session, bot, target, state.strafeSign, false);
                return true;
            }
        }

        // Safe buff throw (Speed / Strength / Fire Resistance): only when grounded, not gliding,
        // and with a realistic cooldown so bots catch their own splash instead of spamming mid-air.
        double distSq = bot.getLocation().distanceSquared(target.getLocation());
        if (distSq > 20.25 && tick >= state.buffCheckUntilTick
                && session.handle.onGround() && !state.elytraActive && !bot.isGliding()) {
            int buffSlot = findSplashPotionSlot(bot, inv, false);
            if (buffSlot >= 0) {
                ItemStack template = inv.getItem(buffSlot);
                bot.setRotation(bot.getLocation().getYaw(), 85.0f);
                Vector vel = bot.getVelocity();
                Vector down = new Vector(vel.getX() * 0.45, -0.9, vel.getZ() * 0.45);
                if (CombatRuntime.launchSplashPotion(bot, buffSlot, template, down) != null) {
                    state.buffCheckUntilTick = tick + 140;
                    session.handle.steer(new Vector(), false);
                    return true;
                }
            }
            state.buffCheckUntilTick = tick + 60;
        }

        // Periodically restock empty hotbar slots from back inventory (potions, pearls, consumables).
        if (tick % 20 == 0) {
            restockHotbar(inv);
        }

        // Eat normal food if hunger drops low outside point-blank brawl.
        if (bot.getFoodLevel() <= 14 && distSq > 49.0 && !bot.isHandRaised()) {
            if (AimSteeringHelper.selectOrSwapMaterial(bot, Material.COOKED_BEEF, Material.GOLDEN_CARROT, Material.COOKED_PORKCHOP, Material.BREAD)) {
                bot.startUsingItem(EquipmentSlot.HAND);
                return true;
            }
        }

        // Cobweb escape at feet/head when block clearing is permitted.
        if (profile.blockClearEnabled() && tick >= state.escapeCooldownUntilTick) {
            Location at = bot.getLocation();
            if (at.getBlock().getType() == Material.COBWEB) {
                AimSteeringHelper.selectOrSwapMaterial(bot, Material.NETHERITE_SWORD, Material.DIAMOND_SWORD, Material.SHEARS);
                CombatRuntime.breakBlock(bot, at.getBlock());
                state.escapeCooldownUntilTick = tick + 8;
                return true;
            }
        }

        return false;
    }

    private static int findSplashPotionSlot(Player bot, PlayerInventory inv, boolean healingOnly) {
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() != Material.SPLASH_POTION) continue;
            if (!(item.getItemMeta() instanceof PotionMeta meta)) continue;
            PotionType base = meta.getBasePotionType();
            if (base == null) continue;
            if (healingOnly) {
                if (base == PotionType.STRONG_HEALING || base == PotionType.HEALING) return i;
            } else {
                if ((base == PotionType.SWIFTNESS || base == PotionType.STRONG_SWIFTNESS || base == PotionType.LONG_SWIFTNESS)
                        && !bot.hasPotionEffect(PotionEffectType.SPEED)) return i;
                if ((base == PotionType.STRENGTH || base == PotionType.STRONG_STRENGTH || base == PotionType.LONG_STRENGTH)
                        && !bot.hasPotionEffect(PotionEffectType.STRENGTH)) return i;
                if ((base == PotionType.FIRE_RESISTANCE || base == PotionType.LONG_FIRE_RESISTANCE)
                        && !bot.hasPotionEffect(PotionEffectType.FIRE_RESISTANCE)) return i;
            }
        }
        return -1;
    }

    private static void restockHotbar(PlayerInventory inv) {
        int emptyHotbar = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) {
                emptyHotbar = i;
                break;
            }
        }
        if (emptyHotbar < 0) return;
        for (int slot = 9; slot < 36; slot++) {
            ItemStack back = inv.getItem(slot);
            if (back == null || back.getType().isAir()) continue;
            Material m = back.getType();
            if (m == Material.SPLASH_POTION || m == Material.ENDER_PEARL || m == Material.GOLDEN_APPLE
                    || m == Material.END_CRYSTAL || m == Material.OBSIDIAN || m == Material.WIND_CHARGE
                    || m == Material.RESPAWN_ANCHOR || m == Material.GLOWSTONE) {
                inv.setItem(emptyHotbar, back);
                inv.setItem(slot, null);
                return;
            }
        }
    }
}
