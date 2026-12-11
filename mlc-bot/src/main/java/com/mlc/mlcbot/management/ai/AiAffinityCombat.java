package com.mlc.mlcbot.management.ai;

import com.google.gson.JsonObject;
import java.util.UUID;

/** Describes a fight started by the automatic low-affinity rule. */
record AiAffinityCombat(UUID targetId, String targetName, String interruptedTask) {
    JsonObject snapshot(int affinity) {
        JsonObject context = new JsonObject();
        context.addProperty("reason", "LOW_AFFINITY_AUTOMATIC_ATTACK");
        context.addProperty("explanation", "你对该玩家的好感度低于40，因此你正主动与其交战；原来的身体任务已被中断。");
        context.addProperty("target_id", targetId.toString());
        context.addProperty("target_name", targetName);
        context.addProperty("affinity", affinity);
        context.addProperty("interrupted_task", interruptedTask);
        return context;
    }
}
