package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code farm_crops} SQLite 持久化（复用 {@code plugins/mlc/farm/farm_data.db}）。
 */
public final class CropDatabase {
    private final HikariDataSource dataSource;
    private final Map<String, CropInstance> byPos = new HashMap<>();

    public CropDatabase(File dbFile) throws SQLException {
        if (dbFile.getParentFile() != null) {
            dbFile.getParentFile().mkdirs();
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbFile.getAbsolutePath());
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(4);
        config.setLeakDetectionThreshold(60_000);
        this.dataSource = new HikariDataSource(config);

        initTable();
        loadAll();
    }

    private void initTable() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_crops (
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        plot_index INTEGER NOT NULL,
                        crop_id TEXT NOT NULL,
                        stage INTEGER NOT NULL,
                        watered INTEGER NOT NULL,
                        planted_day INTEGER NOT NULL,
                        last_grown_day INTEGER NOT NULL,
                        PRIMARY KEY (x, y, z)
                    )
                    """);
        }
    }

    private synchronized void loadAll() throws SQLException {
        byPos.clear();
        String sql = """
                SELECT x, y, z, plot_index, crop_id, stage, watered, planted_day, last_grown_day
                FROM farm_crops
                """;
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                CropInstance crop = new CropInstance(
                        rs.getInt("x"),
                        rs.getInt("y"),
                        rs.getInt("z"),
                        rs.getInt("plot_index"),
                        rs.getString("crop_id"),
                        rs.getInt("stage"),
                        rs.getInt("watered") != 0,
                        rs.getLong("planted_day"),
                        rs.getLong("last_grown_day")
                );
                byPos.put(crop.posKey(), crop);
            }
        }
    }

    public synchronized CropInstance get(int x, int y, int z) {
        return byPos.get(CropInstance.keyOf(x, y, z));
    }

    public synchronized Collection<CropInstance> all() {
        return List.copyOf(byPos.values());
    }

    public synchronized List<CropInstance> findNear(int centerX, int centerY, int centerZ, int radius) {
        List<CropInstance> result = new ArrayList<>();
        for (CropInstance crop : byPos.values()) {
            if (Math.abs(crop.x() - centerX) <= radius
                    && Math.abs(crop.y() - centerY) <= 4
                    && Math.abs(crop.z() - centerZ) <= radius) {
                result.add(crop);
            }
        }
        return result;
    }

    public synchronized void upsert(CropInstance crop) throws SQLException {
        String sql = """
                INSERT OR REPLACE INTO farm_crops
                    (x, y, z, plot_index, crop_id, stage, watered, planted_day, last_grown_day)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, crop.x());
            ps.setInt(2, crop.y());
            ps.setInt(3, crop.z());
            ps.setInt(4, crop.plotIndex());
            ps.setString(5, crop.cropId());
            ps.setInt(6, crop.stage());
            ps.setInt(7, crop.watered() ? 1 : 0);
            ps.setLong(8, crop.plantedDay());
            ps.setLong(9, crop.lastGrownDay());
            ps.executeUpdate();
        }
        byPos.put(crop.posKey(), crop);
    }

    public synchronized CropInstance remove(int x, int y, int z) throws SQLException {
        String key = CropInstance.keyOf(x, y, z);
        CropInstance removed = byPos.remove(key);
        if (removed == null) {
            return null;
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM farm_crops WHERE x = ? AND y = ? AND z = ?")) {
            ps.setInt(1, x);
            ps.setInt(2, y);
            ps.setInt(3, z);
            ps.executeUpdate();
        }
        return removed;
    }

    public synchronized void shutdown() {
        if (!dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
