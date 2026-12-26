package com.mlc.mlc.totalassault.boss.weaver;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.*;

class WeaverTacticsTest {
    @Test void wallBudgetExtendsShortVisitsAndCapsLongOnes() {
        assertEquals(116,WeaverSkills.patrolTicks(300,1000));
        assertEquals(170,WeaverSkills.patrolTicks(0,1000));
        assertEquals(78,WeaverSkills.patrolTicks(850,1000));
    }

    @Test void wallRemainsLimitedToUnlockedTiers() {
        for (var id : new String[]{"normal","hard","hardcore","ex","ins","tm","lu"}) {
            var pool = WeaverSkills.rotationFor(WeaverDifficulty.of(id));
            assertEquals(id.equals("ins") || id.equals("tm") || id.equals("lu"),pool.contains(WALL));
            assertFalse(pool.contains(ULTIMATE));
            assertFalse(pool.contains(RAGE));
            assertFalse(pool.contains(EMERGE));
        }
    }
}
