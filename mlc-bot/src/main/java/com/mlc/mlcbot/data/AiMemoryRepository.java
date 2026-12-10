package com.mlc.mlcbot.data;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/** Long-term AI memory; callers serialize access on the dedicated memory executor. */
public interface AiMemoryRepository extends AutoCloseable {
    record Social(String playerId, String name, int affinity, int interactions, String impression) { }
    record Landmark(String label, String world, int x, int y, int z) { }
    void interaction(String bot, UUID player, String name, String impression) throws SQLException;
    void adjustAffinity(String bot, UUID player, String name, int delta, String impression) throws SQLException;
    void updateImpression(String bot, UUID player, String name, String impression, int delta) throws SQLException;
    boolean rememberLandmark(String bot, Landmark point) throws SQLException;
    boolean forgetLandmark(String bot, String label) throws SQLException;
    List<Social> social(String bot) throws SQLException;
    List<Landmark> landmarks(String bot) throws SQLException;
    void rememberSpawn(String bot, Landmark point) throws SQLException;
    @Override void close() throws SQLException;
}
