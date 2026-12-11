package com.mlc.mlcbot.management.ai;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;

/** Loads embedded players before synchronous third-party permission checks. */
final class AiPermissionUsers {
    private final UserManager users;
    private final Logger logger;
    private final Map<UUID, Entry> entries = new HashMap<>();
    private static final class Entry {
        CompletableFuture<User> loading;
        long retryAfter;
        boolean cleanupOnComplete;
        boolean owned;
    }
    AiPermissionUsers(LuckPerms api, Logger logger) { this.users = api.getUserManager(); this.logger = logger; }

    // Called on the server thread. The future never blocks this thread.
    boolean ready(UUID id, String name, long now) {
        Entry entry = entries.computeIfAbsent(id, ignored -> new Entry());
        if (users.getUser(id) != null) return true;
        if (entry.loading == null && now >= entry.retryAfter) {
            try {
                CompletableFuture<User> future = users.loadUser(id, name);
                entry.loading = future;
                entry.owned = true;
                future.whenComplete((user, failure) -> {
                    synchronized (entry) {
                        if (entry.cleanupOnComplete && user != null) users.cleanupUser(user);
                        if (failure != null) logger.warning("AI 玩家 " + name + " 的 LuckPerms 数据加载失败: " + failure.getMessage());
                    }
                });
            } catch (RuntimeException failure) {
                entry.retryAfter = now + 5000;
                logger.warning("AI 玩家 " + name + " 的 LuckPerms 数据加载失败: " + failure.getMessage());
            }
        }
        if (entry.loading != null && entry.loading.isDone()) {
            if (entry.loading.isCompletedExceptionally() || entry.loading.isCancelled()) entry.retryAfter = now + 5000;
            entry.loading = null;
        }
        return users.getUser(id) != null;
    }
    void release(UUID id) {
        Entry entry = entries.remove(id);
        if (entry == null) return;
        synchronized (entry) {
            if (!entry.owned) return;
            // A still-loading user is cleaned up by its completion callback.
            if (entry.loading != null && !entry.loading.isDone()) entry.cleanupOnComplete = true;
            else {
                User user = users.getUser(id);
                if (user != null) users.cleanupUser(user);
            }
        }
    }
}
