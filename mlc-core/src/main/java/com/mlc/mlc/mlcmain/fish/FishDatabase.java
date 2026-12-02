package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 钓鱼图鉴、个人/全服最大体长纪录与里程碑领取 SQLite 持久化。
 */
public final class FishDatabase {

    public record PlayerFishEntry(String fishId, int catchCount, double maxSize, long firstCaughtAt) {
    }

    public record ServerFishRecord(String fishId, UUID holderUuid, String holderName, double maxSize, long recordedAt) {
    }

    public record CatchRecordResult(
            boolean firstUnlock,
            boolean newPersonalRecord,
            double previousPersonalMax,
            boolean serverRecordCreated,
            boolean serverRecordBroken,
            String previousHolderName,
            double previousServerMax
    ) {
    }

    private final HikariDataSource dataSource;
    private final Map<String, ServerFishRecord> serverRecords = new HashMap<>();
    private final Map<UUID, Map<String, PlayerFishEntry>> codexCache = new HashMap<>();
    private final Map<UUID, Set<String>> claimsCache = new HashMap<>();

    public FishDatabase() throws SQLException {
        File dbFile = new File(Mlc.instance.getDataFolder(), "fish/fish_data.db");
        if (dbFile.getParentFile() != null) {
            dbFile.getParentFile().mkdirs();
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbFile.getAbsolutePath());
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(4);
        config.setLeakDetectionThreshold(60000);
        this.dataSource = new HikariDataSource(config);

        initTables();
        loadServerRecords();
    }

