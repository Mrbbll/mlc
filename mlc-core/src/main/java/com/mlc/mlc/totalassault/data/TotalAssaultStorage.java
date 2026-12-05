package com.mlc.mlc.totalassault.data;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** 总力战数据库。所有公开操作共用一条连接并串行执行。 */
public final class TotalAssaultStorage {
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private final Connection connection;

    public record Challenge(String id, String activityId, UUID player, String difficulty, int difficultyOrder,
                            String status, long startedAt, long expiresAt, double bossHealth, long battleMillis,
                            String worldName, String worldState) {}
    public record AttemptItem(String slot, String identityType, String identityValue, byte[] snapshot) {}
    public record Score(String challengeId, int difficultyOrder, long battleMillis, long achievedAt) {}
    public record RankingEntry(UUID player, String difficulty, long battleMillis, long score, long achievedAt) {}
    public record Attempt(String id, int number, String status, long startedAt, Long endedAt, Long battleMillis, Double bossHealthAfter) {}
    public record WorldPreparation(UUID player, String worldName, String state) {}
    public record Reward(String key, String activityId, UUID player, String challengeId, String kind, byte[] payload) {}
    /** 对外查询使用的成绩和物品快照，不包含未保存或已回退的出战。 */
    public record HistoryItem(String slot, String identityType, String identityValue, String snapshotBase64) {}
    public record HistoryAttempt(int number, long battleMillis, double bossHealthAfter, List<HistoryItem> items) {}
    public record HistoryScore(String activityId, String activityName, String bossId, String playerUuid,
                               String challengeId, String difficulty, int difficultyOrder, long battleMillis,
                               long achievedAtMillis, List<HistoryAttempt> attempts) {}
    public record HistoryPage(long total, int limit, int offset, List<HistoryScore> scores) {}
    public record ActivitySummary(String id, String name, String bossId) {}
    public enum ShopPurchaseStatus { SUCCESS, INSUFFICIENT_COINS, LIMIT_REACHED }
    public record ShopPurchaseResult(ShopPurchaseStatus status, long balanceAfter, int purchasedCount) {}
    public enum SweepStatus { SUCCESS, ACTIVITY_INACTIVE, HAS_ACTIVE_CHALLENGE, NOT_CLEARED, NO_TICKETS }
    public record SweepResult(SweepStatus status, int remainingTickets) {}
    public record ClearedChallengeSummary(String challengeId, String difficulty, int difficultyOrder,
                                          long battleMillis, long endedAt, boolean isBest) {}
    public record ClearRecordResult(int removedCount, boolean bestUpdated, Optional<Score> newBestScore,
                                    int newHighestClearedOrder, List<String> worldsToClean) {}

