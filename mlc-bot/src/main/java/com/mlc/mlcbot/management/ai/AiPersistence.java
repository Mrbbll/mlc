package com.mlc.mlcbot.management.ai;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/** Main-thread snapshots of persistent AI entities; the file is replaced atomically where supported. */
final class AiPersistence {
    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration data;
    private final String databaseUrl;
    private final Object writeLock = new Object();
    private record Pending(long sequence, String data) { }
    private Pending pendingSnapshot;
    private String lastSubmitted;
    private org.bukkit.scheduler.BukkitTask retry;
    private boolean closed;
    private long issuedSequence, committedSequence;
    private final ExecutorService writes;
    private final boolean ownsExecutor;

    AiPersistence(JavaPlugin plugin) {
        this(plugin, Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "mlc-ai-state"); thread.setDaemon(true); return thread;
        }), true);
    }
    AiPersistence(JavaPlugin plugin, ExecutorService writes) { this(plugin, writes, false); }
    private AiPersistence(JavaPlugin plugin, ExecutorService writes, boolean ownsExecutor) {
        this.writes = writes;
        this.ownsExecutor = ownsExecutor;
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "ai-players.yml");
        this.databaseUrl = "jdbc:sqlite:" + plugin.getDataFolder().toPath().resolve("ai-player-memory.db");
        this.data = new YamlConfiguration();
        try {
            Files.createDirectories(plugin.getDataFolder().toPath());
            try (Connection connection = open(); Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS ai_runtime_snapshot (id INTEGER PRIMARY KEY CHECK(id=1), yaml TEXT NOT NULL)");
                String saved = null;
                try (ResultSet result = statement.executeQuery("SELECT yaml FROM ai_runtime_snapshot WHERE id=1")) {
                    if (result.next()) saved = result.getString(1);
                }
                if (saved != null) data.loadFromString(saved);
                else if (!file.exists()) {
                    Files.writeString(file.toPath(), "# AI runtime state is stored in ai-player-memory.db.\n");
                } else {
                    data.load(file);
                    if (data.isConfigurationSection("players")) {
                        // Preserve the exact original before importing anything.
                        var backup = file.toPath().resolveSibling("ai-players.yml.legacy-" + System.currentTimeMillis() + ".bak");
                        Files.copy(file.toPath(), backup);
                        store(connection, data.saveToString());
                        Files.writeString(file.toPath(), "# AI runtime state is stored in ai-player-memory.db.\n# The original data was preserved in " + backup.getFileName() + ".\n");
                    }
                }
            }
            lastSubmitted = data.saveToString();
        } catch (Exception failure) {
            if (ownsExecutor) writes.shutdownNow();
            throw new IllegalStateException("无法读取或迁移 AI 玩家存档，已停止加载以保护原始数据", failure);
        }
    }
    private Connection open() throws java.sql.SQLException {
        Connection connection = DriverManager.getConnection(databaseUrl);
        try (Statement statement = connection.createStatement()) { statement.execute("PRAGMA busy_timeout=3000"); }
        return connection;
    }
    private static void store(Connection connection, String snapshot) throws java.sql.SQLException {
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO ai_runtime_snapshot(id,yaml) VALUES(1,?) ON CONFLICT(id) DO UPDATE SET yaml=excluded.yaml")) {
            statement.setString(1, snapshot); statement.executeUpdate(); connection.commit();
        } catch (java.sql.SQLException failure) { connection.rollback(); throw failure; }
        finally { connection.setAutoCommit(true); }
    }
    Set<String> names() {
        ConfigurationSection section = data.getConfigurationSection("players");
        return section == null ? Set.of() : Set.copyOf(section.getKeys(false));
    }
    boolean contains(String name) { return data.contains("players." + name.toLowerCase(java.util.Locale.ROOT)); }
    AiGoalManager goals(String name) {
        return AiGoalManager.load(data.getString("players." + name.toLowerCase(java.util.Locale.ROOT) + ".goals"));
    }
    void goals(String name, AiGoalManager goals) {
        data.set("players." + name.toLowerCase(java.util.Locale.ROOT) + ".goals", goals.save());
    }
    void capture(Player player, Location location) {
        String path = "players." + player.getName().toLowerCase(java.util.Locale.ROOT);
        data.set(path + ".name", player.getName());
        setLocation(path + ".location", location);
        setLocation(path + ".respawn", player.getRespawnLocation());
        data.set(path + ".inventory", java.util.Arrays.asList(player.getInventory().getContents()));
        data.set(path + ".level", player.getLevel());
        data.set(path + ".exp", player.getExp());
        data.set(path + ".food", player.getFoodLevel());
        data.set(path + ".saturation", player.getSaturation());
        data.set(path + ".health", Math.max(1.0, player.getHealth()));
    }
    void recordDeath(String name, String damage, String source, long now) {
        String path = "players." + name.toLowerCase(java.util.Locale.ROOT);
        data.set(path + ".health", 20.0);
        data.set(path + ".food", 20);
        data.set(path + ".saturation", 5.0);
        data.set(path + ".last-death.at", now);
        data.set(path + ".last-death.cause", damage);
        data.set(path + ".last-death.source", source);
    }

    com.google.gson.JsonObject lastDeath(String name, long now) {
        String path = "players." + name.toLowerCase(java.util.Locale.ROOT) + ".last-death";
        long at = data.getLong(path + ".at", 0);
        if (at <= 0) return null;
        var death = new com.google.gson.JsonObject();
        death.addProperty("seconds_ago", Math.max(0, now - at) / 1000);
        death.addProperty("cause", data.getString(path + ".cause", "unknown"));
        if (data.contains(path + ".source")) death.addProperty("source", data.getString(path + ".source"));
        death.addProperty("respawned", true);
        death.addProperty("kept_inventory", true);
        return death;
    }

    void remove(String name) { data.set("players." + name.toLowerCase(java.util.Locale.ROOT), null); save(); }
    String name(String key) { return data.getString("players." + key + ".name", key); }
    Location location(String key) { return readLocation("players." + key + ".location"); }
    private void setLocation(String path, Location location) {
        data.set(path, null);
        if (location == null || location.getWorld() == null) return;
        data.set(path + ".world", location.getWorld().getName());
        data.set(path + ".x", location.getX()); data.set(path + ".y", location.getY()); data.set(path + ".z", location.getZ());
        data.set(path + ".yaw", location.getYaw()); data.set(path + ".pitch", location.getPitch());
    }
    private Location readLocation(String path) {
        String name = data.getString(path + ".world");
        World world = name == null ? null : Bukkit.getWorld(name);
        if (world == null) return null;
        return new Location(world, data.getDouble(path + ".x"), data.getDouble(path + ".y"), data.getDouble(path + ".z"),
                (float) data.getDouble(path + ".yaw"), (float) data.getDouble(path + ".pitch"));
    }
    void apply(String key, Player player) {
        String path = "players." + key;
        List<?> items = data.getList(path + ".inventory", List.of());
        ItemStack[] contents = new ItemStack[player.getInventory().getSize()];
        for (int i = 0; i < Math.min(items.size(), contents.length); i++) {
            Object item = items.get(i);
            if (item instanceof ItemStack stack) contents[i] = stack;
        }
        player.getInventory().setContents(contents);
        player.setLevel(data.getInt(path + ".level", 0));
        player.setExp((float) data.getDouble(path + ".exp", 0));
        player.setFoodLevel(data.getInt(path + ".food", 20));
        player.setSaturation((float) data.getDouble(path + ".saturation", 5));
        var max = player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        player.setHealth(Math.min(max == null ? 20 : max.getValue(), Math.max(1, data.getDouble(path + ".health", 20))));
        Location respawn = readLocation(path + ".respawn");
        if (respawn != null && respawn.getWorld() != null) player.setRespawnLocation(respawn, true);
    }
    long defeatCooldown(String name) {
        return data.getLong("players." + name.toLowerCase(java.util.Locale.ROOT) + ".defeat-cooldown-until", 0);
    }
    void defeatCooldown(String name, long until) {
        data.set("players." + name.toLowerCase(java.util.Locale.ROOT) + ".defeat-cooldown-until", until);
    }
    boolean mode(String name, String key, boolean fallback) {
        return data.getBoolean("players." + name.toLowerCase(java.util.Locale.ROOT) + ".modes." + key, fallback);
    }
    void modes(String name, boolean autoEat, boolean collectDrops, boolean selfDefense, boolean stay) {
        String base = "players." + name.toLowerCase(java.util.Locale.ROOT) + ".modes.";
        data.set(base + "auto-eat", autoEat); data.set(base + "collect-drops", collectDrops);
        data.set(base + "self-defense", selfDefense); data.set(base + "stay", stay);
    }
    void save() {
        String snapshot = data.saveToString();
        synchronized (writeLock) {
            if (closed) return;
            if (snapshot.equals(lastSubmitted)) {
                if (pendingSnapshot != null) submit(pendingSnapshot);
                return;
            }
            lastSubmitted = snapshot;
            submit(new Pending(++issuedSequence, snapshot));
        }
    }

    // The shared writer is single threaded. Only the newest failed snapshot needs a retry.
    private void submit(Pending next) {
        pendingSnapshot = null;
        try {
            writes.execute(() -> writeSnapshot(next));
        } catch (java.util.concurrent.RejectedExecutionException failure) {
            failed(next);
            plugin.getLogger().warning("AI 存储队列已满，最新状态尚未写入");
        }
    }

    private void failed(Pending snapshot) {
        if (snapshot.sequence() != issuedSequence || snapshot.sequence() <= committedSequence) return;
        pendingSnapshot = snapshot;
        if (closed || retry != null || !plugin.isEnabled()) return;
        // The final removal may have stopped all entity ticks before this asynchronous write failed.
        try {
            retry = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                synchronized (writeLock) {
                    retry = null;
                    if (!closed && pendingSnapshot != null) submit(pendingSnapshot);
                }
            }, 600L);
        } catch (org.bukkit.plugin.IllegalPluginAccessException ignored) {
            // Plugin shutdown will flush pendingSnapshot.
        }
    }

    private void writeSnapshot(Pending snapshot) {
        try (Connection connection = open()) {
            store(connection, snapshot.data());
            synchronized (writeLock) {
                committedSequence = Math.max(committedSequence, snapshot.sequence());
                if (pendingSnapshot != null && pendingSnapshot.sequence() <= committedSequence) pendingSnapshot = null;
            }
        } catch (Exception failure) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "保存 AI 玩家 SQLite 状态失败", failure);
            synchronized (writeLock) {
                failed(snapshot);
            }
        }
    }
    void close() {
        synchronized (writeLock) {
            closed = true;
            if (retry != null) retry.cancel();
            retry = null;
            if (pendingSnapshot != null) {
                Pending snapshot = pendingSnapshot;
                try { writes.execute(() -> writeSnapshot(snapshot)); pendingSnapshot = null; }
                catch (java.util.concurrent.RejectedExecutionException failure) {
                    plugin.getLogger().severe("关闭时 AI 状态未能进入存储队列");
                }
            }
        }
        if (!ownsExecutor) return;
        writes.shutdown();
        try {
            if (!writes.awaitTermination(15, TimeUnit.SECONDS)) plugin.getLogger().severe("AI 玩家状态队列未在关闭期限内写完");
        } catch (InterruptedException failure) { Thread.currentThread().interrupt(); }
    }
}
