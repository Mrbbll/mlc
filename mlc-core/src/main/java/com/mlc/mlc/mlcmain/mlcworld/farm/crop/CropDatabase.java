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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * {@code farm_crops} 与 {@code farm_watered_farmland} SQLite 持久化（复用 {@code plugins/mlc/farm/farm_data.db}）。
 * <p>
 * 写入操作先更新内存缓存，再由单线程异步队列按序落盘，避免阻塞服务端主线程与客户端同步包。
 */
public final class CropDatabase {
    private static final Logger LOGGER = Logger.getLogger("mlcworld-crop-db");

    public record SprinklerRecord(int x, int y, int z, int plotIndex, FarmSprinklerTier tier) {
        public String posKey() {
            return CropInstance.keyOf(x, y, z);
        }
    }

    private record Position(String world, int x, int y, int z) {}

    public record Decoration(String world, int x, int y, int z, FarmDecoration type, UUID owner, long placedAt) {
        private Position position() { return new Position(world, x, y, z); }
    }

    public record StaticModel(int x, int y, int z, String model) {}

    private final Map<Position, Decoration> decorations = new HashMap<>();
    final StructureStore structures;
    final LivestockStore livestock;
    private final HikariDataSource dataSource;
    private final ExecutorService writeExecutor;
    private final Map<String, CropInstance> byPos = new HashMap<>();
    private final Map<String, int[]> wateredEmpty = new HashMap<>();
    private final Map<Long, Map<String, Integer>> dailySales = new HashMap<>();
    private final Map<Long, String> oversuppliedByDay = new HashMap<>();
    private final Map<String, FarmFertilizer> fertilizers = new HashMap<>();
    private final Map<String, SprinklerRecord> sprinklers = new HashMap<>();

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
        this.writeExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "mlc-crop-db-writer");
            t.setDaemon(true);
            return t;
        });

        initTable();
        structures = new StructureStore(dataSource);
        livestock = new LivestockStore(dataSource);
        archiveRetiredDecorations();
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
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_watered_farmland (
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        PRIMARY KEY (x, y, z)
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_crop_sales_daily (
                        epoch_day INTEGER NOT NULL,
                        crop_id TEXT NOT NULL,
                        quantity INTEGER NOT NULL,
                        PRIMARY KEY (epoch_day, crop_id)
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_market_state (
                        epoch_day INTEGER PRIMARY KEY,
                        oversupplied_crop_id TEXT NOT NULL
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_fertilizers (
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        fertilizer_id TEXT NOT NULL,
                        PRIMARY KEY (x, y, z)
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_decorations (
                        world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                        type TEXT NOT NULL, owner_uuid TEXT NOT NULL, placed_at INTEGER NOT NULL,
                        PRIMARY KEY (world, x, y, z)
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_sprinklers (
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        plot_index INTEGER NOT NULL,
                        tier TEXT NOT NULL,
                        PRIMARY KEY (x, y, z)
                    )
                    """);
        }
    }

    // Preserve old placements without leaving invisible occupants of the world/x/y/z unique key.
    private void archiveRetiredDecorations() throws SQLException {
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            conn.setAutoCommit(false);
            try {
                String retired = " FROM farm_decorations WHERE type IN ('windmill', 'well')";
                try (ResultSet rows = stmt.executeQuery("SELECT 1" + retired + " LIMIT 1")) {
                    if (!rows.next()) {
                        return;
                    }
                }
                stmt.executeUpdate("CREATE TABLE IF NOT EXISTS farm_decorations_archive AS SELECT * FROM farm_decorations WHERE 0");
                int copied = stmt.executeUpdate("INSERT INTO farm_decorations_archive SELECT *" + retired);
                if (stmt.executeUpdate("DELETE" + retired) != copied) {
                    throw new SQLException("农场旧装饰归档数量不一致");
                }
                conn.commit();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            }
        }
    }

    private synchronized void loadAll() throws SQLException {
        byPos.clear();
        wateredEmpty.clear();
        dailySales.clear();
        oversuppliedByDay.clear();
        fertilizers.clear();
        sprinklers.clear();
        decorations.clear();
        String sql = """
                SELECT x, y, z, plot_index, crop_id, stage, watered, planted_day, last_grown_day
                FROM farm_crops
                """;
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            try (ResultSet rs = stmt.executeQuery(sql)) {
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
            try (ResultSet rs = stmt.executeQuery("SELECT x, y, z FROM farm_watered_farmland")) {
                while (rs.next()) {
                    int x = rs.getInt("x");
                    int y = rs.getInt("y");
                    int z = rs.getInt("z");
                    wateredEmpty.put(CropInstance.keyOf(x, y, z), new int[]{x, y, z});
                }
            }
            try (ResultSet rs = stmt.executeQuery("SELECT epoch_day, crop_id, quantity FROM farm_crop_sales_daily")) {
                while (rs.next()) {
                    long day = rs.getLong("epoch_day");
                    String cropId = rs.getString("crop_id");
                    int qty = rs.getInt("quantity");
                    dailySales.computeIfAbsent(day, k -> new HashMap<>()).put(cropId, qty);
                }
            }
            try (ResultSet rs = stmt.executeQuery("SELECT epoch_day, oversupplied_crop_id FROM farm_market_state")) {
                while (rs.next()) {
                    oversuppliedByDay.put(rs.getLong("epoch_day"), rs.getString("oversupplied_crop_id"));
                }
            }
            try (ResultSet rs = stmt.executeQuery("SELECT x, y, z, fertilizer_id FROM farm_fertilizers")) {
                while (rs.next()) {
                    FarmFertilizer f = FarmFertilizer.fromId(rs.getString("fertilizer_id"));
                    if (f != null) {
                        fertilizers.put(CropInstance.keyOf(rs.getInt("x"), rs.getInt("y"), rs.getInt("z")), f);
                    }
                }
            }
            try (ResultSet rs = stmt.executeQuery("SELECT * FROM farm_decorations")) {
                while (rs.next()) {
                    FarmDecoration type = FarmDecoration.fromId(rs.getString("type"));
                    if (type == null) continue;
                    Decoration rec = new Decoration(rs.getString("world"), rs.getInt("x"), rs.getInt("y"),
                            rs.getInt("z"), type, UUID.fromString(rs.getString("owner_uuid")), rs.getLong("placed_at"));
                    decorations.put(rec.position(), rec);
                }
            }
            try (ResultSet rs = stmt.executeQuery("SELECT x, y, z, plot_index, tier FROM farm_sprinklers")) {
                while (rs.next()) {
                    FarmSprinklerTier tier = FarmSprinklerTier.fromId(rs.getString("tier"));
                    if (tier != null) {
                        SprinklerRecord rec = new SprinklerRecord(
                                rs.getInt("x"), rs.getInt("y"), rs.getInt("z"),
                                rs.getInt("plot_index"), tier);
                        sprinklers.put(rec.posKey(), rec);
                    }
                }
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
        byPos.put(crop.posKey(), crop);
        writeExecutor.execute(() -> {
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
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步保存作物失败: " + crop.posKey(), e);
            }
        });
    }

    public synchronized boolean isWateredFarmland(int x, int y, int z) {
        return wateredEmpty.containsKey(CropInstance.keyOf(x, y, z));
    }

    public synchronized List<int[]> wateredFarmlandPositions() {
        return List.copyOf(wateredEmpty.values());
    }

    public synchronized boolean addWateredFarmland(int x, int y, int z) throws SQLException {
        String key = CropInstance.keyOf(x, y, z);
        if (wateredEmpty.containsKey(key)) {
            return false;
        }
        wateredEmpty.put(key, new int[]{x, y, z});
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "INSERT OR IGNORE INTO farm_watered_farmland (x, y, z) VALUES (?, ?, ?)")) {
                ps.setInt(1, x);
                ps.setInt(2, y);
                ps.setInt(3, z);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步保存已浇水空耕地失败: " + key, e);
            }
        });
        return true;
    }

    public synchronized boolean removeWateredFarmland(int x, int y, int z) throws SQLException {
        String key = CropInstance.keyOf(x, y, z);
        if (wateredEmpty.remove(key) == null) {
            return false;
        }
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "DELETE FROM farm_watered_farmland WHERE x = ? AND y = ? AND z = ?")) {
                ps.setInt(1, x);
                ps.setInt(2, y);
                ps.setInt(3, z);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步删除已浇水空耕地失败: " + key, e);
            }
        });
        return true;
    }

    public synchronized void clearWateredFarmland() throws SQLException {
        if (wateredEmpty.isEmpty()) {
            return;
        }
        wateredEmpty.clear();
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("DELETE FROM farm_watered_farmland");
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步清空已浇水空耕地失败", e);
            }
        });
    }

    public synchronized Map<String, Integer> salesForDay(long epochDay) {
        Map<String, Integer> map = dailySales.get(epochDay);
        return (map == null || map.isEmpty()) ? Map.of() : Map.copyOf(map);
    }

    public synchronized void recordSale(long epochDay, String cropId, int quantity) {
        if (cropId == null || cropId.isBlank() || quantity <= 0) {
            return;
        }
        int nextTotal = dailySales
                .computeIfAbsent(epochDay, k -> new HashMap<>())
                .merge(cropId, quantity, Integer::sum);
        writeExecutor.execute(() -> {
            String sql = """
                    INSERT INTO farm_crop_sales_daily (epoch_day, crop_id, quantity)
                    VALUES (?, ?, ?)
                    ON CONFLICT(epoch_day, crop_id) DO UPDATE SET quantity = excluded.quantity
                    """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setLong(1, epochDay);
                ps.setString(2, cropId);
                ps.setInt(3, nextTotal);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步记录作物销量失败: day=" + epochDay + " crop=" + cropId, e);
            }
        });
    }

    public synchronized String getOversuppliedCrop(long epochDay) {
        return oversuppliedByDay.get(epochDay);
    }

    public synchronized void setOversuppliedCrop(long epochDay, String cropId) {
        if (cropId == null || cropId.isBlank()) {
            return;
        }
        oversuppliedByDay.put(epochDay, cropId);
        writeExecutor.execute(() -> {
            String sql = """
                    INSERT OR REPLACE INTO farm_market_state (epoch_day, oversupplied_crop_id)
                    VALUES (?, ?)
                    """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setLong(1, epochDay);
                ps.setString(2, cropId);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步保存每日滞销作物失败: day=" + epochDay, e);
            }
        });
    }

    public synchronized FarmFertilizer getFertilizer(int x, int y, int z) {
        return fertilizers.get(CropInstance.keyOf(x, y, z));
    }

    public synchronized void setFertilizer(int x, int y, int z, FarmFertilizer fertilizer) {
        if (fertilizer == null) {
            removeFertilizer(x, y, z);
            return;
        }
        String key = CropInstance.keyOf(x, y, z);
        fertilizers.put(key, fertilizer);
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "INSERT OR REPLACE INTO farm_fertilizers (x, y, z, fertilizer_id) VALUES (?, ?, ?, ?)")) {
                ps.setInt(1, x);
                ps.setInt(2, y);
                ps.setInt(3, z);
                ps.setString(4, fertilizer.id());
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步保存肥料失败: " + key, e);
            }
        });
    }

    public synchronized boolean removeFertilizer(int x, int y, int z) {
        String key = CropInstance.keyOf(x, y, z);
        if (fertilizers.remove(key) == null) {
            return false;
        }
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM farm_fertilizers WHERE x = ? AND y = ? AND z = ?")) {
                ps.setInt(1, x);
                ps.setInt(2, y);
                ps.setInt(3, z);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步清理肥料失败: " + key, e);
            }
        });
        return true;
    }

    public synchronized Decoration decorationAt(String world, int x, int y, int z) {
        Decoration rec = decorations.get(new Position(world, x, y, z));
        if (rec != null) return rec;
        Decoration below = decorations.get(new Position(world, x, y - 1, z));
        return below != null && below.type().height() == 2 ? below : null;
    }

    // Only the horizontal footprint matters. Return on the first match so overlapping fields count once.
    public synchronized boolean hasScarecrowNear(String world, int x, int z) {
        for (Decoration rec : decorations.values()) {
            if (rec.type() == FarmDecoration.SCARECROW && rec.world().equals(world)
                    && Math.max(Math.abs(rec.x() - x), Math.abs(rec.z() - z)) <= FarmDecoration.SCARECROW_RADIUS) {
                return true;
            }
        }
        return false;
    }

    public record FacilityCounts(int sprinklers, int decorations) {}

    public synchronized FacilityCounts facilityCounts(String world, boolean isFarmWorld) {
        // Legacy sprinklers have no world column and belong only to the configured farm world.
        int placed = 0;
        for (Decoration rec : decorations.values()) {
            if (rec.world().equals(world)) placed++;
        }
        for (var building : structures.all()) if (building.world().equals(world)) placed++;
        return new FacilityCounts(isFarmWorld ? sprinklers.size() : 0, placed);
    }

    public synchronized List<StaticModel> staticModels(String world) {
        List<StaticModel> models = new ArrayList<>(sprinklers.size() + decorations.size());
        for (SprinklerRecord sp : sprinklers.values()) {
            models.add(new StaticModel(sp.x(), sp.y(), sp.z(), sp.tier().placedModel()));
        }
        for (Decoration rec : decorations.values()) {
            if (rec.world().equals(world)) {
                models.add(new StaticModel(rec.x(), rec.y(), rec.z(), rec.type().placedModel()));
            }
        }
        return models;
    }

    // Inventory transfers require confirmation before consuming or returning the item.
    public synchronized boolean addDecoration(Decoration rec) {
        for (int dy = 0; dy < rec.type().height(); dy++) {
            int y = rec.y() + dy;
            if (structures.at(rec.world(), rec.x(), y, rec.z()) != null || decorationAt(rec.world(), rec.x(), y, rec.z()) != null
                    || getSprinkler(rec.x(), y, rec.z()) != null || get(rec.x(), y - 1, rec.z()) != null) return false;
        }
        if (!writeDecoration(rec, true)) return false;
        decorations.put(rec.position(), rec);
        return true;
    }

    public synchronized boolean removeDecoration(Decoration rec) {
        if (!rec.equals(decorations.get(rec.position())) || !writeDecoration(rec, false)) return false;
        decorations.remove(rec.position());
        return true;
    }

    private boolean writeDecoration(Decoration rec, boolean insert) {
        String sql = insert
                ? "INSERT INTO farm_decorations(world,x,y,z,type,owner_uuid,placed_at) VALUES(?,?,?,?,?,?,?)"
                : "DELETE FROM farm_decorations WHERE world=? AND x=? AND y=? AND z=? AND type=? AND owner_uuid=? AND placed_at=?";
        try (Connection conn = dataSource.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, rec.world());
            ps.setInt(2, rec.x());
            ps.setInt(3, rec.y());
            ps.setInt(4, rec.z());
            ps.setString(5, rec.type().id());
            ps.setString(6, rec.owner().toString());
            ps.setLong(7, rec.placedAt());
            return ps.executeUpdate() == 1;
        } catch (SQLException ex) {
            LOGGER.log(Level.WARNING, "装饰存取失败 " + rec.position(), ex);
            return false;
        }
    }

    public synchronized SprinklerRecord getSprinkler(int x, int y, int z) {
        return sprinklers.get(CropInstance.keyOf(x, y, z));
    }

    public synchronized Collection<SprinklerRecord> allSprinklers() {
        return new ArrayList<>(sprinklers.values());
    }

    public synchronized void upsertSprinkler(SprinklerRecord rec) {
        sprinklers.put(rec.posKey(), rec);
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "INSERT OR REPLACE INTO farm_sprinklers (x, y, z, plot_index, tier) VALUES (?, ?, ?, ?, ?)")) {
                ps.setInt(1, rec.x());
                ps.setInt(2, rec.y());
                ps.setInt(3, rec.z());
                ps.setInt(4, rec.plotIndex());
                ps.setString(5, rec.tier().id());
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步保存洒水器失败: " + rec.posKey(), e);
            }
        });
    }

    public synchronized SprinklerRecord removeSprinkler(int x, int y, int z) {
        String key = CropInstance.keyOf(x, y, z);
        SprinklerRecord removed = sprinklers.remove(key);
        if (removed == null) {
            return null;
        }
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM farm_sprinklers WHERE x = ? AND y = ? AND z = ?")) {
                ps.setInt(1, x);
                ps.setInt(2, y);
                ps.setInt(3, z);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步移除洒水器失败: " + key, e);
            }
        });
        return removed;
    }

    public synchronized CropInstance remove(int x, int y, int z) throws SQLException {
        String key = CropInstance.keyOf(x, y, z);
        CropInstance removed = byPos.remove(key);
        if (removed == null) {
            return null;
        }
        writeExecutor.execute(() -> {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM farm_crops WHERE x = ? AND y = ? AND z = ?")) {
                ps.setInt(1, x);
                ps.setInt(2, y);
                ps.setInt(3, z);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "异步删除作物失败: " + key, e);
            }
        });
        return removed;
    }

    public synchronized void shutdown() {
        writeExecutor.shutdown();
        try {
            if (!writeExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                writeExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            writeExecutor.shutdownNow();
        }
        if (!dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
