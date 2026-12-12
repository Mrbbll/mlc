package com.mlc.mlcbot.management.ai;

import java.util.Map;
import org.bukkit.entity.Player;

/** Retain one excavation budget across ore pickups and interruptions within a goal. */
final class AiResourceScript {
    private AiMinePlan mine;
    private AiMinePlan.Progress saved;
    private int searches;

    void resume(AiMinePlan.Progress value) { saved = value; }
    AiMinePlan.Progress progress() { return mine == null ? saved : mine.progress(); }

    boolean start(Player bot, AiBody body, String key, Map<String, Long> unavailable,
                  boolean enabled, int limit, double radius, long tick) {
        long now = System.currentTimeMillis();
        var discovered = mine == null ? null : mine.discovery();
        if (discovered != null && mine.resource().equals(key)
                && AiResourceHelper.available(bot, discovered, unavailable, now)) {
            body.gather(discovered, false, tick);
            return true;
        }
        var snapshot = AiPerception.capture(bot, "GATHER_" + key, radius);
        var visible = AiResourceHelper.findResourceBlock(bot, key, snapshot.blocks(), unavailable, now);
        if (visible.isPresent()) {
            body.gather(visible.get(), "LOG".equals(key), tick);
            return true;
        }
        if (enabled && "LOG".equals(key) && searches++ < 3) {
            return AiGoalScripts.explore(bot,body,tick);
        }
        if (!enabled || (!AiMinePlan.supports(key) && !"STONE".equals(key))) return false;
        if ("STONE".equals(key) && mine != null && "STONE".equals(mine.resource())) mine = null;
        if (mine == null || !mine.resource().equals(key)) {
            mine = new AiMinePlan(bot, key, "STONE".equals(key) ? Math.min(limit,8) : limit, unavailable);
            mine.restore(saved);
            saved = null;
        }
        body.tunnel(mine, tick);
        return true;
    }
}
