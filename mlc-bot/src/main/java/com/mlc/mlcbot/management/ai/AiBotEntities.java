package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.nms.BotPlayer;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Entity operations required by the AI subsystem, on the server thread. */
public interface AiBotEntities {
    Player spawnAi(Location at, String name);
    Location findPracticeSpawn(Player near);
    BotPlayer aiHandle(UUID id);
    boolean removeBot(UUID id);
    void setAiRemovalListener(Consumer<UUID> listener);
    void setAiChunkLoading(UUID id, boolean enabled);
    boolean startCombat(UUID entityId, UUID targetId);
    boolean tickCombat(UUID entityId, long tick);
    void stopCombat(UUID entityId);
}
