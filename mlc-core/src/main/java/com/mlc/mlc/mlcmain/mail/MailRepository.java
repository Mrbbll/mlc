package com.mlc.mlc.mlcmain.mail;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;

final class MailRepository implements AutoCloseable {
    record Entry(long id, byte[] item, String sender, String title, String body, long created) {}
    private final Connection db;

    MailRepository(Path file) throws IOException {
        try {
            db = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            try (Statement s = db.createStatement()) {
                s.execute("PRAGMA busy_timeout=5000");
                s.execute("PRAGMA journal_mode=WAL");
                s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS mail (
                        id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, item BLOB NOT NULL,
                        sender TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, created INTEGER NOT NULL,
                        state TEXT NOT NULL DEFAULT 'ready', claimed INTEGER)
                    """);
                s.executeUpdate("CREATE INDEX IF NOT EXISTS inbox ON mail(owner,state,id)");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS legacy_import(owner TEXT PRIMARY KEY)");
            } catch (SQLException e) {
                db.close();
                throw e;
            }
        } catch (SQLException e) {
            throw new IOException("邮箱数据库初始化失败", e);
        }
    }

    private interface Work { void run() throws SQLException; }

    private void transaction(Work work) throws IOException {
        try {
            db.setAutoCommit(false);
            try {
                work.run();
                db.commit();
            } catch (SQLException | RuntimeException e) {
                db.rollback();
                throw e;
            } finally {
                db.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IOException("邮箱事务失败", e);
        }
    }

    synchronized boolean imported(UUID owner) throws IOException {
        return count("SELECT COUNT(*) FROM legacy_import WHERE owner=?", owner) != 0;
    }

    synchronized int unread(UUID owner) throws IOException {
        return count("SELECT COUNT(*) FROM mail WHERE owner=? AND state='ready'", owner);
    }

    private int count(String sql, UUID owner) throws IOException {
        try (PreparedStatement p = db.prepareStatement(sql)) {
            p.setString(1, owner.toString());
            try (ResultSet rs = p.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        } catch (SQLException e) {
            throw new IOException(e);
        }
    }

    synchronized void migrate(UUID owner, List<byte[]> items) throws IOException {
        transaction(() -> {
            try (PreparedStatement p = db.prepareStatement("INSERT OR IGNORE INTO legacy_import VALUES(?)")) {
                p.setString(1, owner.toString());
                if (p.executeUpdate() == 1) insert(Set.of(owner), items, "系统", "历史邮件", "");
            }
        });
    }

    synchronized void send(Set<UUID> owners, List<byte[]> items, String sender, String title, String body)
            throws IOException {
        transaction(() -> insert(owners, items, sender, title, body));
    }

    private void insert(Set<UUID> owners, List<byte[]> items, String sender, String title, String body)
            throws SQLException {
        try (PreparedStatement p = db.prepareStatement(
                "INSERT INTO mail(owner,item,sender,title,body,created) VALUES(?,?,?,?,?,?)")) {
            long now = System.currentTimeMillis();
            int n = 0;
            for (UUID owner : owners) {
                for (byte[] item : items) {
                    p.setString(1, owner.toString());
                    p.setBytes(2, item);
                    p.setString(3, sender);
                    p.setString(4, title);
                    p.setString(5, body);
                    p.setLong(6, now);
                    p.addBatch();
                    if (++n % 256 == 0) p.executeBatch();
                }
            }
            if (n % 256 != 0) p.executeBatch();
        }
    }

    synchronized List<Entry> page(UUID owner, int offset, int limit) throws IOException {
        try (PreparedStatement p = db.prepareStatement("""
                SELECT id,item,sender,title,body,created FROM mail
                WHERE owner=? AND state='ready' ORDER BY id LIMIT ? OFFSET ?
                """)) {
            p.setString(1, owner.toString());
            p.setInt(2, limit);
            p.setInt(3, offset);
            List<Entry> entries = new ArrayList<>();
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) entries.add(new Entry(rs.getLong(1), rs.getBytes(2),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getLong(6)));
            }
            return entries;
        } catch (SQLException e) {
            throw new IOException(e);
        }
    }

    synchronized byte[] find(UUID owner, long id) throws IOException {
        try (PreparedStatement p = db.prepareStatement(
                "SELECT item FROM mail WHERE owner=? AND id=? AND state='ready'")) {
            p.setString(1, owner.toString());
            p.setLong(2, id);
            try (ResultSet rs = p.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        } catch (SQLException e) {
            throw new IOException(e);
        }
    }

    // 外部背包写入不能参与 SQLite 事务。异常中断时保留 pending 记录供核查。
    synchronized void transition(UUID owner, List<Long> ids, boolean finish) throws IOException {
        transaction(() -> {
            try (PreparedStatement p = db.prepareStatement(
                    "UPDATE mail SET state=?,claimed=? WHERE owner=? AND id=? AND state=?")) {
                for (long id : ids) {
                    p.setString(1, finish ? "claimed" : "pending");
                    p.setLong(2, System.currentTimeMillis());
                    p.setString(3, owner.toString());
                    p.setLong(4, id);
                    p.setString(5, finish ? "pending" : "ready");
                    if (p.executeUpdate() != 1) throw new SQLException("邮件状态已改变 " + id);
                }
            }
        });
    }

    synchronized int pending() throws IOException {
        try (Statement s = db.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM mail WHERE state='pending'")) {
            rs.next();
            return rs.getInt(1);
        } catch (SQLException e) {
            throw new IOException(e);
        }
    }

    @Override public synchronized void close() throws IOException {
        try {
            db.close();
        } catch (SQLException e) {
            throw new IOException(e);
        }
    }
}
