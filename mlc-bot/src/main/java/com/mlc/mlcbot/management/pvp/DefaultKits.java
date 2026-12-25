package com.mlc.mlcbot.management.pvp;

import com.mlc.mlcbot.BotType;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

/**
 * International standard competitive PvP loadouts (MCTiers / PvP Legacy conventions) per BotType.
 * Every enchantment combination respects vanilla legality (e.g. Density and Breach on separate maces).
 */
public final class DefaultKits {
    public static final int CPVP_TOTEMS = 14;

    private DefaultKits() { }

    public static void equip(Player bot, BotType type) {
        PlayerInventory inv = bot.getInventory();
        inv.clear();

        switch (type) {
            case NORMAL, DUMMY -> equipSwordKit(inv);
            case CPVP -> equipVanillaCrystalKit(inv, false);
            case ANCHOR -> equipVanillaCrystalKit(inv, true);
            case MACE -> equipMaceKit(inv);
            case ADVANCED -> equipAdvancedKit(inv);
        }
        inv.setHeldItemSlot(0);
    }

    /**
     * International MCTiers Sword kit:
     * Full Protection IV Diamond armor + Sharpness II Diamond Sword only (no shield, axe, pots, or totems).
     */
    private static void equipSwordKit(PlayerInventory inv) {
        inv.setHelmet(unbreakableEnchanted(Material.DIAMOND_HELMET, Enchantment.PROTECTION, 4));
        inv.setChestplate(unbreakableEnchanted(Material.DIAMOND_CHESTPLATE, Enchantment.PROTECTION, 4));
        inv.setLeggings(unbreakableEnchanted(Material.DIAMOND_LEGGINGS, Enchantment.PROTECTION, 4));
        inv.setBoots(unbreakableEnchanted(Material.DIAMOND_BOOTS, Enchantment.PROTECTION, 4));
        inv.setItem(0, unbreakableEnchanted(Material.DIAMOND_SWORD, Enchantment.SHARPNESS, 2));
    }

