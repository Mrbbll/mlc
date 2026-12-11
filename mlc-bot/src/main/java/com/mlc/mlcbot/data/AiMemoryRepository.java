package com.mlc.mlcbot.data;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/** Long-term AI memory; callers serialize access on the dedicated memory executor. */
public interface AiMemoryRepository extends AutoCloseable {
    record Social(String playerId, String name, int affinity, int interactions, String impression) { }
    record Landmark(String label, String world, int x, int y, int z) { }
    record InteractionRecord(String playerId, String playerName, long recordedAt, String content) { }
    void interaction(String bot, UUID player, String name, String impression) throws SQLException;
    void adjustAffinity(String bot, UUID player, String name, int delta, String impression) throws SQLException;
    void updateImpression(String bot, UUID player, String name, String impression, int delta) throws SQLException;
    boolean rememberLandmark(String bot, Landmark point) throws SQLException;
    boolean forgetLandmark(String bot, String label) throws SQLException;
    List<Social> social(String bot) throws SQLException;
    default List<Social> allSocial(String bot) throws SQLException { return social(bot); }
    List<InteractionRecord> recentInteractions(String bot, int limit) throws SQLException;
    List<Landmark> landmarks(String bot) throws SQLException;
    void rememberSpawn(String bot, Landmark point) throws SQLException;
    /** Copies one explicitly selected legacy name into an unused stable identity. */
    boolean migrateLegacy(String legacyName, String bot) throws SQLException;
    boolean forgetSocial(String bot, UUID player) throws SQLException;
    int pruneInteractionEvents(long beforeMillis) throws SQLException;
    default String summary(String bot) throws SQLException { return ""; }
    default int compactInteractions(String bot, int keepRecent, String appendedSummary) throws SQLException { return 0; }
    @Override void close() throws SQLException;
}
