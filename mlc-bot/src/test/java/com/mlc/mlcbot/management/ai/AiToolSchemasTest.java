package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

class AiToolSchemasTest {
    @Test void privacyRemovesCoordinateChoiceAndReplacesRedundantActions() {
        var tools = AiToolSchemas.buildTools(false);
        assertTrue(AiToolSchemas.ALL_TOOLS.contains("build_shelter"));
        assertTrue(AiToolSchemas.ALL_TOOLS.contains("interact_block"));
        assertFalse(AiToolSchemas.ALL_TOOLS.contains("start_survival_task"));
        JsonObject move = null;
        for (var e : tools) {
            var function = e.getAsJsonObject().getAsJsonObject("function");
            if ("move_to_target".equals(function.get("name").getAsString())) move = function;
        }
        assertNotNull(move);
        assertFalse(move.toString().contains("COORDS"));
        assertTrue(AiToolSchemas.buildTools(true).toString().contains("COORDS"));
    }
}
