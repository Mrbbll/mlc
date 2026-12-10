package com.mlc.mlcstyte;

import com.mlc.mlcstyte.chatmanager.formattermanager;
import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.milkbowl.vault.chat.Chat;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.event.server.ServiceUnregisterEvent;
import org.bukkit.persistence.PersistentDataType;

/**
 * Chat listener that applies Vault-based formatting via Paper's modern AsyncChatEvent.
 * Ported from VaultChatFormatter and modernized for Adventure Components.
 */
public class StyteChatListener implements Listener {
    private static final NamespacedKey BOT_KEY = Objects.requireNonNull(NamespacedKey.fromString("mlc:bot"));
    private final formattermanager chatEffects;

    public StyteChatListener(formattermanager chatEffects) {
        this.chatEffects = chatEffects;
    }

    /**
     * Set a custom renderer that builds the formatted chat Component using
     * Vault prefix/suffix and the configured format pattern.
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onAsyncChat(AsyncChatEvent event) {
        Player speaker = event.getPlayer();
        formattermanager.Selection selection = chatEffects.selection(speaker.getUniqueId());
        boolean isBot = Byte.valueOf((byte) 1).equals(
                speaker.getPersistentDataContainer().get(BOT_KEY, PersistentDataType.BYTE));

        Component prefix = Component.empty();
        Component suffix = Component.empty();
        Chat chat = MlcStyte.vaultChat;
        if (!isBot && chat != null && event.isAsynchronous() && !Bukkit.isPrimaryThread()) {
            try {
                prefix = StyteFormatter.toComponent(chat.getPlayerPrefix(speaker));
                suffix = StyteFormatter.toComponent(chat.getPlayerSuffix(speaker));
            } catch (RuntimeException ignored) {
                prefix = Component.empty();
                suffix = Component.empty();
            }
        }
        Component resolvedPrefix = prefix;
        Component resolvedSuffix = suffix;

        event.renderer(ChatRenderer.viewerUnaware((
                source ,sourceDisplayName,message)->{
                    Component name = Component.text(source.getName());
                    Component displayName = sourceDisplayName == null ? name : sourceDisplayName;
                    return StyteFormatter.buildFormat(
                            speaker,
                            resolvedPrefix,
                            name,
                            resolvedSuffix,
                            selection.message().apply(message),
                            selection.name().apply(displayName)
                    );
                }
            )
        );
    }

    /**
     * Refresh Vault Chat when a new service is registered.
     */
    @EventHandler
    public void onServiceRegister(ServiceRegisterEvent event) {
        if (event.getProvider().getService() == Chat.class) {
            MlcStyte.refreshVault();
        }
    }

    /**
     * Refresh Vault Chat when a service is unregistered.
     */
    @EventHandler
    public void onServiceUnregister(ServiceUnregisterEvent event) {
        if (event.getProvider().getService() == Chat.class) {
            MlcStyte.refreshVault();
        }
    }
}
