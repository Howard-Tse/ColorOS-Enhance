package dev.lsposed.fluidcloud;

import org.junit.Test;
import static org.junit.Assert.*;

public class MediaWaveFrameClockTest {
    @Test public void highRefreshPanelsKeepBothCadencesAndMeasureRealElapsedTime() {
        for (boolean spring : new boolean[]{false, true}) {
            for (int hz : new int[]{30, 60, 90, 120, 144}) {
                var clock = new MediaWaveFrameClock();
                clock.start(0);
                int steps = 0;
                long last = 0;
                for (int i = 1; i <= hz * 5; i++) {
                    long now = i * 1_000_000_000L / hz;
                    float elapsed = clock.advance(now, spring);
                    if (elapsed == 0) continue;
                    assertEquals((now - last) / 1e6, elapsed, .00001);
                    assertEquals(0, clock.advance(now, spring), 0);
                    last = now;
                    steps++;
                }
                assertEquals("hz=" + hz, Math.min(hz, spring ? 60 : 30) * 5, steps);
            }
        }
    }

    @Test public void stallDoesNotTriggerCatchUpAndRestartForgetsHiddenTime() {
        var clock = new MediaWaveFrameClock();
        clock.start(10_000_000L);
        assertEquals(0, clock.advance(9_000_000L, true), 0);
        assertEquals(6, clock.advance(16_000_000L, true), 0);
        assertEquals(200, clock.advance(216_000_000L, true), 0);
        assertEquals(0, clock.advance(224_000_000L, true), 0);
        clock.stop();
        assertFalse(clock.running());
        assertEquals(0, clock.advance(240_000_000L, true), 0);
        clock.start(5_000_000_000L);
        assertEquals(8, clock.advance(5_008_000_000L, true), 0);
    }
}
