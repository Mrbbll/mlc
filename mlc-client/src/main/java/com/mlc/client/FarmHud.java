package com.mlc.client;

import com.mlc.common.ClientProtocol.FarmVitals;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudStatusBarHeightRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;

final class FarmHud {
    private static final Identifier STAMINA = Identifier.parse("mlc:stamina");
    private static final Identifier MANA = Identifier.parse("mlc:mana");
    private static final FontDescription FONT = new FontDescription.Resource(Identifier.parse("mlc:farm_hud"));
    private static final int ICONS = 10;
    private static final Component[] GLYPHS = new Component[6];
    private static FarmVitals state = FarmVitals.HIDDEN;

    static void register() {
        for (int i = 0; i < GLYPHS.length; i++) {
            GLYPHS[i] = Component.literal(Character.toString(0xE300 + i)).withStyle(style -> style.withFont(FONT));
        }
        HudElementRegistry.attachElementAfter(VanillaHudElements.HEALTH_BAR, STAMINA,
                (graphics, delta) -> draw(graphics, true));
        HudElementRegistry.attachElementAfter(VanillaHudElements.FOOD_BAR, MANA,
                (graphics, delta) -> draw(graphics, false));
        HudStatusBarHeightRegistry.addLeft(STAMINA, player -> visible() ? 10 : 0);
        HudStatusBarHeightRegistry.addRight(MANA, player -> visible() ? 10 : 0);
    }

    static void update(FarmVitals next) { state = next; }
    static void clear() { state = FarmVitals.HIDDEN; }

    private static boolean visible() {
        Minecraft mc = Minecraft.getInstance();
        return state.visible() && mc.player != null && mc.getCameraEntity() == mc.player
                && mc.gameMode != null && mc.gameMode.canHurtPlayer() && !mc.player.isDeadOrDying();
    }

    private static void draw(GuiGraphicsExtractor graphics, boolean left) {
        if (!visible()) return;
        int x = graphics.guiWidth() / 2 + (left ? -91 : 10);
        int y = graphics.guiHeight() - HudStatusBarHeightRegistry.getHeight(left ? STAMINA : MANA);
        // Mana is a visual placeholder until gameplay is enabled.
        int units = left ? (int) Math.ceil((double) state.stamina() * (2 * ICONS) / state.maximum()) : 2 * ICONS;
        for (int i = 0; i < ICONS; i++) {
            int fill = Math.clamp(units - 2 * i, 0, 2);
            int offset = (left ? i : ICONS - 1 - i) * 8;
            graphics.text(Minecraft.getInstance().font, GLYPHS[(left ? 0 : 3) + fill], x + offset, y, 0xffffffff, false);
        }
    }
}
