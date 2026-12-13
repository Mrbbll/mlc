package com.mlc.mlcbot.management;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** Main-thread lifecycle for a service that only ticks while it owns work. */
public final class DemandTicker implements AutoCloseable {
    private final JavaPlugin plugin;
    private final Runnable action;
    private BukkitTask task;
    private boolean closed;

    public DemandTicker(JavaPlugin plugin, Runnable action) {
        this.plugin = plugin;
        this.action = action;
    }

    public void setActive(boolean active) {
        if (closed) return;
        if (active && task == null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, action, 1L, 1L);
        } else if (!active && task != null) {
            task.cancel();
            task = null;
        }
    }

    @Override public void close() {
        setActive(false);
        closed = true;
    }
}
