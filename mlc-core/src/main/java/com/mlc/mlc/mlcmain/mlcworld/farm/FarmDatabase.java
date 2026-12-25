package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 农场（地皮）与协作信任成员 SQLite 持久化。
 */
public final class FarmDatabase {
    private final HikariDataSource dataSource;
    private final Map<UUID, FarmPlot> plotsByOwner = new HashMap<>();
    private final Map<Long, FarmPlot> plotsByGrid = new HashMap<>();
    private final Map<Integer, FarmPlot> plotsByIndex = new HashMap<>();
    private final Map<Integer, Set<UUID>> membersByPlot = new HashMap<>();
    private final Map<Integer, Map<UUID, String>> memberNamesByPlot = new HashMap<>();

    public FarmDatabase(File dbFile) throws SQLException {
        if (dbFile.getParentFile() != null) {
            dbFile.getParentFile().mkdirs();
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbFile.getAbsolutePath());
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(4);
        config.setLeakDetectionThreshold(60_000);
        this.dataSource = new HikariDataSource(config);

        initTables();
        loadAll();
    }

    private void initTables() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_plots (
                        plot_index INTEGER PRIMARY KEY,
                        owner_uuid TEXT NOT NULL UNIQUE,
                        owner_name TEXT NOT NULL,
                        grid_x INTEGER NOT NULL,
                        grid_z INTEGER NOT NULL,
                        allow_visit INTEGER NOT NULL DEFAULT 1,
                        template_pasted INTEGER NOT NULL DEFAULT 0,
                        created_at INTEGER NOT NULL
                    )
                    """);
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS farm_members (
                        plot_index INTEGER NOT NULL,
                        member_uuid TEXT NOT NULL,
                        member_name TEXT NOT NULL,
                        added_at INTEGER NOT NULL,
                        PRIMARY KEY (plot_index, member_uuid)
                    )
                    """);
        }
    }

    private synchronized void loadAll() throws SQLException {
        plotsByOwner.clear();
        plotsByGrid.clear();
        plotsByIndex.clear();
        membersByPlot.clear();
        memberNamesByPlot.clear();

        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            try (ResultSet rs = stmt.executeQuery("""
                    SELECT plot_index, owner_uuid, owner_name, grid_x, grid_z,
                           allow_visit, template_pasted, created_at
                    FROM farm_plots
                    """)) {
                while (rs.next()) {
                    FarmPlot plot = new FarmPlot(
                            rs.getInt("plot_index"),
                            UUID.fromString(rs.getString("owner_uuid")),
                            rs.getString("owner_name"),
                            rs.getInt("grid_x"),
                            rs.getInt("grid_z"),
                            rs.getInt("allow_visit") != 0,
                            rs.getInt("template_pasted") != 0,
                            rs.getLong("created_at")
                    );
                    putPlotCache(plot);
                }
            }

            try (ResultSet rs = stmt.executeQuery("""
                    SELECT plot_index, member_uuid, member_name FROM farm_members
                    """)) {
                while (rs.next()) {
                    int plotIndex = rs.getInt("plot_index");
                    UUID memberUuid = UUID.fromString(rs.getString("member_uuid"));
                    String memberName = rs.getString("member_name");
                    membersByPlot.computeIfAbsent(plotIndex, k -> new HashSet<>()).add(memberUuid);
                    memberNamesByPlot.computeIfAbsent(plotIndex, k -> new LinkedHashMap<>()).put(memberUuid, memberName);
                }
            }
        }
    }

    private void putPlotCache(FarmPlot plot) {
        plotsByOwner.put(plot.ownerUuid(), plot);
        plotsByGrid.put(FarmGrid.packGrid(plot.gridX(), plot.gridZ()), plot);
        plotsByIndex.put(plot.plotIndex(), plot);
    }

    public synchronized FarmPlot findByOwner(UUID ownerUuid) {
        return plotsByOwner.get(ownerUuid);
    }

    public synchronized FarmPlot findByOwnerName(String ownerName) {
        if (ownerName == null || ownerName.isBlank()) {
            return null;
        }
        for (FarmPlot plot : plotsByOwner.values()) {
            if (plot.ownerName().equalsIgnoreCase(ownerName)) {
                return plot;
            }
        }
        return null;
    }

    public synchronized FarmPlot findByGrid(int gridX, int gridZ) {
        return plotsByGrid.get(FarmGrid.packGrid(gridX, gridZ));
    }

    public synchronized FarmPlot findByIndex(int plotIndex) {
        return plotsByIndex.get(plotIndex);
    }

    public synchronized int plotCount() {
        return plotsByIndex.size();
    }

    public synchronized List<FarmPlot> allPlots() {
        List<FarmPlot> list = new ArrayList<>(plotsByIndex.values());
        list.sort(Comparator.comparingInt(FarmPlot::plotIndex));
        return list;
    }

    public synchronized FarmPlot getOrCreatePlot(UUID ownerUuid, String ownerName, boolean defaultAllowVisit) throws SQLException {
        FarmPlot existing = plotsByOwner.get(ownerUuid);
        if (existing != null) {
            if (!existing.ownerName().equals(ownerName)) {
                FarmPlot updated = existing.withOwnerName(ownerName);
                updateOwnerName(updated);
                return updated;
            }
            return existing;
        }

        int nextIndex = 0;
        for (int index : plotsByIndex.keySet()) {
            if (index >= nextIndex) {
                nextIndex = index + 1;
            }
        }
        FarmGrid.GridCoord coord = FarmGrid.indexToGrid(nextIndex);
        long now = System.currentTimeMillis();
        FarmPlot plot = new FarmPlot(nextIndex, ownerUuid, ownerName, coord.x(), coord.z(), defaultAllowVisit, false, now);

        String sql = """
                INSERT INTO farm_plots (plot_index, owner_uuid, owner_name, grid_x, grid_z,
                                        allow_visit, template_pasted, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, plot.plotIndex());
            ps.setString(2, plot.ownerUuid().toString());
            ps.setString(3, plot.ownerName());
            ps.setInt(4, plot.gridX());
            ps.setInt(5, plot.gridZ());
            ps.setInt(6, plot.allowVisit() ? 1 : 0);
            ps.setInt(7, plot.templatePasted() ? 1 : 0);
            ps.setLong(8, plot.createdAt());
            ps.executeUpdate();
        }
        putPlotCache(plot);
        return plot;
    }

    private void updateOwnerName(FarmPlot plot) throws SQLException {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE farm_plots SET owner_name = ? WHERE plot_index = ?")) {
            ps.setString(1, plot.ownerName());
            ps.setInt(2, plot.plotIndex());
            ps.executeUpdate();
        }
        putPlotCache(plot);
    }

    public synchronized FarmPlot setAllowVisit(int plotIndex, boolean allowVisit) throws SQLException {
        FarmPlot plot = plotsByIndex.get(plotIndex);
        if (plot == null) {
            return null;
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE farm_plots SET allow_visit = ? WHERE plot_index = ?")) {
            ps.setInt(1, allowVisit ? 1 : 0);
            ps.setInt(2, plotIndex);
            ps.executeUpdate();
        }
        FarmPlot updated = plot.withAllowVisit(allowVisit);
        putPlotCache(updated);
        return updated;
    }

    public synchronized FarmPlot setTemplatePasted(int plotIndex, boolean pasted) throws SQLException {
        FarmPlot plot = plotsByIndex.get(plotIndex);
        if (plot == null) {
            return null;
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE farm_plots SET template_pasted = ? WHERE plot_index = ?")) {
            ps.setInt(1, pasted ? 1 : 0);
            ps.setInt(2, plotIndex);
            ps.executeUpdate();
        }
        FarmPlot updated = plot.withTemplatePasted(pasted);
        putPlotCache(updated);
        return updated;
    }

    public synchronized boolean isMember(int plotIndex, UUID playerUuid) {
        Set<UUID> members = membersByPlot.get(plotIndex);
        return members != null && members.contains(playerUuid);
    }

    public synchronized Map<UUID, String> getMembers(int plotIndex) {
        Map<UUID, String> map = memberNamesByPlot.get(plotIndex);
        if (map == null || map.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }

    public synchronized boolean addMember(int plotIndex, UUID memberUuid, String memberName) throws SQLException {
        Set<UUID> members = membersByPlot.get(plotIndex);
        if (members != null && members.contains(memberUuid)) {
            return false;
        }
        String sql = """
                INSERT OR REPLACE INTO farm_members (plot_index, member_uuid, member_name, added_at)
                VALUES (?, ?, ?, ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, plotIndex);
            ps.setString(2, memberUuid.toString());
            ps.setString(3, memberName);
            ps.setLong(4, System.currentTimeMillis());
            ps.executeUpdate();
        }
        membersByPlot.computeIfAbsent(plotIndex, k -> new HashSet<>()).add(memberUuid);
        memberNamesByPlot.computeIfAbsent(plotIndex, k -> new LinkedHashMap<>()).put(memberUuid, memberName);
        return true;
    }

    public synchronized boolean removeMember(int plotIndex, UUID memberUuid) throws SQLException {
        Set<UUID> members = membersByPlot.get(plotIndex);
        if (members == null || !members.contains(memberUuid)) {
            return false;
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM farm_members WHERE plot_index = ? AND member_uuid = ?")) {
            ps.setInt(1, plotIndex);
            ps.setString(2, memberUuid.toString());
            ps.executeUpdate();
        }
        members.remove(memberUuid);
        Map<UUID, String> names = memberNamesByPlot.get(plotIndex);
        if (names != null) {
            names.remove(memberUuid);
        }
        return true;
    }

    public synchronized void shutdown() {
        if (!dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
