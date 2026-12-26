package com.mlc.mlc.totalassault.boss;

import com.mlc.mlc.totalassault.boss.saint.Saint;
import com.mlc.mlc.totalassault.boss.testboss.Testboss;
import com.mlc.mlc.totalassault.boss.weaver.RuinsWeaver;
import com.mlc.mlc.totalassault.boss.wyvern.Wyvern;

import java.util.Map;
import java.util.Optional;

/** 根据活动配置查找已经实现的 Boss。 */
public final class BossRegistry {
    private final Map<String, AssaultBoss> bosses;

    public BossRegistry() {
        AssaultBoss testBoss = new Testboss();
        AssaultBoss saint = new Saint();
        AssaultBoss weaver = new RuinsWeaver();
        AssaultBoss wyvern = new Wyvern();
        bosses = Map.of(testBoss.id(), testBoss, saint.id(), saint, weaver.id(), weaver, wyvern.id(), wyvern);
    }

    public Optional<AssaultBoss> find(String id) {
        return Optional.ofNullable(bosses.get(id));
    }
}
