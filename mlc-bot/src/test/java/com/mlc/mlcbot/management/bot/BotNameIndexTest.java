package com.mlc.mlcbot.management.bot;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BotNameIndexTest {
    @Test void namesAreCaseInsensitiveAndCleanedUp() {
        Map<String, Object> names = new HashMap<>();
        Object bot = new Object();
        BotNameIndex.add(names, "Alex_Bot", bot);
        assertSame(bot, names.get("alex_bot"));
        BotNameIndex.remove(names, "ALEX_BOT", bot);
        assertTrue(names.isEmpty());
    }
    @Test void doesNotOverwriteOrRemoveAnotherPlayer() {
        Map<String, Object> names = new HashMap<>();
        Object bot = new Object(), real = new Object();
        BotNameIndex.add(names, "Alex", bot);
        assertThrows(IllegalStateException.class, () -> BotNameIndex.add(names, "alex", real));
        names.put("alex", real);
        BotNameIndex.remove(names, "Alex", bot);
        assertSame(real, names.get("alex"));
    }
    @Test void onlyListedBotsReceiveListedAction() {
        assertTrue(BotManager.profileActions(true).contains(Action.UPDATE_LISTED));
        assertFalse(BotManager.profileActions(false).contains(Action.UPDATE_LISTED));
    }
}