    /** 返回已登记的活动，包括尚无通关成绩的活动。 */
    synchronized List<ActivitySummary> activities() throws SQLException {
        List<ActivitySummary> result = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT id,name,boss_id FROM ta_activity ORDER BY start_ms DESC,id")) {
            while (rs.next()) result.add(new ActivitySummary(rs.getString(1), rs.getString(2), rs.getString(3)));
        }
        return List.copyOf(result);
    }

    TotalAssaultStorage(Path file) throws SQLException, IOException {
        Datamanager.prepareDatabaseDirectory(file);
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try {
            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA foreign_keys=ON");
                s.execute("PRAGMA busy_timeout=5000");
            }
            int version;
            try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery("PRAGMA user_version")) {
                version = rs.next() ? rs.getInt(1) : 0;
            }
            if (version == 0) initializeSchema();
            else {
                if (version == 1) { migrateSaintProgress(); version = 2; }
                if (version == 2) { migrateTicketBonus(); version = 3; }
                if (version == 3) { migrateExtraSlots(); version = 4; }
                if (version == 4) { migrateRewardAndShop(); version = 5; }
                if (version == 5) { migrateBossState(); version = 6; }
                if (version != 6) throw new SQLException("Unsupported total assault database version: " + version);
            }
        } catch (SQLException | IOException | RuntimeException e) {
            try { connection.close(); } catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    /** 扩展通用 Boss 跨出战状态表，并无损迁移旧圣徒进度。 */
    private void migrateBossState() throws SQLException {
        transaction(() -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS ta_boss_state (challenge_id TEXT PRIMARY KEY REFERENCES ta_challenge(id), state_json TEXT NOT NULL)");
                try (ResultSet rs = statement.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='ta_saint_progress'")) {
                    if (rs.next()) {
                        statement.execute("INSERT OR IGNORE INTO ta_boss_state(challenge_id,state_json) SELECT challenge_id,'{\"ultimate\":'||ultimate||',\"stun\":'||stun||'}' FROM ta_saint_progress");
                    }
                }
                statement.execute("PRAGMA user_version = 6");
            }
            return null;
        });
    }

    /** 扩展总力战硬币、商店限购与排行结算标记表，保留原有全部数据。 */
    private void migrateRewardAndShop() throws SQLException {
        transaction(() -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS ta_coin_wallet (player_uuid TEXT PRIMARY KEY, balance INTEGER NOT NULL CHECK (balance >= 0), updated_at_ms INTEGER NOT NULL)");
                statement.execute("CREATE TABLE IF NOT EXISTS ta_shop_purchase (player_uuid TEXT NOT NULL, item_id TEXT NOT NULL, scope_key TEXT NOT NULL, count INTEGER NOT NULL CHECK (count >= 0), updated_at_ms INTEGER NOT NULL, PRIMARY KEY (player_uuid,item_id,scope_key))");
                statement.execute("CREATE TABLE IF NOT EXISTS ta_activity_settlement (activity_id TEXT PRIMARY KEY REFERENCES ta_activity(id), settled_at_ms INTEGER NOT NULL, player_count INTEGER NOT NULL CHECK (player_count >= 0))");
                statement.execute("PRAGMA user_version = 5");
            }
            return null;
        });
    }

    /** 扩展辅助槽位约束，原有出战和物品快照在同一事务内完整保留。 */
    private void migrateExtraSlots() throws SQLException {
        transaction(() -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE ta_attempt_item_new (attempt_id TEXT NOT NULL REFERENCES ta_attempt(id) ON DELETE CASCADE, slot TEXT NOT NULL CHECK (slot IN ('HEAD','CHEST','LEGS','FEET','MAIN_HAND','OFF_HAND','HOTBAR_2','HOTBAR_3','HOTBAR_4','HOTBAR_5')), identity_type TEXT NOT NULL CHECK (identity_type IN ('MODEL','MATERIAL')), identity_value TEXT NOT NULL, item_snapshot BLOB NOT NULL, PRIMARY KEY (attempt_id,slot))");
                statement.execute("INSERT INTO ta_attempt_item_new SELECT * FROM ta_attempt_item");
                statement.execute("DROP TABLE ta_attempt_item");
                statement.execute("ALTER TABLE ta_attempt_item_new RENAME TO ta_attempt_item");
                statement.execute("CREATE INDEX ta_item_identity ON ta_attempt_item(identity_type,identity_value)");
                statement.execute("PRAGMA user_version = 4");
            }
            return null;
        });
    }

    /** 为旧数据库增加赠票记录，不修改已有挑战和每日票数。 */
    private void migrateTicketBonus() throws SQLException {
        transaction(() -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE ta_ticket_bonus (activity_id TEXT NOT NULL, player_uuid TEXT NOT NULL, ticket_day TEXT NOT NULL, remaining INTEGER NOT NULL CHECK (remaining >= 0), PRIMARY KEY (activity_id,player_uuid,ticket_day), FOREIGN KEY (activity_id,player_uuid,ticket_day) REFERENCES ta_ticket_day(activity_id,player_uuid,ticket_day))");
                statement.execute("PRAGMA user_version = 3");
            }
            return null;
        });
    }

    /** 给已有数据库增加圣徒进度表，不删除原有票券与成绩。 */
    private void migrateSaintProgress() throws SQLException {
        transaction(() -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE ta_saint_progress (challenge_id TEXT PRIMARY KEY REFERENCES ta_challenge(id), ultimate REAL NOT NULL CHECK (ultimate >= 0 AND ultimate <= 100), stun REAL NOT NULL CHECK (stun >= 0 AND stun <= 100))");
                statement.execute("PRAGMA user_version = 2");
            }
            return null;
        });
    }

    private void initializeSchema() throws IOException, SQLException {
        String sql = Datamanager.readDatabaseSchema();
        StringBuilder clean = new StringBuilder();
        for (String line : sql.split("\\R")) {
            if (!line.stripLeading().startsWith("--")) clean.append(line).append('\n');
        }
        transaction(() -> {
            try (Statement s = connection.createStatement()) {
                for (String statement : clean.toString().split(";")) {
                    if (!statement.isBlank()) s.execute(statement);
                }
            }
            return null;
        });
    }

    @FunctionalInterface private interface Work<T> { T run() throws SQLException; }
    private <T> T transaction(Work<T> work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            T result = work.run();
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private int update(String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps.executeUpdate();
        }
    }
    private static void require(boolean condition, String message) throws SQLException {
        if (!condition) throw new SQLException(message);
    }
    static LocalDate ticketDay(Instant now) {
        return now.atZone(BEIJING).minusHours(4).toLocalDate();
    }

    /** 活动 ID 一经登记不可改变起止时间、Boss 和难度顺序。 */
    synchronized void registerActivity(String id, String name, String bossId, Instant start, List<String> difficulties) throws SQLException {
        Objects.requireNonNull(start);
        require(id != null && !id.isBlank() && name != null && !name.isBlank() && bossId != null && !bossId.isBlank(), "Invalid activity");
        require(difficulties != null && !difficulties.isEmpty() && difficulties.stream().allMatch(d -> d != null && !d.isBlank())
                && new HashSet<>(difficulties).size() == difficulties.size(), "Invalid difficulties");
        long startMs = start.toEpochMilli();
        long endMs = start.plusSeconds(7L * 24 * 60 * 60).toEpochMilli();
        transaction(() -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT name,boss_id,start_ms,end_ms FROM ta_activity WHERE id=?")) {
                ps.setString(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        require(name.equals(rs.getString(1)) && bossId.equals(rs.getString(2)) && startMs == rs.getLong(3) && endMs == rs.getLong(4), "Activity configuration changed for " + id);
                        List<String> existing = new ArrayList<>();
                        try (PreparedStatement d = connection.prepareStatement("SELECT difficulty_id FROM ta_difficulty WHERE activity_id=? ORDER BY difficulty_order")) {
                            d.setString(1, id);
                            try (ResultSet dr = d.executeQuery()) { while (dr.next()) existing.add(dr.getString(1)); }
                        }
                        require(existing.equals(difficulties), "Difficulty configuration changed for " + id);
                        return null;
                    }
                }
            }
            update("INSERT INTO ta_activity VALUES (?,?,?,?,?)", id, name, bossId, startMs, endMs);
            for (int i = 0; i < difficulties.size(); i++) update("INSERT INTO ta_difficulty VALUES (?,?,?)", id, difficulties.get(i), i);
            return null;
        });
    }

    private boolean active(String activity, long now) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM ta_activity WHERE id=? AND start_ms<=? AND end_ms>?")) {
            ps.setString(1, activity); ps.setLong(2, now); ps.setLong(3, now);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }
    private void ensureTicket(UUID player, String activity, String day) throws SQLException {
        update("INSERT INTO ta_ticket_day(activity_id,player_uuid,ticket_day,remaining) VALUES(?,?,?,3) ON CONFLICT DO NOTHING", activity, player.toString(), day);
    }
    synchronized int remainingTickets(UUID player, String activity, Instant now) throws SQLException {
        return transaction(() -> {
            require(active(activity, now.toEpochMilli()), "Activity is not active");
            String day = ticketDay(now).toString();
            ensureTicket(player, activity, day);
            try (PreparedStatement ps = connection.prepareStatement("SELECT d.remaining+COALESCE(b.remaining,0) FROM ta_ticket_day d LEFT JOIN ta_ticket_bonus b ON b.activity_id=d.activity_id AND b.player_uuid=d.player_uuid AND b.ticket_day=d.ticket_day WHERE d.activity_id=? AND d.player_uuid=? AND d.ticket_day=?")) {
                ps.setString(1, activity); ps.setString(2, player.toString()); ps.setString(3, day);
                try (ResultSet rs = ps.executeQuery()) { require(rs.next(), "Ticket row missing"); return rs.getInt(1); }
            }
        });
    }

    /** 增加当前刷新日的赠票；操作与余额上限检查在同一事务完成。 */
    synchronized int giveTickets(UUID player, String activity, int amount, Instant now) throws SQLException {
        require(player != null && amount > 0, "赠票数量必须大于零");
        return transaction(() -> {
            require(active(activity, now.toEpochMilli()), "活动未开放");
            String day = ticketDay(now).toString();
            ensureTicket(player, activity, day);
            long remaining;
            try (PreparedStatement ps = connection.prepareStatement("SELECT d.remaining+COALESCE(b.remaining,0) FROM ta_ticket_day d LEFT JOIN ta_ticket_bonus b ON b.activity_id=d.activity_id AND b.player_uuid=d.player_uuid AND b.ticket_day=d.ticket_day WHERE d.activity_id=? AND d.player_uuid=? AND d.ticket_day=?")) {
                ps.setString(1, activity); ps.setString(2, player.toString()); ps.setString(3, day);
                try (ResultSet rs = ps.executeQuery()) { require(rs.next(), "票券记录不存在"); remaining = rs.getLong(1); }
            }
            require(remaining + amount <= Integer.MAX_VALUE, "票券数量超过上限");
            update("INSERT INTO ta_ticket_bonus(activity_id,player_uuid,ticket_day,remaining) VALUES(?,?,?,?) ON CONFLICT(activity_id,player_uuid,ticket_day) DO UPDATE SET remaining=remaining+excluded.remaining", activity, player.toString(), day, amount);
            return (int) (remaining + amount);
        });
    }

    synchronized void prepareWorld(UUID player, String world, Instant now) throws SQLException {
        transaction(() -> {
            require(findActiveChallenge(player).isEmpty(), "Player already has a challenge");
            update("INSERT INTO ta_world_preparation VALUES (?,?,?,'CREATING')", player.toString(), world, now.toEpochMilli());
            return null;
        });
    }
    synchronized void setPreparationState(UUID player, String state) throws SQLException {
        require(Set.of("CLEANING", "ERROR").contains(state), "Invalid preparation state");
        require(update("UPDATE ta_world_preparation SET state=? WHERE player_uuid=?", state, player.toString()) == 1, "Preparation not found");
    }
    /** 只有确认世界已经删除后调用。 */
    synchronized void removePreparation(UUID player) throws SQLException {
        require(update("DELETE FROM ta_world_preparation WHERE player_uuid=? AND state IN ('CLEANING','ERROR')", player.toString()) == 1, "Preparation not ready for removal");
    }
    synchronized List<WorldPreparation> preparations() throws SQLException {
        List<WorldPreparation> result = new ArrayList<>();
        try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery("SELECT player_uuid,world_name,state FROM ta_world_preparation")) {
            while (rs.next()) result.add(new WorldPreparation(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3)));
        }
        return result;
    }

    /** 世界准备完成后调用；扣票、创建挑战和移除准备记录在同一事务中。 */
    synchronized void startChallenge(String challengeId, UUID player, String activity, String difficulty,
                                            String world, double bossHealth, Instant now) throws SQLException {
        require(Double.isFinite(bossHealth) && bossHealth > 0, "Invalid boss health");
        transaction(() -> {
            long time = now.toEpochMilli();
            require(active(activity, time), "Activity is not active");
            require(findActiveChallenge(player).isEmpty(), "Player already has a challenge");
            int order;
            try (PreparedStatement ps = connection.prepareStatement("SELECT difficulty_order FROM ta_difficulty WHERE activity_id=? AND difficulty_id=?")) {
                ps.setString(1, activity); ps.setString(2, difficulty);
                try (ResultSet rs = ps.executeQuery()) { require(rs.next(), "Difficulty not found"); order = rs.getInt(1); }
            }
            int highest = -1;
            try (PreparedStatement ps = connection.prepareStatement("SELECT highest_cleared_order FROM ta_progress WHERE activity_id=? AND player_uuid=?")) {
                ps.setString(1, activity); ps.setString(2, player.toString());
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) highest = rs.getInt(1); }
            }
            require(order <= highest + 1, "Difficulty is locked");
            try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM ta_world_preparation WHERE player_uuid=? AND world_name=? AND state='CREATING'")) {
                ps.setString(1, player.toString()); ps.setString(2, world);
                try (ResultSet rs = ps.executeQuery()) { require(rs.next(), "World preparation not found"); }
            }
            String day = ticketDay(now).toString();
            ensureTicket(player, activity, day);
            // 优先消耗每日票，日票用完后再消耗同一刷新日的赠票。
            int consumed = update("UPDATE ta_ticket_day SET remaining=remaining-1 WHERE activity_id=? AND player_uuid=? AND ticket_day=? AND remaining>0", activity, player.toString(), day);
            if (consumed == 0) consumed = update("UPDATE ta_ticket_bonus SET remaining=remaining-1 WHERE activity_id=? AND player_uuid=? AND ticket_day=? AND remaining>0", activity, player.toString(), day);
            require(consumed == 1, "No tickets remaining");
            update("INSERT INTO ta_challenge(id,activity_id,player_uuid,ticket_day,difficulty_id,difficulty_order,status,started_at_ms,expires_at_ms,saved_boss_health,world_name,world_state) VALUES(?,?,?,?,?,?,'PREPARING',?,?,?,?, 'READY')",
                    challengeId, activity, player.toString(), day, difficulty, order, time, now.plusSeconds(3600).toEpochMilli(), bossHealth, world);
            require(update("DELETE FROM ta_world_preparation WHERE player_uuid=? AND world_name=?", player.toString(), world) == 1, "World preparation disappeared");
            return null;
        });
    }

    synchronized Optional<Challenge> findActiveChallenge(UUID player) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT id,activity_id,player_uuid,difficulty_id,difficulty_order,status,started_at_ms,expires_at_ms,saved_boss_health,saved_battle_ms,world_name,world_state FROM ta_challenge WHERE player_uuid=? AND status IN ('PREPARING','BATTLING')")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? Optional.of(challenge(rs)) : Optional.empty(); }
        }
    }
    private static Challenge challenge(ResultSet rs) throws SQLException {
        return new Challenge(rs.getString(1), rs.getString(2), UUID.fromString(rs.getString(3)), rs.getString(4), rs.getInt(5), rs.getString(6), rs.getLong(7), rs.getLong(8), rs.getDouble(9), rs.getLong(10), rs.getString(11), rs.getString(12));
    }
    private Challenge getChallenge(String id) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT id,activity_id,player_uuid,difficulty_id,difficulty_order,status,started_at_ms,expires_at_ms,saved_boss_health,saved_battle_ms,world_name,world_state FROM ta_challenge WHERE id=?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) { require(rs.next(), "Challenge not found"); return challenge(rs); }
        }
    }
    private void requireLive(Challenge c, Instant now) throws SQLException {
        require(now.toEpochMilli() < c.expiresAt() && active(c.activityId(), now.toEpochMilli()), "Challenge expired");
    }

    /** 记录进场物品，并在同一事务中进入战斗状态。黑名单和背包其他槽位由调用方检查。 */
    synchronized void startAttempt(String challengeId, String attemptId, List<AttemptItem> items, Instant now) throws SQLException {
        transaction(() -> {
            Challenge c = getChallenge(challengeId);
            require("PREPARING".equals(c.status()), "Challenge is not preparing");
            requireLive(c, now);
            Set<String> used = usedItemIdentities(challengeId);
            for (AttemptItem item : items) {
                require(item.snapshot() != null && item.snapshot().length > 0 && item.identityValue() != null && !item.identityValue().isBlank(), "Invalid item snapshot");
                require(!used.contains(item.identityType() + ":" + item.identityValue()), "Item used by an earlier attempt");
            }
            int number;
            try (PreparedStatement ps = connection.prepareStatement("SELECT COALESCE(MAX(attempt_no),0)+1 FROM ta_attempt WHERE challenge_id=?")) {
                ps.setString(1, challengeId);
                try (ResultSet rs = ps.executeQuery()) { rs.next(); number = rs.getInt(1); }
            }
            update("INSERT INTO ta_attempt(id,challenge_id,attempt_no,status,started_at_ms) VALUES(?,?,?,'ACTIVE',?)", attemptId, challengeId, number, now.toEpochMilli());
            for (AttemptItem item : items) update("INSERT INTO ta_attempt_item VALUES(?,?,?,?,?)", attemptId, item.slot(), item.identityType(), item.identityValue(), item.snapshot());
            require(update("UPDATE ta_challenge SET status='BATTLING' WHERE id=? AND status='PREPARING'", challengeId) == 1, "Challenge state changed");
            return null;
        });
    }

    synchronized Set<String> usedItemIdentities(String challengeId) throws SQLException {
        Set<String> result = new HashSet<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT DISTINCT i.identity_type,i.identity_value FROM ta_attempt_item i JOIN ta_attempt a ON a.id=i.attempt_id WHERE a.challenge_id=? AND a.status='SAVED'")) {
            ps.setString(1, challengeId);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) result.add(rs.getString(1) + ":" + rs.getString(2)); }
        }
        return result;
    }

    synchronized List<AttemptItem> attemptItems(String attemptId) throws SQLException {
        List<AttemptItem> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT slot,identity_type,identity_value,item_snapshot FROM ta_attempt_item WHERE attempt_id=? ORDER BY slot")) {
            ps.setString(1, attemptId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new AttemptItem(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBytes(4)));
            }
        }
        return result;
    }

    /** 按出战顺序返回；成绩展示时只取 SAVED 的出战。 */
    synchronized List<Attempt> attempts(String challengeId) throws SQLException {
        List<Attempt> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT id,attempt_no,status,started_at_ms,ended_at_ms,battle_ms,boss_health_after FROM ta_attempt WHERE challenge_id=? ORDER BY attempt_no")) {
            ps.setString(1, challengeId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long end = rs.getLong(5); Long endedAt = rs.wasNull() ? null : end;
                    long duration = rs.getLong(6); Long battleTime = rs.wasNull() ? null : duration;
                    double health = rs.getDouble(7); Double remainingHealth = rs.wasNull() ? null : health;
                    result.add(new Attempt(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getLong(4), endedAt, battleTime, remainingHealth));
                }
            }
        }
        return result;
    }

    synchronized int highestClearedDifficulty(UUID player, String activity) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT highest_cleared_order FROM ta_progress WHERE activity_id=? AND player_uuid=?")) {
            ps.setString(1, activity); ps.setString(2, player.toString());
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : -1; }
        }
    }

    synchronized void saveAttempt(String challengeId, String attemptId, long battleMillis, double bossHealth, Instant now) throws SQLException {
        saveAttempt(challengeId, attemptId, battleMillis, bossHealth, null, now);
    }

    /** 保存出战进度，并可选保存 Boss 专属 JSON 状态。 */
    synchronized void saveAttempt(String challengeId, String attemptId, long battleMillis, double bossHealth,
                                  String bossStateJson, Instant now) throws SQLException {
        transaction(() -> {
            Challenge c = getChallenge(challengeId);
            requireLive(c, now);
            saveAttemptInTransaction(c, attemptId, battleMillis, bossHealth, now);
            if (bossStateJson != null && !bossStateJson.isBlank()) {
                update("INSERT INTO ta_boss_state(challenge_id,state_json) VALUES(?,?) ON CONFLICT(challenge_id) DO UPDATE SET state_json=excluded.state_json",
                        challengeId, bossStateJson);
            }
            return null;
        });
    }

    synchronized String bossState(String challengeId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT state_json FROM ta_boss_state WHERE challenge_id=?")) {
            statement.setString(1, challengeId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getString(1) : null;
            }
        }
    }

    private void saveAttemptInTransaction(Challenge c, String attemptId, long battleMillis, double bossHealth, Instant now) throws SQLException {
        require("BATTLING".equals(c.status()), "Challenge is not battling");
        require(battleMillis >= 0 && battleMillis <= 240_000 && Double.isFinite(bossHealth) && bossHealth >= 0, "Invalid battle progress");
        require(update("UPDATE ta_attempt SET status='SAVED',ended_at_ms=?,battle_ms=?,boss_health_after=? WHERE id=? AND challenge_id=? AND status='ACTIVE' AND started_at_ms<=?", now.toEpochMilli(), battleMillis, bossHealth, attemptId, c.id(), now.toEpochMilli()) == 1, "Active attempt not found");
        require(update("UPDATE ta_challenge SET status='PREPARING',saved_boss_health=?,saved_battle_ms=saved_battle_ms+? WHERE id=? AND status='BATTLING'", bossHealth, battleMillis, c.id()) == 1, "Challenge state changed");
    }

    synchronized void rollbackAttempt(String challengeId, Instant now) throws SQLException {
        transaction(() -> {
            require(update("UPDATE ta_attempt SET status='ROLLED_BACK',ended_at_ms=? WHERE challenge_id=? AND status='ACTIVE'", now.toEpochMilli(), challengeId) == 1, "Active attempt not found");
            require(update("UPDATE ta_challenge SET status='PREPARING' WHERE id=? AND status='BATTLING'", challengeId) == 1, "Challenge state changed");
            return null;
        });
    }

    /** 完成最后一次出战、解锁和最佳成绩更新合并在同一事务。 */
    synchronized void completeChallenge(String challengeId, String attemptId, long battleMillis, Instant now) throws SQLException {
        transaction(() -> {
            Challenge c = getChallenge(challengeId);
            requireLive(c, now);
            saveAttemptInTransaction(c, attemptId, battleMillis, 0, now);
            require(update("UPDATE ta_challenge SET status='SUCCESS',end_reason='BOSS_DEFEATED',ended_at_ms=?,world_state='CLEANING' WHERE id=? AND status='PREPARING'", now.toEpochMilli(), challengeId) == 1, "Challenge state changed");
            update("INSERT INTO ta_progress VALUES(?,?,?) ON CONFLICT(activity_id,player_uuid) DO UPDATE SET highest_cleared_order=MAX(highest_cleared_order,excluded.highest_cleared_order)", c.activityId(), c.player().toString(), c.difficultyOrder());
            update("INSERT INTO ta_best_score VALUES(?,?,?,?,?,?) ON CONFLICT(activity_id,player_uuid) DO UPDATE SET challenge_id=excluded.challenge_id,difficulty_order=excluded.difficulty_order,battle_ms=excluded.battle_ms,achieved_at_ms=excluded.achieved_at_ms WHERE excluded.difficulty_order>difficulty_order OR (excluded.difficulty_order=difficulty_order AND excluded.battle_ms<=battle_ms)", c.activityId(), c.player().toString(), challengeId, c.difficultyOrder(), c.battleMillis() + battleMillis, now.toEpochMilli());
            return null;
        });
    }

    synchronized void failChallenge(String challengeId, String reason, Instant now) throws SQLException {
        require(Set.of("GIVE_UP", "EXPIRED", "ACTIVITY_ENDED").contains(reason), "Invalid failure reason");
        transaction(() -> {
            Challenge c = getChallenge(challengeId);
            require(c.status().equals("PREPARING") || c.status().equals("BATTLING"), "Challenge already ended");
            if (c.status().equals("BATTLING")) {
                require(update("UPDATE ta_attempt SET status='ROLLED_BACK',ended_at_ms=? WHERE challenge_id=? AND status='ACTIVE'", now.toEpochMilli(), challengeId) == 1, "Active attempt not found");
            }
            require(update("UPDATE ta_challenge SET status='FAILED',end_reason=?,ended_at_ms=?,world_state='CLEANING' WHERE id=? AND status IN ('PREPARING','BATTLING')", reason, now.toEpochMilli(), challengeId) == 1, "Challenge state changed");
            return null;
        });
    }

    synchronized Optional<Score> bestScore(UUID player, String activity) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT challenge_id,difficulty_order,battle_ms,achieved_at_ms FROM ta_best_score WHERE player_uuid=? AND activity_id=?")) {
            ps.setString(1, player.toString()); ps.setString(2, activity);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Score(rs.getString(1), rs.getInt(2), rs.getLong(3), rs.getLong(4))) : Optional.empty();
            }
        }
    }

    /** 读取本期各玩家的最佳成绩，统一使用游戏内计分公式排序。 */
    synchronized List<RankingEntry> ranking(String activity) throws SQLException {
        List<RankingEntry> result = new ArrayList<>();
        String sql = "SELECT s.player_uuid,c.difficulty_id,s.battle_ms,s.achieved_at_ms FROM ta_best_score s JOIN ta_challenge c ON c.id=s.challenge_id WHERE s.activity_id=?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, activity);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    String difficulty = rs.getString(2);
                    difficulties value = difficulties.fromId(difficulty).orElseThrow(() -> new SQLException("未知难度：" + difficulty));
                    long millis = rs.getLong(3);
                    result.add(new RankingEntry(UUID.fromString(rs.getString(1)), difficulty, millis, value.score(millis), rs.getLong(4)));
                }
            }
        }
        result.sort(Comparator.comparingLong(RankingEntry::score).reversed()
                .thenComparingLong(RankingEntry::achievedAt).thenComparing(entry -> entry.player().toString()));
        return List.copyOf(result);
    }

    /** 只读取各期最佳成绩及其已保存出战，不创建票券或变更挑战。 */
    synchronized HistoryPage scoreHistory(String player, String activity, int limit, int offset) throws SQLException {
        String filter = " WHERE (? IS NULL OR s.player_uuid=?) AND (? IS NULL OR s.activity_id=?)";
        long total;
        try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM ta_best_score s" + filter)) {
            ps.setString(1, player); ps.setString(2, player); ps.setString(3, activity); ps.setString(4, activity);
            try (ResultSet rs = ps.executeQuery()) { total = rs.next() ? rs.getLong(1) : 0; }
        }
        List<HistoryScore> scores = new ArrayList<>();
        String sql = "SELECT s.activity_id,a.name,a.boss_id,s.player_uuid,s.challenge_id,c.difficulty_id,"
                + "s.difficulty_order,s.battle_ms,s.achieved_at_ms FROM ta_best_score s "
                + "JOIN ta_activity a ON a.id=s.activity_id JOIN ta_challenge c ON c.id=s.challenge_id"
                + filter + " ORDER BY a.start_ms DESC,s.activity_id,s.player_uuid LIMIT ? OFFSET ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, player); ps.setString(2, player); ps.setString(3, activity); ps.setString(4, activity);
            ps.setInt(5, limit); ps.setInt(6, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String challengeId = rs.getString(5);
                    List<HistoryAttempt> saved = new ArrayList<>();
                    for (Attempt attempt : attempts(challengeId)) {
                        if (!attempt.status().equals("SAVED")) continue;
                        List<HistoryItem> items = new ArrayList<>();
                        for (AttemptItem item : attemptItems(attempt.id())) {
                            items.add(new HistoryItem(item.slot(), item.identityType(), item.identityValue(),
                                    Base64.getEncoder().encodeToString(item.snapshot())));
                        }
                        saved.add(new HistoryAttempt(attempt.number(), attempt.battleMillis(), attempt.bossHealthAfter(), List.copyOf(items)));
                    }
                    scores.add(new HistoryScore(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            challengeId, rs.getString(6), rs.getInt(7), rs.getLong(8), rs.getLong(9), List.copyOf(saved)));
                }
            }
        }
        return new HistoryPage(total, limit, offset, List.copyOf(scores));
    }

    synchronized void setWorldState(String challengeId, String state) throws SQLException {
        require(Set.of("CLEANING", "DELETED", "ERROR").contains(state), "Invalid world state");
        require(update("UPDATE ta_challenge SET world_state=? WHERE id=? AND status IN ('SUCCESS','FAILED') AND world_state IN ('CLEANING','ERROR')", state, challengeId) == 1, "World not awaiting cleanup");
    }

    synchronized List<Challenge> challengesNeedingRecovery() throws SQLException {
        List<Challenge> result = new ArrayList<>();
        try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery("SELECT id,activity_id,player_uuid,difficulty_id,difficulty_order,status,started_at_ms,expires_at_ms,saved_boss_health,saved_battle_ms,world_name,world_state FROM ta_challenge WHERE status IN ('PREPARING','BATTLING') OR world_state IN ('CLEANING','ERROR')")) {
            while (rs.next()) result.add(challenge(rs));
        }
        return result;
    }

    /** 重启后结束尚未完成的挑战；已经消耗的票不返还。 */
    synchronized void recoverAfterRestart(Instant now) throws SQLException {
        expireChallenges(now);
        for (Challenge c : challengesNeedingRecovery()) {
            if (c.status().equals("PREPARING") || c.status().equals("BATTLING")) {
                // 目前数据库没有专门的重启原因，暂按放弃记录。
                failChallenge(c.id(), "GIVE_UP", now);
            }
        }
    }

    /** 按现实时间结束过期挑战；世界清理由玩法层执行。 */
    synchronized void expireChallenges(Instant now) throws SQLException {
        for (Challenge c : challengesNeedingRecovery()) {
            if (!c.status().equals("PREPARING") && !c.status().equals("BATTLING")) continue;
            if (!active(c.activityId(), now.toEpochMilli())) {
                failChallenge(c.id(), "ACTIVITY_ENDED", now);
            } else if (now.toEpochMilli() >= c.expiresAt()) {
                failChallenge(c.id(), "EXPIRED", now);
            }
        }
    }

    synchronized boolean enqueueReward(Reward reward, Instant now) throws SQLException {
        return update("INSERT INTO ta_reward_delivery(reward_key,activity_id,player_uuid,challenge_id,reward_kind,payload,status,created_at_ms) VALUES(?,?,?,?,?,?,'PENDING',?) ON CONFLICT(reward_key) DO NOTHING", reward.key(), reward.activityId(), reward.player().toString(), reward.challengeId(), reward.kind(), reward.payload(), now.toEpochMilli()) == 1;
    }
    synchronized List<Reward> pendingRewards() throws SQLException {
        List<Reward> result = new ArrayList<>();
        try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery("SELECT reward_key,activity_id,player_uuid,challenge_id,reward_kind,payload FROM ta_reward_delivery WHERE status='PENDING'")) {
            while (rs.next()) result.add(new Reward(rs.getString(1), rs.getString(2), UUID.fromString(rs.getString(3)), rs.getString(4), rs.getString(5), rs.getBytes(6)));
        }
        return result;
    }
    /** 仅在幂等邮件服务确认投递成功后调用。 */
    synchronized void markRewardDelivered(String key, Instant now) throws SQLException {
        require(update("UPDATE ta_reward_delivery SET status='DELIVERED',delivered_at_ms=? WHERE reward_key=? AND status='PENDING'", now.toEpochMilli(), key) == 1, "Pending reward not found");
    }

    synchronized boolean hasRewardKey(String key) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM ta_reward_delivery WHERE reward_key=?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    synchronized long coinBalance(UUID player) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT balance FROM ta_coin_wallet WHERE player_uuid=?")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    synchronized long addCoins(UUID player, long delta, Instant now) throws SQLException {
        if (delta == 0) return coinBalance(player);
        require(delta > 0, "Coin delta must be positive");
        long ts = now.toEpochMilli();
        return transaction(() -> {
            long current = coinBalance(player);
            long next = Math.addExact(current, delta);
            update("INSERT INTO ta_coin_wallet(player_uuid,balance,updated_at_ms) VALUES(?,?,?) "
                    + "ON CONFLICT(player_uuid) DO UPDATE SET balance=excluded.balance,updated_at_ms=excluded.updated_at_ms",
                    player.toString(), next, ts);
            return next;
        });
    }

    synchronized int shopPurchaseCount(UUID player, String itemId, String scopeKey) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT count FROM ta_shop_purchase WHERE player_uuid=? AND item_id=? AND scope_key=?")) {
            ps.setString(1, player.toString());
            ps.setString(2, itemId);
            ps.setString(3, scopeKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** 在单一事务内校验限购与余额，并扣除总力战硬币、累计限购次数。 */
    synchronized ShopPurchaseResult purchaseShopItem(UUID player, String itemId, String scopeKey,
                                                     long cost, int limit, Instant now) throws SQLException {
        require(cost >= 0, "Cost must be non-negative");
        long ts = now.toEpochMilli();
        return transaction(() -> {
            int purchased = scopeKey == null ? 0 : shopPurchaseCount(player, itemId, scopeKey);
            long balance = coinBalance(player);
            if (limit > 0 && scopeKey != null && purchased >= limit) {
                return new ShopPurchaseResult(ShopPurchaseStatus.LIMIT_REACHED, balance, purchased);
            }
            if (balance < cost) {
                return new ShopPurchaseResult(ShopPurchaseStatus.INSUFFICIENT_COINS, balance, purchased);
            }
            long nextBalance = balance - cost;
            update("INSERT INTO ta_coin_wallet(player_uuid,balance,updated_at_ms) VALUES(?,?,?) "
                    + "ON CONFLICT(player_uuid) DO UPDATE SET balance=excluded.balance,updated_at_ms=excluded.updated_at_ms",
                    player.toString(), nextBalance, ts);
            int nextPurchased = purchased;
            if (limit > 0 && scopeKey != null) {
                nextPurchased = purchased + 1;
                update("INSERT INTO ta_shop_purchase(player_uuid,item_id,scope_key,count,updated_at_ms) VALUES(?,?,?,?,?) "
                        + "ON CONFLICT(player_uuid,item_id,scope_key) DO UPDATE SET count=excluded.count,updated_at_ms=excluded.updated_at_ms",
                        player.toString(), itemId, scopeKey, nextPurchased, ts);
            }
            return new ShopPurchaseResult(ShopPurchaseStatus.SUCCESS, nextBalance, nextPurchased);
        });
    }

    /** 查询玩家在当前刷新日（北京时间 04:00 起算）已手打通关过的难度 ID 集合。 */
    synchronized Set<String> clearedDifficultiesOnDay(UUID player, String activity, Instant now) throws SQLException {
        Set<String> result = new HashSet<>();
        String day = ticketDay(now).toString();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT DISTINCT difficulty_id FROM ta_challenge WHERE activity_id=? AND player_uuid=? AND ticket_day=? AND status='SUCCESS'")) {
            ps.setString(1, activity);
            ps.setString(2, player.toString());
            ps.setString(3, day);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(rs.getString(1));
            }
        }
        return Set.copyOf(result);
    }

    /** 在单一事务内校验扫荡条件、扣 1 张票并（如有）入队扫荡奖励，避免扣票丢奖。 */
    synchronized SweepResult sweepDifficulty(UUID player, String activity, String difficulty,
                                             Reward reward, Instant now) throws SQLException {
        return transaction(() -> {
            long time = now.toEpochMilli();
            if (!active(activity, time)) {
                return new SweepResult(SweepStatus.ACTIVITY_INACTIVE, 0);
            }
            if (findActiveChallenge(player).isPresent()) {
                return new SweepResult(SweepStatus.HAS_ACTIVE_CHALLENGE, 0);
            }
            try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM ta_world_preparation WHERE player_uuid=?")) {
                ps.setString(1, player.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return new SweepResult(SweepStatus.HAS_ACTIVE_CHALLENGE, 0);
                }
            }
            String day = ticketDay(now).toString();
            // 每日需在当前刷新日亲手通关一次该难度才允许扫荡，之前日期或其他难度通关不算。
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT 1 FROM ta_challenge WHERE activity_id=? AND player_uuid=? AND ticket_day=? AND difficulty_id=? AND status='SUCCESS' LIMIT 1")) {
                ps.setString(1, activity);
                ps.setString(2, player.toString());
                ps.setString(3, day);
                ps.setString(4, difficulty);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return new SweepResult(SweepStatus.NOT_CLEARED, 0);
                }
            }
            ensureTicket(player, activity, day);
            int consumed = update("UPDATE ta_ticket_day SET remaining=remaining-1 WHERE activity_id=? AND player_uuid=? AND ticket_day=? AND remaining>0",
                    activity, player.toString(), day);
            if (consumed == 0) {
                consumed = update("UPDATE ta_ticket_bonus SET remaining=remaining-1 WHERE activity_id=? AND player_uuid=? AND ticket_day=? AND remaining>0",
                        activity, player.toString(), day);
            }
            if (consumed == 0) {
                return new SweepResult(SweepStatus.NO_TICKETS, 0);
            }
            if (reward != null) {
                update("INSERT INTO ta_reward_delivery(reward_key,activity_id,player_uuid,challenge_id,reward_kind,payload,status,created_at_ms) VALUES(?,?,?,?,?,?,'PENDING',?) ON CONFLICT(reward_key) DO NOTHING",
                        reward.key(), reward.activityId(), reward.player().toString(), reward.challengeId(), reward.kind(), reward.payload(), time);
            }
            int remaining = 0;
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT d.remaining+COALESCE(b.remaining,0) FROM ta_ticket_day d LEFT JOIN ta_ticket_bonus b "
                            + "ON b.activity_id=d.activity_id AND b.player_uuid=d.player_uuid AND b.ticket_day=d.ticket_day "
                            + "WHERE d.activity_id=? AND d.player_uuid=? AND d.ticket_day=?")) {
                ps.setString(1, activity);
                ps.setString(2, player.toString());
                ps.setString(3, day);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) remaining = rs.getInt(1);
                }
            }
            return new SweepResult(SweepStatus.SUCCESS, remaining);
        });
    }

    synchronized boolean isActivitySettled(String activityId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM ta_activity_settlement WHERE activity_id=?")) {
            ps.setString(1, activityId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    synchronized boolean markActivitySettled(String activityId, int playerCount, Instant now) throws SQLException {
        return update("INSERT INTO ta_activity_settlement(activity_id,settled_at_ms,player_count) VALUES(?,?,?) "
                + "ON CONFLICT(activity_id) DO NOTHING", activityId, now.toEpochMilli(), Math.max(0, playerCount)) == 1;
    }

    /** 查询指定玩家在指定活动中所有已通关（SUCCESS）的挑战记录，按完成时间倒序排列。 */
    synchronized List<ClearedChallengeSummary> playerClearedChallenges(UUID player, String activityId) throws SQLException {
        String bestChallengeId = bestScore(player, activityId).map(Score::challengeId).orElse(null);
        List<ClearedChallengeSummary> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT id, difficulty_id, difficulty_order, saved_battle_ms, ended_at_ms "
                        + "FROM ta_challenge WHERE activity_id=? AND player_uuid=? AND status='SUCCESS' "
                        + "ORDER BY ended_at_ms DESC, id DESC")) {
            ps.setString(1, activityId);
            ps.setString(2, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String id = rs.getString(1);
                    result.add(new ClearedChallengeSummary(
                            id, rs.getString(2), rs.getInt(3), rs.getLong(4), rs.getLong(5),
                            id.equals(bestChallengeId)));
                }
            }
        }
        return List.copyOf(result);
    }

    /** 清除指定玩家单条已通关记录，并自动从剩余合法记录重算最佳成绩与解锁进度。 */
    synchronized ClearRecordResult deleteClearedChallenge(UUID player, String activityId, String challengeId) throws SQLException {
        return transaction(() -> {
            Optional<Score> previousBest = bestScore(player, activityId);
            String worldToClean = null;
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT world_name, world_state FROM ta_challenge WHERE id=? AND activity_id=? AND player_uuid=? AND status='SUCCESS'")) {
                ps.setString(1, challengeId);
                ps.setString(2, activityId);
                ps.setString(3, player.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return new ClearRecordResult(0, false, previousBest, highestClearedDifficulty(player, activityId), List.of());
                    }
                    if (!"DELETED".equals(rs.getString(2))) {
                        worldToClean = rs.getString(1);
                    }
                }
            }
            deleteClearedChallengeRows(challengeId);
            recomputePlayerRecords(player, activityId);
            Optional<Score> newBest = bestScore(player, activityId);
            int newHighest = highestClearedDifficulty(player, activityId);
            boolean bestUpdated = !Objects.equals(previousBest, newBest);
            return new ClearRecordResult(1, bestUpdated, newBest, newHighest,
                    worldToClean == null ? List.of() : List.of(worldToClean));
        });
    }

    /** 清除指定玩家在当前活动中的全部已通关记录，移除排行并重置该期解锁进度。 */
    synchronized ClearRecordResult deleteAllClearedChallenges(UUID player, String activityId) throws SQLException {
        return transaction(() -> {
            Optional<Score> previousBest = bestScore(player, activityId);
            List<String> challengeIds = new ArrayList<>();
            List<String> worldsToClean = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT id, world_name, world_state FROM ta_challenge WHERE activity_id=? AND player_uuid=? AND status='SUCCESS'")) {
                ps.setString(1, activityId);
                ps.setString(2, player.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        challengeIds.add(rs.getString(1));
                        if (!"DELETED".equals(rs.getString(3))) {
                            worldsToClean.add(rs.getString(2));
                        }
                    }
                }
            }
            if (challengeIds.isEmpty()) {
                return new ClearRecordResult(0, false, previousBest, highestClearedDifficulty(player, activityId), List.of());
            }
            for (String challengeId : challengeIds) {
                deleteClearedChallengeRows(challengeId);
            }
            recomputePlayerRecords(player, activityId);
            Optional<Score> newBest = bestScore(player, activityId);
            int newHighest = highestClearedDifficulty(player, activityId);
            boolean bestUpdated = !Objects.equals(previousBest, newBest);
            return new ClearRecordResult(challengeIds.size(), bestUpdated, newBest, newHighest, List.copyOf(worldsToClean));
        });
    }

    private void deleteClearedChallengeRows(String challengeId) throws SQLException {
        update("DELETE FROM ta_best_score WHERE challenge_id=?", challengeId);
        // 待发放的通关奖励直接取消；已发放记录解除外键关联但保留 reward_key，防止重复领取首通奖励。
        update("DELETE FROM ta_reward_delivery WHERE challenge_id=? AND status='PENDING'", challengeId);
        update("UPDATE ta_reward_delivery SET challenge_id=NULL WHERE challenge_id=? AND status='DELIVERED'", challengeId);
        update("DELETE FROM ta_boss_state WHERE challenge_id=?", challengeId);
        if (tableExists("ta_saint_progress")) {
            update("DELETE FROM ta_saint_progress WHERE challenge_id=?", challengeId);
        }
        update("DELETE FROM ta_attempt WHERE challenge_id=?", challengeId);
        require(update("DELETE FROM ta_challenge WHERE id=?", challengeId) == 1, "Cleared challenge disappeared");
    }

    private void recomputePlayerRecords(UUID player, String activityId) throws SQLException {
        String uuid = player.toString();
        String bestChallengeId = null;
        int bestOrder = -1;
        long bestBattleMs = 0L;
        long bestEndedAt = 0L;
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT id, difficulty_order, saved_battle_ms, ended_at_ms FROM ta_challenge "
                        + "WHERE activity_id=? AND player_uuid=? AND status='SUCCESS' "
                        + "ORDER BY difficulty_order DESC, saved_battle_ms ASC, ended_at_ms DESC, id DESC LIMIT 1")) {
            ps.setString(1, activityId);
            ps.setString(2, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    bestChallengeId = rs.getString(1);
                    bestOrder = rs.getInt(2);
                    bestBattleMs = rs.getLong(3);
                    bestEndedAt = rs.getLong(4);
                }
            }
        }
        if (bestChallengeId != null) {
            update("INSERT INTO ta_best_score VALUES(?,?,?,?,?,?) "
                    + "ON CONFLICT(activity_id,player_uuid) DO UPDATE SET "
                    + "challenge_id=excluded.challenge_id,difficulty_order=excluded.difficulty_order,"
                    + "battle_ms=excluded.battle_ms,achieved_at_ms=excluded.achieved_at_ms",
                    activityId, uuid, bestChallengeId, bestOrder, bestBattleMs, bestEndedAt);
        } else {
            update("DELETE FROM ta_best_score WHERE activity_id=? AND player_uuid=?", activityId, uuid);
        }

        Integer maxOrder = null;
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT MAX(difficulty_order) FROM ta_challenge WHERE activity_id=? AND player_uuid=? AND status='SUCCESS'")) {
            ps.setString(1, activityId);
            ps.setString(2, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getObject(1) != null) {
                    maxOrder = rs.getInt(1);
                }
            }
        }
        if (maxOrder != null) {
            update("INSERT INTO ta_progress VALUES(?,?,?) "
                    + "ON CONFLICT(activity_id,player_uuid) DO UPDATE SET highest_cleared_order=excluded.highest_cleared_order",
                    activityId, uuid, maxOrder);
        } else {
            update("DELETE FROM ta_progress WHERE activity_id=? AND player_uuid=?", activityId, uuid);
        }
    }

    private boolean tableExists(String tableName) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")) {
            ps.setString(1, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    synchronized void close() throws SQLException { connection.close(); }
}