    private void initTables() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS fish_codex (
                        player_uuid TEXT NOT NULL,
                        fish_id TEXT NOT NULL,
                        catch_count INTEGER NOT NULL,
                        max_size REAL NOT NULL,
                        first_caught_at INTEGER NOT NULL,
                        PRIMARY KEY (player_uuid, fish_id)
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS fish_records (
                        fish_id TEXT PRIMARY KEY,
                        holder_uuid TEXT NOT NULL,
                        holder_name TEXT NOT NULL,
                        max_size REAL NOT NULL,
                        recorded_at INTEGER NOT NULL
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS fish_codex_claims (
                        player_uuid TEXT NOT NULL,
                        milestone_id TEXT NOT NULL,
                        claimed_at INTEGER NOT NULL,
                        PRIMARY KEY (player_uuid, milestone_id)
                    )
                    """);
        }
    }

    private void loadServerRecords() throws SQLException {
        String sql = "SELECT fish_id, holder_uuid, holder_name, max_size, recorded_at FROM fish_records";
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                String fishId = rs.getString("fish_id");
                UUID holderUuid = UUID.fromString(rs.getString("holder_uuid"));
                String holderName = rs.getString("holder_name");
                double maxSize = rs.getDouble("max_size");
                long recordedAt = rs.getLong("recorded_at");
                serverRecords.put(fishId, new ServerFishRecord(fishId, holderUuid, holderName, maxSize, recordedAt));
            }
        }
    }

    public synchronized Map<String, PlayerFishEntry> getPlayerCodex(UUID playerUid) {
        Map<String, PlayerFishEntry> cached = codexCache.get(playerUid);
        if (cached != null) return cached;

        Map<String, PlayerFishEntry> loaded = new HashMap<>();
        String sql = "SELECT fish_id, catch_count, max_size, first_caught_at FROM fish_codex WHERE player_uuid = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String fishId = rs.getString("fish_id");
                    loaded.put(fishId, new PlayerFishEntry(
                            fishId,
                            rs.getInt("catch_count"),
                            rs.getDouble("max_size"),
                            rs.getLong("first_caught_at")
                    ));
                }
            }
            codexCache.put(playerUid, loaded);
            return loaded;
        } catch (SQLException e) {
            Mlc.instance.getLogger().severe("读取玩家钓鱼图鉴失败: " + e.getMessage());
            return Collections.emptyMap();
        }
    }

    public synchronized ServerFishRecord getServerRecord(String fishId) {
        return serverRecords.get(fishId);
    }

    public synchronized Set<String> getClaimedMilestones(UUID playerUid) {
        Set<String> cached = claimsCache.get(playerUid);
        if (cached != null) return cached;

        Set<String> loaded = new HashSet<>();
        String sql = "SELECT milestone_id FROM fish_codex_claims WHERE player_uuid = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    loaded.add(rs.getString("milestone_id"));
                }
            }
            claimsCache.put(playerUid, loaded);
            return loaded;
        } catch (SQLException e) {
            Mlc.instance.getLogger().severe("读取图鉴领奖记录失败: " + e.getMessage());
            return Collections.emptySet();
        }
    }

    public synchronized boolean claimMilestone(UUID playerUid, String milestoneId) {
        Set<String> claimed = getClaimedMilestones(playerUid);
        if (claimed.contains(milestoneId)) return false;

        String sql = "INSERT OR IGNORE INTO fish_codex_claims (player_uuid, milestone_id, claimed_at) VALUES (?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, playerUid.toString());
            ps.setString(2, milestoneId);
            ps.setLong(3, System.currentTimeMillis());
            if (ps.executeUpdate() != 1) return false;
            claimsCache.computeIfAbsent(playerUid, k -> new HashSet<>()).add(milestoneId);
            return true;
        } catch (SQLException e) {
            Mlc.instance.getLogger().severe("保存图鉴领奖记录失败: " + e.getMessage());
            return false;
        }
    }

    public synchronized CatchRecordResult recordCatch(UUID playerUid, String playerName, String fishId, double sizeCm) {
        long now = System.currentTimeMillis();
        Map<String, PlayerFishEntry> codex = getPlayerCodex(playerUid);
        PlayerFishEntry prevPersonal = codex.get(fishId);

        boolean firstUnlock = prevPersonal == null;
        double previousPersonalMax = prevPersonal != null ? prevPersonal.maxSize() : 0.0;
        boolean newPersonalRecord = prevPersonal != null && sizeCm > prevPersonal.maxSize();
        int nextCount = (prevPersonal != null ? prevPersonal.catchCount() : 0) + 1;
        double nextPersonalMax = prevPersonal != null ? Math.max(prevPersonal.maxSize(), sizeCm) : sizeCm;
        long firstCaughtAt = prevPersonal != null ? prevPersonal.firstCaughtAt() : now;

        String upsertCodex = """
                INSERT INTO fish_codex (player_uuid, fish_id, catch_count, max_size, first_caught_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(player_uuid, fish_id) DO UPDATE SET
                    catch_count = excluded.catch_count,
                    max_size = MAX(fish_codex.max_size, excluded.max_size)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(upsertCodex)) {
            ps.setString(1, playerUid.toString());
            ps.setString(2, fishId);
            ps.setInt(3, nextCount);
            ps.setDouble(4, nextPersonalMax);
            ps.setLong(5, firstCaughtAt);
            ps.executeUpdate();
            codexCache.computeIfAbsent(playerUid, k -> new HashMap<>())
                    .put(fishId, new PlayerFishEntry(fishId, nextCount, nextPersonalMax, firstCaughtAt));
        } catch (SQLException e) {
            Mlc.instance.getLogger().severe("更新钓鱼图鉴失败: " + e.getMessage());
        }

        ServerFishRecord prevServer = serverRecords.get(fishId);
        boolean serverCreated = false;
        boolean serverBroken = false;
        String prevHolderName = prevServer != null ? prevServer.holderName() : null;
        double prevServerMax = prevServer != null ? prevServer.maxSize() : 0.0;

        if (prevServer == null || sizeCm > prevServer.maxSize()) {
            String upsertRecord = """
                    INSERT INTO fish_records (fish_id, holder_uuid, holder_name, max_size, recorded_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT(fish_id) DO UPDATE SET
                        holder_uuid = excluded.holder_uuid,
                        holder_name = excluded.holder_name,
                        max_size = excluded.max_size,
                        recorded_at = excluded.recorded_at
                    """;
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(upsertRecord)) {
                ps.setString(1, fishId);
                ps.setString(2, playerUid.toString());
                ps.setString(3, playerName);
                ps.setDouble(4, sizeCm);
                ps.setLong(5, now);
                ps.executeUpdate();
                serverRecords.put(fishId, new ServerFishRecord(fishId, playerUid, playerName, sizeCm, now));
                if (prevServer == null) {
                    serverCreated = true;
                } else {
                    serverBroken = true;
                }
            } catch (SQLException e) {
                Mlc.instance.getLogger().severe("更新全服最大鱼体长纪录失败: " + e.getMessage());
            }
        }

        return new CatchRecordResult(
                firstUnlock, newPersonalRecord, previousPersonalMax,
                serverCreated, serverBroken, prevHolderName, prevServerMax
        );
    }

    public synchronized void shutdown() {
        codexCache.clear();
        claimsCache.clear();
        serverRecords.clear();
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
