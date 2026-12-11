package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class AiToolCallTest {
    @Test void parsesChatAndMovementInOneModelResponse() {
        var message = JsonParser.parseString("""
                {"tool_calls":[
                    {"function":{"name":"chat_reply","arguments":"{\\"messages\\":[\\"我来了\\"]}"}},
                    {"function":{"name":"move_to_target","arguments":"{\\"target_type\\":\\"PLAYER\\",\\"identifier\\":\\"Alex\\"}"}}
                ]}
                """).getAsJsonObject();
        var intents = AiPlayers.parseIntents(message);
        assertEquals(2, intents.size());
        assertEquals("chat_reply", intents.get(0).name());
        assertEquals("move_to_target", intents.get(1).name());
        assertEquals("Alex", intents.get(1).arguments().get("identifier").getAsString());
    }
}
