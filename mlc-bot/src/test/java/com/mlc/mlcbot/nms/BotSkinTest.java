package com.mlc.mlcbot.nms;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BotSkinTest {
    @Test void bundledAiSkinHasSignedSlimTexture() {
        BotSkin skin = BotSkin.AI_DEFAULT;
        assertNotNull(skin.signature());
        assertFalse(skin.signature().isBlank());
        var json = JsonParser.parseString(new String(Base64.getDecoder().decode(skin.texture()), StandardCharsets.UTF_8)).getAsJsonObject();
        var texture = json.getAsJsonObject("textures").getAsJsonObject("SKIN");
        assertTrue(texture.get("url").getAsString().endsWith("317d884b8c4357a41a87855f1dec416df5105e53fd87e283d974ad382a5182a1"));
        assertEquals("slim", texture.getAsJsonObject("metadata").get("model").getAsString());
    }
}
