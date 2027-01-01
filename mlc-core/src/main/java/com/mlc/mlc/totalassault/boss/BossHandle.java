package com.mlc.mlc.totalassault.boss;

import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** 战斗中已生成的 Boss，由具体实现负责读取血量和清理。 */
public interface BossHandle {
    UUID entityId();
    /** 判断实体是否归属于本场 Boss 战斗目标（含主 Boss 及共享属性的召唤物）。 */
    default boolean isCombatTarget(UUID entityId) { return entityId().equals(entityId); }
    double health();
    /** 启动本次出战的行为，并从通用 JSON 状态字符串恢复已保存的进度（可为 null）。 */
    default void start(JavaPlugin plugin, Player player, String savedStateJson) {}
    default void onCritical() {}
    /** 按玩家眩晕效率倍率累计暴击眩晕值（默认 1.0）。 */
    default void onCritical(double stunMultiplier) { onCritical(); }
    /** 导出需要跨出战持久化保存的专属状态 JSON；无状态时返回 null。 */
    default String saveStateJson() { return null; }
    void remove();
}
