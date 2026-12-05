package com.mlc.mlcbot.nms;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import java.util.UUID;

public record BotSkin(String texture, String signature) {
    public static final BotSkin DEFAULT = new BotSkin(null, null);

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
