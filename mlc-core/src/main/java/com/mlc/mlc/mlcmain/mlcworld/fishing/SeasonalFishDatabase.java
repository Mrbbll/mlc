package com.mlc.mlc.mlcmain.mlcworld.fishing;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 季节性钓鱼图鉴与捕获记录 SQLite 存储（独立数据库 {@code plugins/mlc/farm/fishing_data.db}）。
 */
public final class SeasonalFishDatabase {
    public record CodexEntry(String fishId, int caughtCount, double bestLengthCm, long firstCaughtAt) {
    }

    public record ServerRecord(String fishId, String holderUuid, String holderName, double bestLengthCm, long caughtAt) {
    }

    private final File dbFile;
    private final Logger logger;
    private final ExecutorService writer;
    private Connection connection;

    public SeasonalFishDatabase(File dbFile, Logger logger) {
        this.dbFile = dbFile;
        this.logger = logger;
        this.writer = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "mlc-seasonal-fish-db");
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
                    CREATE TABLE IF NOT EXISTS seasonal_fish_codex (
                        player_uuid TEXT NOT NULL,
                        fish_id TEXT NOT NULL,
                        caught_count INTEGER NOT NULL DEFAULT 0,
                        best_length_cm REAL NOT NULL DEFAULT 0.0,
                        first_caught_at INTEGER NOT NULL,
                        PRIMARY KEY (player_uuid, fish_id)
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS seasonal_fish_records (
                        fish_id TEXT PRIMARY KEY,
                        holder_uuid TEXT NOT NULL,
                        holder_name TEXT NOT NULL,
                        best_length_cm REAL NOT NULL,
                        caught_at INTEGER NOT NULL
                    )
                    """);
        }
    }

    public synchronized Map<String, CodexEntry> loadPlayerCodex(UUID playerUuid) throws SQLException {
        if (connection == null || connection.isClosed()) {
            return Collections.emptyMap();
        }
        Map<String, CodexEntry> map = new LinkedHashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT fish_id, caught_count, best_length_cm, first_caught_at FROM seasonal_fish_codex WHERE player_uuid = ?")) {
            ps.setString(1, playerUuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String fid = rs.getString(1);
                    map.put(fid, new CodexEntry(fid, rs.getInt(2), rs.getDouble(3), rs.getLong(4)));
                }
            }
        }
        return map;
    }

    public void recordCatchAsync(UUID playerUuid, String fishId, double lengthCm, long nowMillis) {
        writer.execute(() -> {
            try {
                recordCatchSync(playerUuid, fishId, lengthCm, nowMillis);
            } catch (SQLException e) {
                if (logger != null) {
                    logger.log(Level.WARNING, "[mlcworld-fish] 写入图鉴记录失败: " + fishId, e);
                }
            }
        });
    }

    public synchronized void recordCatchSync(UUID playerUuid, String fishId, double lengthCm, long nowMillis) throws SQLException {
        if (connection == null || connection.isClosed()) {
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO seasonal_fish_codex (player_uuid, fish_id, caught_count, best_length_cm, first_caught_at)
                VALUES (?, ?, 1, ?, ?)
                ON CONFLICT(player_uuid, fish_id) DO UPDATE SET
                    caught_count = caught_count + 1,
                    best_length_cm = MAX(best_length_cm, excluded.best_length_cm)
                """)) {
            ps.setString(1, playerUuid.toString());
            ps.setString(2, fishId);
            ps.setDouble(3, lengthCm);
            ps.setLong(4, nowMillis);
            ps.executeUpdate();
        }
    }

    public synchronized Map<String, ServerRecord> loadAllServerRecords() throws SQLException {
        if (connection == null || connection.isClosed()) {
            return Collections.emptyMap();
        }
        Map<String, ServerRecord> map = new LinkedHashMap<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT fish_id, holder_uuid, holder_name, best_length_cm, caught_at FROM seasonal_fish_records")) {
            while (rs.next()) {
                String fid = rs.getString(1);
                map.put(fid, new ServerRecord(fid, rs.getString(2), rs.getString(3), rs.getDouble(4), rs.getLong(5)));
            }
        }
        return map;
    }

    public void upsertServerRecordAsync(ServerRecord rec) {
        writer.execute(() -> {
            try {
                upsertServerRecordSync(rec);
            } catch (SQLException e) {
                if (logger != null) {
                    logger.log(Level.WARNING, "[mlcworld-fish] 写入全服鱼王纪录失败: " + rec.fishId(), e);
                }
            }
        });
    }

    public synchronized boolean upsertServerRecordSync(ServerRecord rec) throws SQLException {
        if (connection == null || connection.isClosed()) {
            return false;
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO seasonal_fish_records (fish_id, holder_uuid, holder_name, best_length_cm, caught_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(fish_id) DO UPDATE SET
                    holder_uuid = excluded.holder_uuid,
                    holder_name = excluded.holder_name,
                    best_length_cm = excluded.best_length_cm,
                    caught_at = excluded.caught_at
                WHERE excluded.best_length_cm > seasonal_fish_records.best_length_cm
                """)) {
            ps.setString(1, rec.fishId());
            ps.setString(2, rec.holderUuid());
            ps.setString(3, rec.holderName());
            ps.setDouble(4, rec.bestLengthCm());
            ps.setLong(5, rec.caughtAt());
            return ps.executeUpdate() > 0;
        }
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
