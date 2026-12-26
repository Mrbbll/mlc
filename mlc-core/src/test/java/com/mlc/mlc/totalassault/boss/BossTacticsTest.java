package com.mlc.mlc.totalassault.boss;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BossTacticsTest {
    enum Attack { BEAM, STRIKE }

    @Test void avoidsRepeatedMissesAndRecoversAfterAHit() {
        var t = new BossTactics<>(Attack.class);
        t.cast(Attack.BEAM,true);
        int first = t.score(Attack.BEAM);
        t.cast(Attack.BEAM,true);
        assertTrue(t.score(Attack.BEAM) < first);
        t.hit(Attack.BEAM);
        assertTrue(t.score(Attack.BEAM) > first);
        t.cast(Attack.STRIKE,true);
        t.interrupt(Attack.STRIKE);
        assertEquals(t.score(Attack.BEAM),t.score(Attack.STRIKE));
        assertDoesNotThrow(() -> t.interrupt(null));
    }

    @Test void predictionIsCappedAndDoesNotMoveTheLockedLocation() {
        var t = new BossTactics<>(Attack.class);
        for (int i=0;i<30;i++) t.sample(new Location(null,i*.4,66,0),14,true);
        Location at = new Location(null,12,66,0);
        Location lock = t.predict(at,40);
        assertEquals(14.5,lock.getX(),.001);
        assertEquals(12,at.getX(),.001);
        t.sample(new Location(null,-20,66,0),3,false);
        assertEquals(12,t.predict(at,40).getX(),.001);
        assertEquals(14.5,lock.getX(),.001);
    }

    @Test void rangeCoverAndStationarySignalsExpire() {
        var t = new BossTactics<>(Attack.class);
        for (int i=0;i<40;i++) t.sample(new Location(null,0,65,0),14,false);
        assertTrue(t.camping() && t.kiting() && t.covered());
        for (int i=0;i<14;i++) t.sample(new Location(null,i*.2,65,0),2,true);
        assertTrue(t.pressed());
        assertFalse(t.camping() || t.covered() || t.kiting());
    }
}