    /**
     * International MCTiers Vanilla / Crystal PvP kit (CPVP & ANCHOR):
     * Netherite Prot IV armor with Blast Protection IV leggings, Feather Falling IV + Depth Strider III boots,
     * Respiration III + Aqua Affinity helmet; Sharpness V + Knockback I + Sweeping Edge III sword;
     * Quick Charge III + Multishot crossbow with Slow Falling arrows; Efficiency V pickaxe;
     * 14 physical Totems of Undying, Experience Bottles for Mending, pearls, gapples, obsidian, crystals,
     * and anchors + glowstone for ANCHOR mode.
     */
    private static void equipVanillaCrystalKit(PlayerInventory inv, boolean withAnchor) {
        equipNetheriteArmor(inv, true);

        inv.setItem(0, cpvpSword());
        inv.setItem(1, netheritePickaxe());
        if (withAnchor) {
            inv.setItem(2, new ItemStack(Material.RESPAWN_ANCHOR, 64));
            inv.setItem(3, new ItemStack(Material.GLOWSTONE, 64));
            inv.setItem(4, new ItemStack(Material.OBSIDIAN, 64));
            inv.setItem(5, new ItemStack(Material.END_CRYSTAL, 64));
            inv.setItem(6, new ItemStack(Material.GOLDEN_APPLE, 64));
            inv.setItem(7, new ItemStack(Material.ENDER_PEARL, 16));
            inv.setItem(8, new ItemStack(Material.TOTEM_OF_UNDYING));
        } else {
            inv.setItem(2, new ItemStack(Material.OBSIDIAN, 64));
            inv.setItem(3, new ItemStack(Material.END_CRYSTAL, 64));
            inv.setItem(4, new ItemStack(Material.GOLDEN_APPLE, 64));
            inv.setItem(5, new ItemStack(Material.ENDER_PEARL, 16));
            inv.setItem(6, cpvpCrossbow());
            inv.setItem(7, new ItemStack(Material.EXPERIENCE_BOTTLE, 64));
            inv.setItem(8, new ItemStack(Material.TOTEM_OF_UNDYING));
        }
        inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));

        // Back-inventory: pearls, gapples, XP bottles, slow-falling arrows, buffs, extra explosives, 12 spare totems (14 total)
        inv.setItem(9, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(10, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(11, new ItemStack(Material.GOLDEN_APPLE, 64));
        inv.setItem(12, new ItemStack(Material.EXPERIENCE_BOTTLE, 64));
        inv.setItem(13, tippedArrows(PotionType.SLOW_FALLING, 64));
        inv.setItem(14, splashPotion(PotionType.STRONG_SWIFTNESS));
        inv.setItem(15, splashPotion(PotionType.STRONG_STRENGTH));
        inv.setItem(16, new ItemStack(Material.END_CRYSTAL, 64));
        inv.setItem(17, new ItemStack(Material.OBSIDIAN, 64));
        if (withAnchor) {
            inv.setItem(18, cpvpCrossbow());
            inv.setItem(19, new ItemStack(Material.RESPAWN_ANCHOR, 64));
            inv.setItem(20, new ItemStack(Material.GLOWSTONE, 64));
        } else {
            inv.setItem(18, new ItemStack(Material.END_CRYSTAL, 64));
            inv.setItem(19, new ItemStack(Material.OBSIDIAN, 64));
            inv.setItem(20, new ItemStack(Material.ENDER_PEARL, 16));
        }
        inv.setItem(21, new ItemStack(Material.EXPERIENCE_BOTTLE, 64));
        inv.setItem(22, splashPotion(PotionType.STRONG_SWIFTNESS));
        inv.setItem(23, splashPotion(PotionType.STRONG_STRENGTH));

        // 12 spare totems in slots 24..35 (+ 1 in slot 8 + 1 in offhand = 14 physical totems)
        for (int slot = 24; slot <= 35; slot++) {
            inv.setItem(slot, new ItemStack(Material.TOTEM_OF_UNDYING));
        }
    }

    /**
     * International MCTiers Mace PvP kit:
     * Full Protection IV Netherite armor (Feather Falling IV boots),
     * Density V + Wind Burst I Mace, Breach IV Mace (mutually exclusive),
     * Sharpness V + Fire Aspect II Sword, Sharpness V Axe, Unbreaking III Shield,
     * 2 Totems, 2 stacks Wind Charges, 3 stacks Ender Pearls, 2 stacks Golden Apples,
     * Speed II & Strength II splash potions, plus backup Elytra + Fireworks.
     */
    private static void equipMaceKit(PlayerInventory inv) {
        equipNetheriteArmor(inv, false);

        inv.setItem(0, maceSword());
        inv.setItem(1, netheriteAxe());
        inv.setItem(2, densityMace());
        inv.setItem(3, breachMace());
        inv.setItem(4, new ItemStack(Material.WIND_CHARGE, 64));
        inv.setItem(5, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(6, new ItemStack(Material.GOLDEN_APPLE, 64));
        inv.setItem(7, splashPotion(PotionType.STRONG_SWIFTNESS));
        inv.setItem(8, splashPotion(PotionType.STRONG_STRENGTH));
        inv.setItemInOffHand(mendingUnbreaking(Material.SHIELD));

        inv.setItem(9, new ItemStack(Material.WIND_CHARGE, 64));
        inv.setItem(10, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(11, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(12, new ItemStack(Material.GOLDEN_APPLE, 64));
        inv.setItem(13, splashPotion(PotionType.STRONG_SWIFTNESS));
        inv.setItem(14, splashPotion(PotionType.STRONG_STRENGTH));
        inv.setItem(15, splashPotion(PotionType.STRONG_SWIFTNESS));
        inv.setItem(16, splashPotion(PotionType.STRONG_STRENGTH));
        inv.setItem(17, new ItemStack(Material.WATER_BUCKET));
        inv.setItem(18, new ItemStack(Material.COBWEB, 16));
        inv.setItem(19, mendingUnbreaking(Material.ELYTRA));
        inv.setItem(20, new ItemStack(Material.FIREWORK_ROCKET, 16));
        inv.setItem(21, new ItemStack(Material.EXPERIENCE_BOTTLE, 32));
        inv.setItem(34, new ItemStack(Material.TOTEM_OF_UNDYING));
        inv.setItem(35, new ItemStack(Material.TOTEM_OF_UNDYING));
    }

    /**
     * Full hybrid high-tier PvP kit combining international Vanilla Crystal/Anchor + Mace + Utility gear.
     */
    private static void equipAdvancedKit(PlayerInventory inv) {
        equipNetheriteArmor(inv, true);

        inv.setItem(0, cpvpSword());
        inv.setItem(1, netheriteAxe());
        inv.setItem(2, densityMace());
        inv.setItem(3, new ItemStack(Material.WIND_CHARGE, 64));
        inv.setItem(4, new ItemStack(Material.OBSIDIAN, 64));
        inv.setItem(5, new ItemStack(Material.END_CRYSTAL, 64));
        inv.setItem(6, new ItemStack(Material.RESPAWN_ANCHOR, 64));
        inv.setItem(7, new ItemStack(Material.GLOWSTONE, 64));
        inv.setItem(8, new ItemStack(Material.GOLDEN_APPLE, 64));
        inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));

        inv.setItem(9, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(10, new ItemStack(Material.ENDER_PEARL, 16));
        inv.setItem(11, splashPotion(PotionType.STRONG_SWIFTNESS));
        inv.setItem(12, splashPotion(PotionType.STRONG_STRENGTH));
        inv.setItem(13, splashPotion(PotionType.FIRE_RESISTANCE));
        inv.setItem(14, new ItemStack(Material.COBWEB, 16));
        inv.setItem(15, new ItemStack(Material.WATER_BUCKET));
        inv.setItem(16, netheritePickaxe());
        inv.setItem(17, cpvpCrossbow());
        inv.setItem(18, tippedArrows(PotionType.SLOW_FALLING, 64));
        inv.setItem(19, new ItemStack(Material.GOLDEN_APPLE, 64));
        inv.setItem(20, new ItemStack(Material.WIND_CHARGE, 64));
        inv.setItem(21, new ItemStack(Material.EXPERIENCE_BOTTLE, 64));
        inv.setItem(22, breachMace());
        inv.setItem(23, new ItemStack(Material.CHORUS_FRUIT, 8));
        inv.setItem(24, mendingUnbreaking(Material.ELYTRA));
        inv.setItem(25, new ItemStack(Material.FIREWORK_ROCKET, 16));
        inv.setItem(26, new ItemStack(Material.END_CRYSTAL, 64));

        // 9 spare totems in slots 27..35 (+ 1 offhand = 10 physical totems)
        for (int slot = 27; slot <= 35; slot++) {
            inv.setItem(slot, new ItemStack(Material.TOTEM_OF_UNDYING));
        }
    }

    private static void equipNetheriteArmor(PlayerInventory inv, boolean blastLeggings) {
        ItemStack helmet = mendingUnbreaking(Material.NETHERITE_HELMET);
        helmet.addEnchantment(Enchantment.PROTECTION, 4);
        helmet.addEnchantment(Enchantment.RESPIRATION, 3);
        helmet.addEnchantment(Enchantment.AQUA_AFFINITY, 1);
        inv.setHelmet(helmet);

        ItemStack chest = mendingUnbreaking(Material.NETHERITE_CHESTPLATE);
        chest.addEnchantment(Enchantment.PROTECTION, 4);
        inv.setChestplate(chest);

        ItemStack legs = mendingUnbreaking(Material.NETHERITE_LEGGINGS);
        legs.addEnchantment(blastLeggings ? Enchantment.BLAST_PROTECTION : Enchantment.PROTECTION, 4);
        inv.setLeggings(legs);

        ItemStack boots = mendingUnbreaking(Material.NETHERITE_BOOTS);
        boots.addEnchantment(Enchantment.PROTECTION, 4);
        boots.addEnchantment(Enchantment.FEATHER_FALLING, 4);
        boots.addEnchantment(Enchantment.DEPTH_STRIDER, 3);
        inv.setBoots(boots);
    }

    private static ItemStack unbreakableEnchanted(Material material, Enchantment enchantment, int level) {
        ItemStack item = new ItemStack(material);
        item.addEnchantment(enchantment, level);
        item.editMeta(meta -> meta.setUnbreakable(true));
        return item;
    }

    private static ItemStack mendingUnbreaking(Material material) {
        ItemStack item = new ItemStack(material);
        item.addEnchantment(Enchantment.UNBREAKING, 3);
        item.addEnchantment(Enchantment.MENDING, 1);
        return item;
    }

    private static ItemStack cpvpSword() {
        ItemStack sword = mendingUnbreaking(Material.NETHERITE_SWORD);
        sword.addEnchantment(Enchantment.SHARPNESS, 5);
        sword.addEnchantment(Enchantment.KNOCKBACK, 1);
        sword.addEnchantment(Enchantment.SWEEPING_EDGE, 3);
        return sword;
    }

    private static ItemStack maceSword() {
        ItemStack sword = mendingUnbreaking(Material.NETHERITE_SWORD);
        sword.addEnchantment(Enchantment.SHARPNESS, 5);
        sword.addEnchantment(Enchantment.FIRE_ASPECT, 2);
        sword.addEnchantment(Enchantment.SWEEPING_EDGE, 3);
        return sword;
    }

    private static ItemStack netheriteAxe() {
        ItemStack axe = mendingUnbreaking(Material.NETHERITE_AXE);
        axe.addEnchantment(Enchantment.SHARPNESS, 5);
        axe.addEnchantment(Enchantment.EFFICIENCY, 5);
        return axe;
    }

    private static ItemStack netheritePickaxe() {
        ItemStack pick = mendingUnbreaking(Material.NETHERITE_PICKAXE);
        pick.addEnchantment(Enchantment.EFFICIENCY, 5);
        return pick;
    }

    private static ItemStack cpvpCrossbow() {
        ItemStack crossbow = mendingUnbreaking(Material.CROSSBOW);
        crossbow.addEnchantment(Enchantment.QUICK_CHARGE, 3);
        crossbow.addEnchantment(Enchantment.MULTISHOT, 1);
        return crossbow;
    }

    private static ItemStack densityMace() {
        ItemStack mace = mendingUnbreaking(Material.MACE);
        mace.addEnchantment(Enchantment.DENSITY, 5);
        mace.addEnchantment(Enchantment.WIND_BURST, 1);
        return mace;
    }

    private static ItemStack breachMace() {
        ItemStack mace = mendingUnbreaking(Material.MACE);
        mace.addEnchantment(Enchantment.BREACH, 4);
        return mace;
    }

    private static ItemStack splashPotion(PotionType type) {
        ItemStack potion = new ItemStack(Material.SPLASH_POTION);
        potion.editMeta(meta -> {
            if (meta instanceof PotionMeta pm) pm.setBasePotionType(type);
        });
        return potion;
    }

    private static ItemStack tippedArrows(PotionType type, int amount) {
        ItemStack arrows = new ItemStack(Material.TIPPED_ARROW, amount);
        arrows.editMeta(meta -> {
            if (meta instanceof PotionMeta pm) pm.setBasePotionType(type);
        });
        return arrows;
    }
}
