package com.mlc.mlc.combat;

import com.mlc.mlc.Mlc;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mlc.mlc.Mlc.instance;

/** 铁砧属性刻印：4 色核心打在武器上赋予攻击类型，打在头盔上赋予防御类型；已有属性不可覆盖。 */
public final class AttributeCoreAnvilListener implements Listener {
    private static final int ANVIL_XP_COST = 5;
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private final NamespacedKey coreKey;

    private enum CoreColor {
        RED(CombatTypes.Attack.EXPLOSIVE, CombatTypes.Defense.LIGHT, "mlc:red", "<#ff595e>"),
        YELLOW(CombatTypes.Attack.PIERCING, CombatTypes.Defense.HEAVY, "mlc:yellow", "<#ffd166>"),
        BLUE(CombatTypes.Attack.MYSTIC, CombatTypes.Defense.SPECIAL, "mlc:blue", "<#4cc9f0>"),
        PURPLE(CombatTypes.Attack.SONIC, CombatTypes.Defense.ELASTIC, "mlc:purple", "<#c77dff>");

        private final CombatTypes.Attack attack;
        private final CombatTypes.Defense defense;
        private final String tooltipStyle;
        private final String colorTag;

        CoreColor(CombatTypes.Attack attack, CombatTypes.Defense defense, String tooltipStyle, String colorTag) {
            this.attack = attack;
            this.defense = defense;
            this.tooltipStyle = tooltipStyle;
            this.colorTag = colorTag;
        }

        static CoreColor parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            try {
                return CoreColor.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }

    public AttributeCoreAnvilListener() {
        this.coreKey = new NamespacedKey(instance, "attribute_core");
    }

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        AnvilInventory inventory = event.getInventory();
        ItemStack base = inventory.getFirstItem();
        ItemStack catalyst = inventory.getSecondItem();
        if (base == null || base.getType().isAir() || base.getAmount() != 1) return;
        if (catalyst == null || catalyst.getType().isAir() || !catalyst.hasItemMeta()) return;

        CoreColor core = CoreColor.parse(
                catalyst.getItemMeta().getPersistentDataContainer().get(coreKey, PersistentDataType.STRING));
        if (core == null) return;

        boolean weapon = isWeapon(base.getType());
        boolean helmet = isHelmet(base.getType());
        if (!weapon && !helmet) {
            event.setResult(null);
            return;
        }

        ItemStack result = base.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();

        if (weapon) {
            // 已有非 NONE 攻击属性时永久锁定，不可覆盖。
            if (hasLockedAttack(pdc)) {
                event.setResult(null);
                return;
            }
            pdc.set(Mlc.attackType, PersistentDataType.STRING, core.attack.name());
            appendLoreLine(meta, Mlc.miniMessage.deserialize("<!i><#aab8b0>攻击类型：" + core.colorTag + core.attack.displayName()));
        } else {
            // 已有非 NONE 防御属性时永久锁定，不可覆盖。
            if (hasLockedDefense(pdc)) {
                event.setResult(null);
                return;
            }
            pdc.set(Mlc.defenseType, PersistentDataType.STRING, core.defense.name());
            appendLoreLine(meta, Mlc.miniMessage.deserialize("<!i><#aab8b0>防御类型：" + core.colorTag + core.defense.displayName()));
        }
        meta.setTooltipStyle(NamespacedKey.fromString(core.tooltipStyle));

        AnvilView view = event.getView();
        String rename = view.getRenameText();
        if (rename != null && !rename.isBlank()) {
            String currentPlain = PLAIN.serialize(base.effectiveName());
            if (!rename.equals(currentPlain)) {
                meta.displayName(Component.text(rename));
            }
        }

        result.setItemMeta(meta);
        view.setRepairCost(ANVIL_XP_COST);
        view.setRepairItemCountCost(1);
        event.setResult(result);
    }

    private static boolean hasLockedAttack(PersistentDataContainer pdc) {
        String existing = pdc.get(Mlc.attackType, PersistentDataType.STRING);
        if (existing == null || existing.isBlank()) return false;
        try {
            return CombatTypes.Attack.valueOf(existing.trim().toUpperCase(Locale.ROOT)) != CombatTypes.Attack.NONE;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static boolean hasLockedDefense(PersistentDataContainer pdc) {
        String existing = pdc.get(Mlc.defenseType, PersistentDataType.STRING);
        if (existing == null || existing.isBlank()) return false;
        try {
            return CombatTypes.Defense.valueOf(existing.trim().toUpperCase(Locale.ROOT)) != CombatTypes.Defense.NONE;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static void appendLoreLine(ItemMeta meta, Component line) {
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        lore.add(line);
        meta.lore(lore);
    }

    private static boolean isWeapon(Material material) {
        String name = material.name();
        return name.endsWith("_SWORD")
                || name.endsWith("_AXE")
                || name.endsWith("_SPEAR")
                || material == Material.TRIDENT
                || material == Material.BOW
                || material == Material.CROSSBOW
                || material == Material.MACE;
    }

    private static boolean isHelmet(Material material) {
        return material.name().endsWith("_HELMET");
    }
}
