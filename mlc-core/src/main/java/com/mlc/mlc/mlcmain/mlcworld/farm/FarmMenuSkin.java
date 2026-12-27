package com.mlc.mlc.mlcmain.mlcworld.farm;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;

/** One bitmap per layout in mlc: (font/farm_menu.json). Use stable codes, never enum ordinals. */
public enum FarmMenuSkin {
    HOME(0xE010, 45), READY(0xE011, 45), FISHING(0xE012, 27), SOCIAL(0xE013, 27), GUIDE(0xE014, 27),
    VISIT(0xE015, 54), MEMBERS(0xE016, 54), SHOP(0xE017, 54), SELL(0xE018, 54),
    UPGRADE(0xE019, 27), STATS(0xE01A, 27), QUEST(0xE01B, 27), ARTISAN(0xE01C, 27),
    CODEX(0xE01D, 54), RECORDS(0xE01E, 54), GEAR(0xE01F, 54), TACKLE(0xE020, 27), STRUCTURE(0xE021, 27);

    final int glyph;
    final int size;

    FarmMenuSkin(int glyph, int size) {
        this.glyph = glyph;
        this.size = size;
    }

    public Component title(Player player, int slots, String text) {
        if (slots != size || FarmMenu.missingPack(player)) {
            return Component.text(text, TextColor.color(0x246451));
        }
        return texturedTitle(text);
    }

    Component texturedTitle(String text) {
        // Separate siblings prevent the bitmap font from leaking into the localized heading.
        Component background = Component.text("\uE000" + (char) glyph + "\uE001", TextColor.color(0xFFFFFF))
                .font(Key.key("mlc:farm_menu"));
        Component heading = Component.text(text, TextColor.color(0xFFF3BE))
                .font(Key.key("mlc:farm_text"));
        return Component.empty().decoration(TextDecoration.ITALIC, false).shadowColor(ShadowColor.none())
                .append(background).append(heading);
    }

    /** Only menu-owned icons pass through here. Never mutate a player's input or a trade stack. */
    public static void decorate(ItemMeta meta, Material material) {
        if (meta.hasItemModel()) return;
        String id = switch (material) {
            case GRAY_STAINED_GLASS_PANE -> "blank";
            case ARROW -> "back";
            case GOLD_INGOT -> "purse";
            case DROPPER -> "insert";
            case MAP -> "market";
            case BOOK -> "pages";
            case BARRIER -> "empty";
            case EMERALD -> "sell_box";
            case HOPPER -> "sell_all";
            case SMITHING_TABLE, ANVIL -> "upgrade";
            case NETHER_STAR -> "master";
            case LIGHT_GRAY_STAINED_GLASS_PANE -> "waiting";
            case LIME_DYE -> "done";
            case IRON_BARS -> "locked";
            case GRAY_DYE -> "unknown";
            case LIGHT_BLUE_STAINED_GLASS_PANE -> "float";
            case YELLOW_STAINED_GLASS_PANE -> "hook";
            case LIME_STAINED_GLASS_PANE -> "bait";
            case FISHING_ROD -> "rod";
            default -> null;
        };
        if (id != null) meta.setItemModel(NamespacedKey.fromString("mlc:crops/farm_icon_" + id));
    }
}
