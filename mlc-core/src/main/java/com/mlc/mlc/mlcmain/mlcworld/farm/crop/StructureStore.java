package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import static com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmStructure.*;

final class StructureStore {
    private static final com.google.gson.Gson JSON = new com.google.gson.Gson();
    private final Map<FarmStructure, WorkshopQueue> queues = new HashMap<>();
    private final DataSource source;
    private final Map<Cell,FarmStructure> occupied = new HashMap<>();
    private final Set<FarmStructure> buildings = new HashSet<>();

    StructureStore(DataSource source) throws SQLException {
        this.source = source;
        try (var conn = source.getConnection(); var stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS farm_structures (
                  world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                  kind TEXT NOT NULL, rotation INTEGER NOT NULL, owner TEXT NOT NULL, placed INTEGER NOT NULL,
                  PRIMARY KEY(world,x,y,z))
                """);
            boolean migrated = false;
            try (var rs = stmt.executeQuery("PRAGMA table_info(farm_structures)")) {
                while (rs.next()) if ("production".equals(rs.getString("name"))) migrated = true;
            }
            if (!migrated) stmt.executeUpdate("ALTER TABLE farm_structures ADD COLUMN production TEXT");
            try (var rs = stmt.executeQuery("SELECT world,x,y,z,kind,rotation,owner,placed,production FROM farm_structures")) {
                while (rs.next()) {
                    Kind k = Kind.from(rs.getString(5));
                    if (k == null) continue;
                    var s = new FarmStructure(rs.getString(1),rs.getInt(2),rs.getInt(3),rs.getInt(4),
                            k,rs.getInt(6),UUID.fromString(rs.getString(7)),rs.getLong(8));
                    index(s);
                    if (rs.getString(9) != null) queues.put(s, JSON.fromJson(rs.getString(9), WorkshopQueue.class));
                }
            }
        }
    }

    Collection<FarmStructure> all() { return Collections.unmodifiableSet(buildings); }

    FarmStructure at(String world,int x,int y,int z) {
        return occupied.get(new Cell(world,x,y,z));
    }

    private void index(FarmStructure s) {
        buildings.add(s);
        s.cells(cell -> occupied.put(cell,s));
    }

    boolean add(FarmStructure s) { return add(s, -1); }

    boolean add(FarmStructure s, long day) {
        for (var other : buildings)
            if (s.world().equals(other.world()) && s.bounds().overlaps(other.bounds())) return false;
        var initial = s.kind() == Kind.APIARY ? WorkshopQueue.EMPTY.pollinate(day,null) : WorkshopQueue.EMPTY;
        if (!write(s,true,initial)) return false;
        queues.put(s,initial);
        index(s);
        return true;
    }

    WorkshopQueue queue(FarmStructure s) { return queues.getOrDefault(s, WorkshopQueue.EMPTY); }

    // Called on the server thread only. Publish new state only after the durable write succeeds.
    boolean save(FarmStructure s, WorkshopQueue expected, WorkshopQueue next) {
        if (!buildings.contains(s) || queue(s) != expected || s.kind() == Kind.WELL) return false;
        String sql = "UPDATE farm_structures SET production=? WHERE world=? AND x=? AND y=? AND z=? AND placed=? AND kind=?";
        try (var conn = source.getConnection(); var ps = conn.prepareStatement(sql)) {
            ps.setString(1, JSON.toJson(next));
            ps.setString(2, s.world());
            ps.setInt(3, s.x());
            ps.setInt(4, s.y());
            ps.setInt(5, s.z());
            ps.setLong(6, s.placed());
            ps.setString(7, s.kind().id);
            if (ps.executeUpdate() != 1) return false;
            queues.put(s, next);
            return true;
        } catch (SQLException e) {
            Logger.getLogger("mlcworld").log(Level.SEVERE, "保存生产队列失败", e);
            return false;
        }
    }

    boolean remove(FarmStructure s) {
        if (!queue(s).orders().isEmpty()) return false;
        if (!buildings.contains(s) || !write(s,false,null)) return false;
        queues.remove(s);
        buildings.remove(s);
        s.cells(cell -> occupied.remove(cell,s));
        return true;
    }

    private boolean write(FarmStructure s, boolean add, WorkshopQueue initial) {
        String sql = add ? "INSERT INTO farm_structures(world,x,y,z,kind,rotation,owner,placed,production) VALUES(?,?,?,?,?,?,?,?,?)"
                : "DELETE FROM farm_structures WHERE world=? AND x=? AND y=? AND z=? AND kind=? AND rotation=? AND owner=? AND placed=?";
        try (var conn = source.getConnection(); var ps = conn.prepareStatement(sql)) {
            ps.setString(1,s.world());
            ps.setInt(2,s.x());
            ps.setInt(3,s.y());
            ps.setInt(4,s.z());
            ps.setString(5,s.kind().id);
            ps.setInt(6,s.turn());
            ps.setString(7,s.owner().toString());
            ps.setLong(8,s.placed());
            if (add) ps.setString(9,JSON.toJson(initial));
            return ps.executeUpdate()==1;
        } catch (SQLException e) {
            Logger.getLogger("mlcworld").log(Level.SEVERE, "保存农场建筑失败",e);
            return false;
        }
    }
}
