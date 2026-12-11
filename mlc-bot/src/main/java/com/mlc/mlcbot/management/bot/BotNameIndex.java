package com.mlc.mlcbot.management.bot;

import java.lang.reflect.Field;
import java.util.Locale;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

/** Makes selected embedded players addressable by vanilla commands without logging them in. */
final class BotNameIndex {
    private final Map<String, ServerPlayer> byName;

    BotNameIndex(PlayerList list) {
        this(nameMap(list));
    }
    BotNameIndex(Map<String, ServerPlayer> byName) { this.byName = byName; }

    void add(ServerPlayer player) {
        add(byName, player.getGameProfile().name(), player);
    }
    void remove(ServerPlayer player) { remove(byName, player.getGameProfile().name(), player); }
    static <T> void add(Map<String, T> names, String name, T player) {
        T existing = names.putIfAbsent(name.toLowerCase(Locale.ROOT), player);
        if (existing != null && existing != player) throw new IllegalStateException("玩家名称已被占用: " + name);
    }
    static <T> void remove(Map<String, T> names, String name, T player) {
        names.remove(name.toLowerCase(Locale.ROOT), player);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ServerPlayer> nameMap(PlayerList list) {
        try {
            Field field = PlayerList.class.getDeclaredField("playersByName");
            field.setAccessible(true);
            return (Map<String, ServerPlayer>) field.get(list);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("无法访问 Paper 玩家名称索引", failure);
        }
    }
}
