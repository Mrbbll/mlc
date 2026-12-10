package com.mlc.mlcbot;

import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Invoked only on the dedicated memory executor. */
final class AiMemory implements AutoCloseable {
    record Social(String playerId, String name, int affinity, int interactions, String impression) { }
    record Landmark(String label, String world, int x, int y, int z) { }
    private final String url;
    private Connection connection;
    AiMemory(Path directory) { url = "jdbc:sqlite:" + directory.resolve("ai-player-memory.db"); }
    private Connection db() throws SQLException {
        if (connection == null || connection.isClosed()) {
            connection = DriverManager.getConnection(url);
            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA busy_timeout=3000");
                s.execute("CREATE TABLE IF NOT EXISTS social (bot TEXT NOT NULL, player TEXT NOT NULL, name TEXT NOT NULL, affinity INTEGER NOT NULL DEFAULT 0, interactions INTEGER NOT NULL DEFAULT 0, impression TEXT NOT NULL DEFAULT '', PRIMARY KEY(bot,player))");
                s.execute("CREATE TABLE IF NOT EXISTS landmarks (bot TEXT NOT NULL, label TEXT NOT NULL, world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, PRIMARY KEY(bot,label))");
            }
        }
        return connection;
    }
    void interaction(String bot, UUID player, String name, String impression) throws SQLException {
        String summary = summarize(impression);
        try (PreparedStatement s = db().prepareStatement("INSERT INTO social(bot,player,name,interactions,impression) VALUES(?,?,?,1,?) ON CONFLICT(bot,player) DO UPDATE SET name=excluded.name, interactions=interactions+1, impression=substr(CASE WHEN impression='' THEN excluded.impression ELSE impression || '；' || excluded.impression END,-100)")) {
            s.setString(1,bot); s.setString(2,player.toString()); s.setString(3,name); s.setString(4,summary); s.executeUpdate();
        }
    }
    void adjustAffinity(String bot, UUID player, String name, int delta, String impression) throws SQLException {
        String summary = summarize(impression);
        try (PreparedStatement s = db().prepareStatement("INSERT INTO social(bot,player,name,affinity,interactions,impression) VALUES(?,?,?,MAX(-100,MIN(100,?)),1,?) ON CONFLICT(bot,player) DO UPDATE SET name=excluded.name, affinity=MAX(-100,MIN(100,affinity+?)), interactions=interactions+1, impression=substr(CASE WHEN impression='' THEN excluded.impression ELSE impression || '；' || excluded.impression END,-100)")) {
            s.setString(1,bot); s.setString(2,player.toString()); s.setString(3,name); s.setInt(4,delta); s.setString(5,summary); s.setInt(6,delta); s.executeUpdate();
        }
    }
    void updateImpression(String bot, UUID player, String name, String impression, int delta) throws SQLException {
        String clean = impression.replaceAll("[\\p{Cntrl}]+", " ").strip();
        if (clean.codePointCount(0, clean.length()) > 100) clean = clean.substring(0, clean.offsetByCodePoints(0, 100));
        int change = Math.max(-2, Math.min(2, delta));
        try (PreparedStatement s = db().prepareStatement("INSERT INTO social(bot,player,name,affinity,interactions,impression) VALUES(?,?,?,MAX(-100,MIN(100,?)),0,?) ON CONFLICT(bot,player) DO UPDATE SET name=excluded.name, affinity=MAX(-100,MIN(100,affinity+?)), impression=excluded.impression")) {
            s.setString(1, bot); s.setString(2, player.toString()); s.setString(3, name); s.setInt(4, change); s.setString(5, clean); s.setInt(6, change); s.executeUpdate();
        }
    }
    boolean rememberLandmark(String bot, Landmark point) throws SQLException {
        try (PreparedStatement s = db().prepareStatement("INSERT INTO landmarks(bot,label,world,x,y,z) SELECT ?,?,?,?,?,? WHERE (SELECT count(*) FROM landmarks WHERE bot=?) < 10 OR EXISTS (SELECT 1 FROM landmarks WHERE bot=? AND label=?) ON CONFLICT(bot,label) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z")) {
            s.setString(1,bot); s.setString(2,point.label()); s.setString(3,point.world()); s.setInt(4,point.x()); s.setInt(5,point.y()); s.setInt(6,point.z()); s.setString(7,bot); s.setString(8,bot); s.setString(9,point.label()); return s.executeUpdate() > 0;
        }
    }
    boolean forgetLandmark(String bot, String label) throws SQLException {
        try (PreparedStatement s = db().prepareStatement("DELETE FROM landmarks WHERE bot=? AND label=?")) {
            s.setString(1, bot); s.setString(2, label); return s.executeUpdate() > 0;
        }
    }
    private static String summarize(String value) {
        if (value == null) return "";
        String clean = value.replaceAll("[\\p{Cntrl}]+", " ").strip();
        int count = clean.codePointCount(0, clean.length());
        if (count > 40) clean = clean.substring(0, clean.offsetByCodePoints(0, 40)) + "…";
        return clean;
    }
    List<Social> social(String bot) throws SQLException {
        List<Social> result = new ArrayList<>();
        try (PreparedStatement s=db().prepareStatement("SELECT player,name,affinity,interactions,impression FROM social WHERE bot=? ORDER BY interactions DESC LIMIT 20")) {
            s.setString(1,bot); try(ResultSet r=s.executeQuery()) { while(r.next()) result.add(new Social(r.getString(1),r.getString(2),r.getInt(3),r.getInt(4),r.getString(5))); }
        }
        return List.copyOf(result);
    }
    List<Landmark> landmarks(String bot) throws SQLException {
        List<Landmark> result = new ArrayList<>();
        try (PreparedStatement s=db().prepareStatement("SELECT label,world,x,y,z FROM landmarks WHERE bot=? LIMIT 10")) {
            s.setString(1,bot); try(ResultSet r=s.executeQuery()) { while(r.next()) result.add(new Landmark(r.getString(1),r.getString(2),r.getInt(3),r.getInt(4),r.getInt(5))); }
        }
        return List.copyOf(result);
    }
    void rememberSpawn(String bot, Landmark point) throws SQLException {
        try (PreparedStatement s=db().prepareStatement("INSERT OR IGNORE INTO landmarks(bot,label,world,x,y,z) VALUES(?,?,?,?,?,?)")) {
            s.setString(1,bot); s.setString(2,point.label()); s.setString(3,point.world()); s.setInt(4,point.x()); s.setInt(5,point.y()); s.setInt(6,point.z()); s.executeUpdate();
        }
    }
    @Override public void close() throws SQLException { if (connection != null) connection.close(); }
}
