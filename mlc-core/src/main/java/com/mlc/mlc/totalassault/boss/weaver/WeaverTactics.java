package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill;

import java.util.EnumMap;
import java.util.List;

import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.*;

/** 只在已解锁且可施放的招式中选择。越久没用的招式优先级越高。 */
final class WeaverTactics {
    private final EnumMap<Skill, Integer> used = new EnumMap<>(Skill.class);
    private final List<Skill> skills;
    private int casts;

    WeaverTactics(List<Skill> skills) { this.skills = skills; }

    Skill select(int cursor, double distance, boolean broodAlive, boolean flowerAlive, boolean camping,
                 boolean canClimb, boolean clearSight, boolean canJump, boolean pillarsActive) {
        Skill best = null;
        int score = Integer.MIN_VALUE;
        for (int offset = 0; offset < skills.size(); offset++) {
            Skill s = skills.get((cursor + offset) % skills.size());
            int since = casts - used.getOrDefault(s, -1);
            if (since == 0) continue;
            int priority = switch (s) {
                case BITE -> distance <= BITE.radius && clearSight ? 7 : -1;
                case STAB -> distance <= STAB.radius && clearSight ? 6 : -1;
                case SILK -> clearSight && distance <= 24 ? (distance >= 4 && distance <= 12 ? 5 : 1) : -1;
                case DASH -> clearSight && distance >= 4 && distance <= 13 ? 6 : -1;
                case SLAM -> canJump && distance <= 14 ? (distance > 7 ? 6 : 2) : -1;
                case PULL -> clearSight && distance > 6 && distance <= 24 && since >= 2 ? 7 : -1;
                case AWAKEN -> !pillarsActive && since >= 4 ? 5 : -1;
                case SUMMON -> !broodAlive && since >= 3 ? 7 : -1;
                case WALL -> canClimb && since >= 5 ? 8 : -1;
                case BURROW -> since >= 3 ? (clearSight ? 4 : 9) : -1;
                case BLOOM -> !flowerAlive && since >= 3 ? (camping ? 10 : 2) : -1;
                default -> -1;
            };
            if (priority >= 0 && priority + since > score) {
                best = s;
                score = priority + since;
            }
        }
        return best;
    }

    void used(Skill s) { used.put(s, ++casts); }
}
