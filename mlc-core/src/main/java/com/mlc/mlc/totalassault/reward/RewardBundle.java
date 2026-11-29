package com.mlc.mlc.totalassault.reward;

import java.util.List;

/** 单份总力战奖励配置（经济、虚拟总力战硬币、邮件物品与控制台命令）。 */
public record RewardBundle(double money, long taCoins, List<String> items, List<String> commands) {
    public static final RewardBundle EMPTY = new RewardBundle(0.0, 0L, List.of(), List.of());

    public RewardBundle {
        money = Math.max(0.0, money);
        taCoins = Math.max(0L, taCoins);
        items = items == null ? List.of() : List.copyOf(items);
        commands = commands == null ? List.of() : List.copyOf(commands);
    }

    public boolean isEmpty() {
        return money <= 0.0 && taCoins <= 0L && items.isEmpty() && commands.isEmpty();
    }
}
