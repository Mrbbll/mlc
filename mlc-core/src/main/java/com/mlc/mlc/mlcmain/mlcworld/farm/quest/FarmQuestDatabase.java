package com.mlc.mlc.mlcmain.mlcworld.farm.quest;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 季节委托完成记录与玩家累计统计 SQLite 存储（{@code plugins/mlc/farm/quest_data.db}）。
 */
public final class FarmQuestDatabase {
    public record PlayerQuestStats(int totalCompleted, double totalEarned) {
        public static final PlayerQuestStats EMPTY = new PlayerQuestStats(0, 0.0);
    }

    private final File dbFile;
    private final Logger logger;
    private final ExecutorService writer;
    private Connection connection;

    public FarmQuestDatabase(File dbFile, Logger logger) {
        this.dbFile = dbFile;
        this.logger = logger;
        this.writer = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "mlc-farm-quest-db");
            t.setDaemon(true);
            return t;
        });
    }

    public synchronized void init() throws SQLException {
        File parent = dbFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC driver missing", e);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA synchronous=NORMAL");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS farm_quest_claims (
                        epoch_day INTEGER NOT NULL,
                        slot_index INTEGER NOT NULL,
                        player_uuid TEXT NOT NULL,
                        completed_at INTEGER NOT NULL,
                        PRIMARY KEY (epoch_day, slot_index, player_uuid)
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS farm_quest_stats (
                        player_uuid TEXT PRIMARY KEY,
                        total_completed INTEGER NOT NULL DEFAULT 0,
                        total_earned REAL NOT NULL DEFAULT 0.0
                    )
                    """);
        }
    }

    public synchronized Set<Integer> loadCompletedSlots(long epochDay, UUID playerUuid) throws SQLException {
        if (connection == null || connection.isClosed()) {
            return Collections.emptySet();
        }
        Set<Integer> result = new HashSet<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot_index FROM farm_quest_claims WHERE epoch_day = ? AND player_uuid = ?")) {
            ps.setLong(1, epochDay);
            ps.setString(2, playerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getInt(1));
                }
            }
        }
        return result;
    }

    public synchronized PlayerQuestStats loadStats(UUID playerUuid) throws SQLException {
        if (connection == null || connection.isClosed()) {
            return PlayerQuestStats.EMPTY;
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT total_completed, total_earned FROM farm_quest_stats WHERE player_uuid = ?")) {
            ps.setString(1, playerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new PlayerQuestStats(rs.getInt(1), rs.getDouble(2));
                }
            }
        }
        return PlayerQuestStats.EMPTY;
    }

    public void recordCompletionAsync(long epochDay, int slotIndex, UUID playerUuid, double reward, long nowMillis) {
        writer.execute(() -> {
            try {
                recordCompletionSync(epochDay, slotIndex, playerUuid, reward, nowMillis);
            } catch (SQLException e) {
                if (logger != null) {
                    logger.log(Level.WARNING, "[mlcworld-quest] 写入委托完成记录失败", e);
                }
            }
        });
    }

    public synchronized boolean recordCompletionSync(long epochDay, int slotIndex, UUID playerUuid,
                                                     double reward, long nowMillis) throws SQLException {
        if (connection == null || connection.isClosed()) {
            return false;
        }
        int inserted;
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT OR IGNORE INTO farm_quest_claims (epoch_day, slot_index, player_uuid, completed_at)
                VALUES (?, ?, ?, ?)
                """)) {
            ps.setLong(1, epochDay);
            ps.setInt(2, slotIndex);
            ps.setString(3, playerUuid.toString());
            ps.setLong(4, nowMillis);
            inserted = ps.executeUpdate();
        }
        if (inserted <= 0) {
            return false;
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO farm_quest_stats (player_uuid, total_completed, total_earned)
                VALUES (?, 1, ?)
                ON CONFLICT(player_uuid) DO UPDATE SET
                    total_completed = total_completed + 1,
                    total_earned = total_earned + excluded.total_earned
                """)) {
            ps.setString(1, playerUuid.toString());
            ps.setDouble(2, reward);
            ps.executeUpdate();
        }
        return true;
    }

    public void shutdown() {
        writer.shutdown();
        try {
            writer.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (this) {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                }
                connection = null;
            }
        }
    }
}
