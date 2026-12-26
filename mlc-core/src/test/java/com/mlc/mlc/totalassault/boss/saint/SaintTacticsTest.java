package com.mlc.mlc.totalassault.boss.saint;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.mlc.mlc.totalassault.boss.saint.SaintDifficulty.Skill.*;

class SaintTacticsTest {
    @Test void phaseSkillsAreSeparateFromOrdinaryRites() {
        var stats = SaintDifficulty.of("lu");
        assertEquals(0,SaintRites.phase(.71));
        assertEquals(AWAKEN,SaintRites.stageSkill(stats,SaintRites.phase(.70)));
        assertEquals(MIRROR_SPLIT,SaintRites.stageSkill(stats,SaintRites.phase(.60)));
        assertEquals(LAST_PRAYER,SaintRites.stageSkill(stats,SaintRites.phase(.30)));
        assertEquals(50,SaintRites.prayerHealth(30,100),.001);
        assertEquals(100,SaintRites.prayerHealth(88,100),.001);
        for (var id : new String[]{"normal","hard","hardcore","ex","ins","tm","lu"}) {
            var tier = SaintDifficulty.of(id);
            var pool = SaintRites.rotationFor(tier);
            assertTrue(pool.stream().allMatch(tier::hasSkill));
            for (var s : new SaintDifficulty.Skill[]{AWAKEN,MIRROR_SPLIT,LAST_PRAYER,ULTIMATE})
                assertFalse(pool.contains(s));
        }
    }
}
