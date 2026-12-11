package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class AiSafetyTimingTest {
    @Test void defeatCooldownExpiresAtTheDeadline() {
        assertTrue(AiPlayers.defeatCooldownActive(1_000, 181_000));
        assertTrue(AiPlayers.defeatCooldownActive(180_999, 181_000));
        assertFalse(AiPlayers.defeatCooldownActive(181_000, 181_000));
    }
    @Test void stuckLoggingIsThrottledPerTargetForThirtySeconds() {
        AiBody body = new AiBody(null, null);
        assertTrue(body.allowStuckLog("MOVE:world:1,2,3", 100));
        assertFalse(body.allowStuckLog("MOVE:world:1,2,3", 699));
        assertTrue(body.allowStuckLog("MOVE:world:9,2,3", 101));
        assertTrue(body.allowStuckLog("MOVE:world:1,2,3", 700));
    }
}
