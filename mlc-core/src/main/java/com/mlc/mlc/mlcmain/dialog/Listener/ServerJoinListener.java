package com.mlc.mlc.mlcmain.dialog.Listener;

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import com.mlc.mlc.mlcmain.dialog.ExperienceMode;
import com.mlc.mlc.mlcmain.dialog.Serverjoindialog;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ServerJoinListener implements Listener {
    private final Path directory;
    private final Logger logger;
    private final Map<PlayerConfigurationConnection, Selection> pending = new ConcurrentHashMap<>();

    public ServerJoinListener(JavaPlugin plugin) throws IOException {
        directory = plugin.getDataFolder().toPath().resolve("experience");
        logger = plugin.getLogger();
        ExperienceMode.load(directory);
    }

    private static final class Selection {
        private final CompletableFuture<ExperienceMode> result = new CompletableFuture<>();
        private final ExperienceMode mode;

        Selection(ExperienceMode initial) {
            mode = initial;
        }
    }

    @EventHandler
    void onPlayerConfigure(AsyncPlayerConnectionConfigureEvent event) {
        var connection = event.getConnection();
        UUID id = connection.getProfile().getId();
        if (id == null) return;
        Selection selection = new Selection(ExperienceMode.get(id));
        pending.put(connection, selection);
        var audience = connection.getAudience();
        try {
            selection.result.completeOnTimeout(null, 1, TimeUnit.MINUTES);
            audience.showDialog(Serverjoindialog.forMode(selection.mode));
            ExperienceMode mode = selection.result.join();
            if (!connection.isConnected()) return;
            if (mode == null) {
                connection.disconnect(Component.text("再见 :(", NamedTextColor.RED));
                return;
            }
            try {
                mode.save(directory, id);
            } catch (IOException e) {
                logger.log(Level.SEVERE, "无法保存体验选项 " + id, e);
                connection.disconnect(Component.text("体验设置保存失败，请重试或联系管理员"));
                return;
            }
            audience.closeDialog();
        } finally {
            pending.remove(connection, selection);
        }
    }

    @EventHandler
    void onClose(PlayerConnectionCloseEvent event) {
        pending.forEach((connection, selection) -> {
            if (event.getPlayerUniqueId().equals(connection.getProfile().getId()) && !connection.isConnected()) {
                selection.result.complete(null);
            }
        });
    }

    @EventHandler
    void onHandleDialog(PlayerCustomClickEvent event) {
        if (!(event.getCommonConnection() instanceof PlayerConfigurationConnection connection)) return;
        Selection selection = pending.get(connection);
        if (selection == null || selection.result.isDone()) return;
        var key = event.getIdentifier();
        if (key.equals(Serverjoindialog.EXIT)) {
            selection.result.complete(null);
        } else if (key.equals(Serverjoindialog.AGREE)) {
            var response = event.getDialogResponseView();
            String value = response == null ? null : response.getText(Serverjoindialog.TESTING);
            if (Serverjoindialog.OPT_IN.equals(value)) selection.result.complete(ExperienceMode.PLUGIN);
            else if (Serverjoindialog.OPT_OUT.equals(value)) selection.result.complete(ExperienceMode.TECHNICAL);
            else connection.getAudience().showDialog(Serverjoindialog.forMode(selection.mode));
        }
    }
}
