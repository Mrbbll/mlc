package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.model.user.User;
import net.luckperms.api.model.user.UserManager;
import org.junit.jupiter.api.Test;

class AiPermissionUsersTest {
    @Test void waitsWithoutBlockingAndReleasesLoadedUser() {
        LuckPerms api = mock(LuckPerms.class);
        UserManager users = mock(UserManager.class);
        User user = mock(User.class);
        UUID id = UUID.randomUUID();
        CompletableFuture<User> future = new CompletableFuture<>();
        when(api.getUserManager()).thenReturn(users);
        when(users.loadUser(id, "Bot")).thenReturn(future);
        AiPermissionUsers bridge = new AiPermissionUsers(api, Logger.getAnonymousLogger());
        assertFalse(bridge.ready(id, "Bot", 0));
        assertFalse(bridge.ready(id, "Bot", 1));
        verify(users, times(1)).loadUser(id, "Bot");
        when(users.getUser(id)).thenReturn(user);
        future.complete(user);
        assertTrue(bridge.ready(id, "Bot", 2));
        bridge.release(id);
        verify(users).cleanupUser(user);
    }
    @Test void cleansUpIfBotIsRemovedBeforeLoadCompletes() {
        LuckPerms api = mock(LuckPerms.class);
        UserManager users = mock(UserManager.class);
        User user = mock(User.class);
        UUID id = UUID.randomUUID();
        CompletableFuture<User> future = new CompletableFuture<>();
        when(api.getUserManager()).thenReturn(users);
        when(users.loadUser(id, "Bot")).thenReturn(future);
        AiPermissionUsers bridge = new AiPermissionUsers(api, Logger.getAnonymousLogger());
        assertFalse(bridge.ready(id, "Bot", 0));
        bridge.release(id);
        future.complete(user);
        verify(users, times(1)).cleanupUser(user);
    }
}
