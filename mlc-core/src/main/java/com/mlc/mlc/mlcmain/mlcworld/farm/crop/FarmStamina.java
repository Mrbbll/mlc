package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.common.ClientProtocol.FarmVitals;
import com.mlc.mlc.ClientHandshake;
import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.mlcworld.MlcWorldConfig.StaminaConfig;
import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-authoritative. Only successful actions write the player's persistent snapshot. */
final class FarmStamina {
    private final FarmService farms;
    private final ClientHandshake bridge;
    private final NamespacedKey snapshot;
    private final Map<UUID, FarmVitals> sent = new HashMap<>();
    private final BukkitTask ticker;

    FarmStamina(JavaPlugin plugin, FarmService farms) {
        this.farms = farms;
        bridge = plugin instanceof Mlc mlc ? mlc.clientHandshake() : null;
        snapshot = new NamespacedKey(plugin, "farm_stamina");
        ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                if (farms.isFarmWorld(player.getWorld()) || sent.containsKey(player.getUniqueId())) sync(player, false);
            }
        }, 20L, 20L);
    }

    static int remaining(long[] data, long now, StaminaConfig cfg) {
        if (data == null || data.length != 2) return cfg.maximum();
        long value = Math.clamp(data[0], 0, cfg.maximum());
        long elapsed = Math.max(0, now - Math.max(0, data[1])) / 1000;
        long ticks = Math.max(0, elapsed - Math.max(1, cfg.delaySeconds()) + 1);
        return (int) Math.min(cfg.maximum(), value + ticks * cfg.perSecond());
    }

    private int current(Player player, long now) {
        long[] data = player.getPersistentDataContainer().get(snapshot, PersistentDataType.LONG_ARRAY);
        return remaining(data, now, farms.config().stamina());
    }

    private boolean active(Player player) {
        return farms.isEnabled() && farms.config().stamina().enabled() && farms.isFarmWorld(player.getWorld())
                && player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR;
    }

    boolean canWork(Player player, int cost) {
        if (cost == 0 || !active(player) || current(player, System.currentTimeMillis()) >= cost) return true;
        player.sendActionBar(Component.text("体力不足，休息片刻再试。", NamedTextColor.YELLOW));
        return false;
    }

    void finish(Player player, int cost, Component feedback) {
        if (cost > 0 && active(player)) {
            long now = System.currentTimeMillis();
            int left = Math.max(0, current(player, now) - cost);
            player.getPersistentDataContainer().set(snapshot, PersistentDataType.LONG_ARRAY, new long[]{left, now});
            sync(player, false);
            if (bridge == null || !bridge.supportsFarmHud(player)) {
                Component text = Component.text("体力 " + left + "/" + farms.config().stamina().maximum(), NamedTextColor.GREEN);
                feedback = feedback == null ? text : feedback.append(Component.text(" · ")).append(text);
            }
        }
        if (feedback != null) player.sendActionBar(feedback);
    }

    void sync(Player player, boolean force) {
        if (bridge == null || !bridge.supportsFarmHud(player)) return;
        FarmVitals state = active(player)
                ? new FarmVitals(true, current(player, System.currentTimeMillis()), farms.config().stamina().maximum())
                : FarmVitals.HIDDEN;
        UUID id = player.getUniqueId();
        if (!force && state.equals(sent.getOrDefault(id, FarmVitals.HIDDEN))) return;
        if (bridge.send(player, state)) {
            if (state.visible()) sent.put(id, state);
            else sent.remove(id);
        }
    }

    void forget(Player player) {
        sent.remove(player.getUniqueId());
    }

    void close() {
        ticker.cancel();
        if (bridge != null) {
            for (UUID id : sent.keySet()) {
                Player player = org.bukkit.Bukkit.getPlayer(id);
                if (player != null && bridge.supportsFarmHud(player)) bridge.send(player, FarmVitals.HIDDEN);
            }
        }
        sent.clear();
    }
}
