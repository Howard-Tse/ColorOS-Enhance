package dev.lsposed.fluidcloud;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class CapsuleAvoidanceTest {
    @Test public void stockByDefaultAndOnUnrecognisedValues() {
        assertSame(CapsuleAvoidance.DEFAULT, CapsuleAvoidance.from(Map.of("enabled", true)));
        assertSame(CapsuleAvoidance.DEFAULT, CapsuleAvoidance.from(Map.of("capsule_avoid_mode", 1)));
        for (Object raw : new Object[]{"1", -1, 3, true})
            assertSame(CapsuleAvoidance.DEFAULT, CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", raw)));
    }

    @Test public void splitAndLinkedGapsKeepTheirQuarterDpPrecision() {
        var rules = CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 1,
                "capsule_avoid_left", 9, "capsule_avoid_right", 70, "capsule_avoid_vertical", 55,
                "capsule_avoid_follow", false, "capsule_avoid_landscape_sync", false,
                "capsule_avoid_landscape_left", -5, "capsule_avoid_landscape_right", 47));
        assertEquals(new CapsuleAvoidance.Gaps(2.25f, 2.25f, 10), rules.portrait());
        assertEquals(new CapsuleAvoidance.Gaps(0, 11.75f, 0), rules.landscape());
        assertTrue(rules.protect());
    }

    @Test public void onlyIntersectingSlicesOfRoundedAndContinuousCornersCount() {
        var rules = CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 1));
        assertTrue(Float.isNaN(rules.inset(100, 20, 60, 0, 20, 0, 1)));
        assertTrue(Float.isNaN(rules.inset(100, 20, 60, 64, 85, 4, 1)));
        assertEquals(4, rules.inset(100, 20, 60, 0, 24, 4, 1), .001);
        assertEquals(4, rules.inset(100, 20, 60, 52, 70, 0, 1), .001);
        assertEquals(0, rules.inset(100, 20, 60, 32, 45, 0, 1), .001);
        var smooth = CapsuleAvoidance.from(Map.of("enabled", true, "capsule_avoid_mode", 1,
                "capsule_corners_enabled", true, "capsule_corner_dp", 20, "capsule_continuous_corners", true));
        assertEquals(3.8f, smooth.inset(100, 0, 40, 0, 3.8f, 0, 1), .002);
        float last = 21;
        for (float y = .05f; y < 21; y += .05f) {
            float inset = smooth.inset(100, 0, 40, 0, y, 0, 1);
            assertTrue(inset >= 0 && inset <= last);
            last = inset;
        }
    }
}
