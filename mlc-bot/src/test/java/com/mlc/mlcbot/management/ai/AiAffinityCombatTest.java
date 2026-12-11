package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class AiAffinityCombatTest {
    @Test void suppliesCauseTargetAffinityAndInterruptedTask() {
        UUID id = UUID.randomUUID();
        var context = new AiAffinityCombat(id, "Alex", "CHOP_WOOD id=123").snapshot(30);
        assertEquals("LOW_AFFINITY_AUTOMATIC_ATTACK", context.get("reason").getAsString());
        assertEquals(id.toString(), context.get("target_id").getAsString());
        assertEquals("Alex", context.get("target_name").getAsString());
        assertEquals(30, context.get("affinity").getAsInt());
        assertEquals("CHOP_WOOD id=123", context.get("interrupted_task").getAsString());
        assertTrue(context.get("explanation").getAsString().contains("交战"));
    }
}
