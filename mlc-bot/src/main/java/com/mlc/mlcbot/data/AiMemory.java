package com.mlc.mlcbot.data;

import java.nio.file.Path;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Invoked only on the dedicated memory executor. */
public final class AiMemory implements AiMemoryRepository {
    private final String url;
    private Connection connection;
    public AiMemory(Path directory) { url = "jdbc:sqlite:" + directory.resolve("ai-player-memory.db"); }
    private Connection db() throws SQLException {
        if (connection == null || connection.isClosed()) {
            connection = DriverManager.getConnection(url);
            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA busy_timeout=3000");
                s.execute("CREATE TABLE IF NOT EXISTS social (bot TEXT NOT NULL, player TEXT NOT NULL, name TEXT NOT NULL, affinity INTEGER NOT NULL DEFAULT 0, interactions INTEGER NOT NULL DEFAULT 0, impression TEXT NOT NULL DEFAULT '', PRIMARY KEY(bot,player))");
                s.execute("CREATE TABLE IF NOT EXISTS ai_schema (name TEXT PRIMARY KEY)");
                s.execute("BEGIN IMMEDIATE");
                try {
                    s.execute("UPDATE social SET affinity=MAX(0,MIN(100,affinity+50)) WHERE NOT EXISTS (SELECT 1 FROM ai_schema WHERE name='affinity_50_v1')");
                    s.execute("INSERT OR IGNORE INTO ai_schema(name) VALUES('affinity_50_v1')");
                    s.execute("COMMIT");
                } catch (SQLException failure) { s.execute("ROLLBACK"); throw failure; }
                s.execute("CREATE TABLE IF NOT EXISTS interaction_events (bot TEXT NOT NULL, player TEXT NOT NULL, recorded_at INTEGER NOT NULL, content TEXT NOT NULL)");
                s.execute("CREATE INDEX IF NOT EXISTS interaction_events_owner ON interaction_events(bot,player,recorded_at)");
                s.execute("CREATE TABLE IF NOT EXISTS landmarks (bot TEXT NOT NULL, label TEXT NOT NULL, world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, PRIMARY KEY(bot,label))");
                s.execute("CREATE TABLE IF NOT EXISTS memory_migrations (legacy TEXT PRIMARY KEY, bot TEXT NOT NULL UNIQUE)");
                s.execute("CREATE TABLE IF NOT EXISTS memory_summaries (bot TEXT PRIMARY KEY, updated_at INTEGER NOT NULL, summary TEXT NOT NULL)");
            }
        }
        return connection;
    }
    public void interaction(String bot, UUID player, String name, String impression) throws SQLException {
        String summary = summarize(impression);
        try (PreparedStatement s = db().prepareStatement("INSERT INTO social(bot,player,name,affinity,interactions) VALUES(?,?,?,50,1) ON CONFLICT(bot,player) DO UPDATE SET name=excluded.name, interactions=interactions+1")) {
            s.setString(1,bot); s.setString(2,player.toString()); s.setString(3,name); s.executeUpdate();
        }
        if (!summary.isEmpty()) {
            try (PreparedStatement s = db().prepareStatement("INSERT INTO interaction_events(bot,player,recorded_at,content) VALUES(?,?,?,?)")) {
                s.setString(1, bot); s.setString(2, player.toString()); s.setLong(3, System.currentTimeMillis()); s.setString(4, summary); s.executeUpdate();
            }
            try (PreparedStatement s = db().prepareStatement("DELETE FROM interaction_events WHERE rowid IN (SELECT rowid FROM interaction_events WHERE bot=? AND player=? ORDER BY recorded_at DESC, rowid DESC LIMIT -1 OFFSET 20)")) {
                s.setString(1, bot); s.setString(2, player.toString()); s.executeUpdate();
            }
        }
    }
    public void adjustAffinity(String bot, UUID player, String name, int delta, String impression) throws SQLException {
        String summary = summarize(impression);
        try (PreparedStatement s = db().prepareStatement("INSERT INTO social(bot,player,name,affinity,interactions,impression) VALUES(?,?,?,MAX(0,MIN(100,50+?)),1,?) ON CONFLICT(bot,player) DO UPDATE SET name=excluded.name, affinity=MAX(0,MIN(100,affinity+?)), interactions=interactions+1, impression=substr(CASE WHEN impression='' THEN excluded.impression ELSE impression || '；' || excluded.impression END,-100)")) {
            s.setString(1,bot); s.setString(2,player.toString()); s.setString(3,name); s.setInt(4,delta); s.setString(5,summary); s.setInt(6,delta); s.executeUpdate();
        }
    }
    public void updateImpression(String bot, UUID player, String name, String impression, int delta) throws SQLException {
        String clean = impression.replaceAll("[\\p{Cntrl}]+", " ").strip();
        if (clean.codePointCount(0, clean.length()) > 100) clean = clean.substring(0, clean.offsetByCodePoints(0, 100));
        int change = Math.max(-2, Math.min(2, delta));
        try (PreparedStatement s = db().prepareStatement("INSERT INTO social(bot,player,name,affinity,interactions,impression) VALUES(?,?,?,MAX(0,MIN(100,50+?)),0,?) ON CONFLICT(bot,player) DO UPDATE SET name=excluded.name, affinity=MAX(0,MIN(100,affinity+?)), impression=excluded.impression")) {
            s.setString(1, bot); s.setString(2, player.toString()); s.setString(3, name); s.setInt(4, change); s.setString(5, clean); s.setInt(6, change); s.executeUpdate();
        }
    }
    public boolean rememberLandmark(String bot, Landmark point) throws SQLException {
        try (PreparedStatement s = db().prepareStatement("INSERT INTO landmarks(bot,label,world,x,y,z) SELECT ?,?,?,?,?,? WHERE (SELECT count(*) FROM landmarks WHERE bot=?) < 50 OR EXISTS (SELECT 1 FROM landmarks WHERE bot=? AND label=?) ON CONFLICT(bot,label) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z")) {
            s.setString(1,bot); s.setString(2,point.label()); s.setString(3,point.world()); s.setInt(4,point.x()); s.setInt(5,point.y()); s.setInt(6,point.z()); s.setString(7,bot); s.setString(8,bot); s.setString(9,point.label()); return s.executeUpdate() > 0;
        }
    }
    public boolean forgetLandmark(String bot, String label) throws SQLException {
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
    public List<Social> social(String bot) throws SQLException { return readSocial(bot, true); }
    @Override public List<Social> allSocial(String bot) throws SQLException { return readSocial(bot, false); }
    private List<Social> readSocial(String bot, boolean limited) throws SQLException {
        List<Social> result = new ArrayList<>();
        String sql = "SELECT player,name,affinity,interactions,impression FROM social WHERE bot=? ORDER BY interactions DESC" + (limited ? " LIMIT 20" : "");
        try (PreparedStatement s=db().prepareStatement(sql)) {
            s.setString(1,bot); try(ResultSet r=s.executeQuery()) { while(r.next()) result.add(new Social(r.getString(1),r.getString(2),r.getInt(3),r.getInt(4),r.getString(5))); }
        }
        return List.copyOf(result);
    }
    @Override public List<InteractionRecord> recentInteractions(String bot, int limit) throws SQLException {
        int clamped = Math.max(1, Math.min(50, limit));
        List<InteractionRecord> result = new ArrayList<>();
        String sql = "SELECT e.player, COALESCE(s.name, e.player), e.recorded_at, e.content "
                + "FROM interaction_events e LEFT JOIN social s ON s.bot = e.bot AND s.player = e.player "
                + "WHERE e.bot = ? ORDER BY e.recorded_at DESC, e.rowid DESC LIMIT ?";
        try (PreparedStatement s = db().prepareStatement(sql)) {
            s.setString(1, bot);
            s.setInt(2, clamped);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    result.add(new InteractionRecord(r.getString(1), r.getString(2), r.getLong(3), r.getString(4)));
                }
            }
        }
        return List.copyOf(result);
    }
    public List<Landmark> landmarks(String bot) throws SQLException {
        List<Landmark> result = new ArrayList<>();
        try (PreparedStatement s=db().prepareStatement("SELECT label,world,x,y,z FROM landmarks WHERE bot=? LIMIT 50")) {
            s.setString(1,bot); try(ResultSet r=s.executeQuery()) { while(r.next()) result.add(new Landmark(r.getString(1),r.getString(2),r.getInt(3),r.getInt(4),r.getInt(5))); }
        }
        return List.copyOf(result);
    }
    public void rememberSpawn(String bot, Landmark point) throws SQLException {
        try (PreparedStatement s=db().prepareStatement("INSERT INTO landmarks(bot,label,world,x,y,z) VALUES(?,?,?,?,?,?) ON CONFLICT(bot,label) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z")) {
            s.setString(1,bot); s.setString(2,point.label()); s.setString(3,point.world()); s.setInt(4,point.x()); s.setInt(5,point.y()); s.setInt(6,point.z()); s.executeUpdate();
        }
    }
    @Override public boolean migrateLegacy(String legacyName, String bot) throws SQLException {
        if (!legacyName.matches("[A-Za-z0-9_]{1,16}") || !bot.startsWith("ai:")) throw new IllegalArgumentException("Invalid memory identity");
        Connection connection = db();
        connection.setAutoCommit(false);
        try {
            try (PreparedStatement existing = connection.prepareStatement(
                    "SELECT (SELECT count(*) FROM social WHERE bot=?)+(SELECT count(*) FROM landmarks WHERE bot=?),"
                    + "(SELECT count(*) FROM social WHERE bot=?)+(SELECT count(*) FROM landmarks WHERE bot=? AND label<>'出生点')")) {
                existing.setString(1, legacyName); existing.setString(2, legacyName);
                existing.setString(3, bot); existing.setString(4, bot);
                try (ResultSet rows = existing.executeQuery()) {
                    if (!rows.next() || rows.getInt(1) == 0 || rows.getInt(2) != 0) { connection.rollback(); return false; }
                }
            }
            try (PreparedStatement claim = connection.prepareStatement("INSERT INTO memory_migrations(legacy,bot) VALUES(?,?)")) {
                claim.setString(1, legacyName); claim.setString(2, bot); claim.executeUpdate();
            }
            try (PreparedStatement social = connection.prepareStatement(
                    "INSERT INTO social(bot,player,name,affinity,interactions,impression) SELECT ?,player,name,affinity,interactions,impression FROM social WHERE bot=?")) {
                social.setString(1, bot); social.setString(2, legacyName); social.executeUpdate();
            }
            try (PreparedStatement landmarks = connection.prepareStatement(
                    "INSERT OR IGNORE INTO landmarks(bot,label,world,x,y,z) SELECT ?,label,world,x,y,z FROM landmarks WHERE bot=?")) {
                landmarks.setString(1, bot); landmarks.setString(2, legacyName); landmarks.executeUpdate();
            }
            connection.commit();
            return true;
        } catch (SQLException | RuntimeException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(true);
        }
    }
    @Override public boolean forgetSocial(String bot, UUID player) throws SQLException {
        Connection connection = db();
        connection.setAutoCommit(false);
        try {
            int removed;
            try (PreparedStatement social = connection.prepareStatement("DELETE FROM social WHERE bot=? AND player=?")) {
                social.setString(1, bot); social.setString(2, player.toString()); removed = social.executeUpdate();
            }
            try (PreparedStatement events = connection.prepareStatement("DELETE FROM interaction_events WHERE bot=? AND player=?")) {
                events.setString(1, bot); events.setString(2, player.toString()); removed += events.executeUpdate();
            }
            connection.commit();
            return removed > 0;
        } catch (SQLException | RuntimeException failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(true);
        }
    }
    @Override public int pruneInteractionEvents(long beforeMillis) throws SQLException {
        try (PreparedStatement events = db().prepareStatement("DELETE FROM interaction_events WHERE recorded_at < ?")) {
            events.setLong(1, beforeMillis);
            return events.executeUpdate();
        }
    }
    @Override public String summary(String bot) throws SQLException {
        try (PreparedStatement s = db().prepareStatement("SELECT summary FROM memory_summaries WHERE bot=?")) {
            s.setString(1, bot);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? r.getString(1) : "";
            }
        }
    }
    @Override public int compactInteractions(String bot, int keepRecent, String appendedSummary) throws SQLException {
        int keep = Math.max(4, keepRecent);
        Connection conn = db();
        conn.setAutoCommit(false);
        try {
            long cutoffTime = -1;
            long cutoffRow = -1;
            try (PreparedStatement q = conn.prepareStatement(
                    "SELECT recorded_at, rowid FROM interaction_events WHERE bot=? ORDER BY recorded_at DESC, rowid DESC LIMIT 1 OFFSET ?")) {
                q.setString(1, bot);
                q.setInt(2, keep);
                try (ResultSet r = q.executeQuery()) {
                    if (r.next()) {
                        cutoffTime = r.getLong(1);
                        cutoffRow = r.getLong(2);
                    }
                }
            }
            if (cutoffTime < 0) {
                conn.commit();
                return 0;
            }
            String existing = summary(bot);
            StringBuilder merged = new StringBuilder();
            if (!existing.isBlank()) merged.append(existing);
            try (PreparedStatement old = conn.prepareStatement(
                    "SELECT content FROM interaction_events WHERE bot=? AND (recorded_at < ? OR (recorded_at = ? AND rowid <= ?)) ORDER BY recorded_at ASC, rowid ASC LIMIT 12")) {
                old.setString(1, bot);
                old.setLong(2, cutoffTime);
                old.setLong(3, cutoffTime);
                old.setLong(4, cutoffRow);
                try (ResultSet r = old.executeQuery()) {
                    while (r.next()) {
                        String line = summarize(r.getString(1));
                        if (!line.isEmpty()) {
                            if (!merged.isEmpty()) merged.append(" | ");
                            merged.append(line);
                        }
                    }
                }
            }
            if (appendedSummary != null && !appendedSummary.isBlank()) {
                if (!merged.isEmpty()) merged.append(" | ");
                merged.append(appendedSummary.trim());
            }
            String compact = merged.toString();
            if (compact.length() > 480) {
                compact = "…" + compact.substring(compact.length() - 479);
            }
            try (PreparedStatement upsert = conn.prepareStatement(
                    "INSERT INTO memory_summaries(bot, updated_at, summary) VALUES(?,?,?) "
                            + "ON CONFLICT(bot) DO UPDATE SET updated_at=excluded.updated_at, summary=excluded.summary")) {
                upsert.setString(1, bot);
                upsert.setLong(2, System.currentTimeMillis());
                upsert.setString(3, compact);
                upsert.executeUpdate();
            }
            int deleted;
            try (PreparedStatement del = conn.prepareStatement(
                    "DELETE FROM interaction_events WHERE bot=? AND (recorded_at < ? OR (recorded_at = ? AND rowid <= ?))")) {
                del.setString(1, bot);
                del.setLong(2, cutoffTime);
                del.setLong(3, cutoffTime);
                del.setLong(4, cutoffRow);
                deleted = del.executeUpdate();
            }
            conn.commit();
            return deleted;
        } catch (SQLException | RuntimeException failure) {
            conn.rollback();
            throw failure;
        } finally {
            conn.setAutoCommit(true);
        }
    }
    @Override public void close() throws SQLException { if (connection != null) connection.close(); }
}
