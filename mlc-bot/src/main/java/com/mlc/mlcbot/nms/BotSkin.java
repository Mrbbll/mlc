package com.mlc.mlcbot.nms;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import java.util.UUID;

public record BotSkin(String texture, String signature) {
    public static final BotSkin DEFAULT = new BotSkin(null, null);
    public static final BotSkin AI_DEFAULT = loadAiSkin();

    private static BotSkin loadAiSkin() {
        try (var stream = BotSkin.class.getResourceAsStream("/ai-default-skin.json")) {
            if (stream == null) throw new IllegalStateException("Missing bundled AI skin");
            var json = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            String value = json.get("value").getAsString();
            String signature = json.get("signature").getAsString();
            if (value.isBlank() || signature.isBlank()) throw new IllegalStateException("Invalid bundled AI skin");
            return new BotSkin(value, signature);
        } catch (java.io.IOException e) { throw new IllegalStateException("Cannot read bundled AI skin", e); }
    }

    public static BotSkin from(PlayerProfile profile) {
        return profile.getProperties().stream()
                .filter(property -> property.getName().equals("textures"))
                .map(property -> new BotSkin(property.getValue(), property.getSignature()))
                .findFirst().orElse(DEFAULT);
    }

    GameProfile profile(String name) {
        if (texture == null) return new GameProfile(UUID.randomUUID(), name);
        return new GameProfile(UUID.randomUUID(), name,
                new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", texture, signature))));
    }
}
