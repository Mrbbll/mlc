package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class AiPromptAssemblerTest {
    @Test void summarizesNearestFacilitiesAndKeepsTheirOriginalIdsWithoutCoordinates() {
        var blocks = List.of(
                new AiPerception.BlockSeen("CHEST", 10, 64, 1, 10, "EAST", true),
                new AiPerception.BlockSeen("CRAFTING_TABLE", 2, 64, 0, 2, "EAST", true),
                new AiPerception.BlockSeen("CHEST", 3, 64, 1, 3, "EAST", true, true));
        var snapshot = new AiPerception.Snapshot("Bot",20,20,20,"AIR","AIR",List.of(),"PLAINS","DAY",false,"IDLE",
                List.of(),blocks,"world",0,64,0,36,List.of(),List.of(),300,false,false,true,0,0);
        var root = JsonParser.parseString(AiPromptAssembler.snapshot(snapshot, false)).getAsJsonObject();
        var surroundings = root.getAsJsonObject("surroundings");
        assertEquals("OBSTRUCTED", surroundings.get("overhead").getAsString());
        var facilities = surroundings.getAsJsonArray("nearby_facilities");
        assertEquals("b1", facilities.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("b2", facilities.get(1).getAsJsonObject().get("id").getAsString());
        assertFalse(facilities.get(1).getAsJsonObject().has("x"));
        assertTrue(facilities.get(1).getAsJsonObject().get("underwater").getAsBoolean());
        assertEquals("SOUTH", root.getAsJsonObject("self").get("facing").getAsString());
        assertEquals(0, root.getAsJsonObject("self").get("yaw_degrees").getAsFloat());
        assertEquals("b0", surroundings.getAsJsonArray("notable_blocks").get(0).getAsJsonObject().get("id").getAsString());
    }
}
