package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.nms.BotPlayer;
import java.util.UUID;
import org.bukkit.entity.Player;

/** Entity operations required by the AI subsystem, on the server thread. */
public interface AiBotEntities {
    Player spawnAi(Player owner, String name);
    BotPlayer aiHandle(UUID id);
    boolean removeBot(UUID id);
    /** Checks the real requester against the entity owner and administrator permission. */
    boolean mayControlAi(UUID entityId, Player requester);
    boolean startCombat(UUID entityId, UUID targetId);
    boolean tickCombat(UUID entityId, long tick);
    void stopCombat(UUID entityId);
}
