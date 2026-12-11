package com.mlc.mlcbot.management.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

class AiVisionGeometryTest {
    @Test void hemisphereUsesYawAndPitchInThreeDimensions() {
        World world = mock(World.class);
        Location eye = new Location(world, 0, 64, 0, 0, 0);
        assertTrue(AiPerception.inForwardHemisphere(eye, new Location(world, 0,64,5)));
        assertFalse(AiPerception.inForwardHemisphere(eye, new Location(world, 0,64,-5)));
        eye.setYaw(180);
        assertTrue(AiPerception.inForwardHemisphere(eye, new Location(world, 0,64,-5)));
        assertFalse(AiPerception.inForwardHemisphere(eye, new Location(world, 0,64,5)));
        eye.setPitch(-90);
        assertTrue(AiPerception.inForwardHemisphere(eye, new Location(world, 0,70,0)));
        assertFalse(AiPerception.inForwardHemisphere(eye, new Location(world, 0,60,0)));
    }
}
