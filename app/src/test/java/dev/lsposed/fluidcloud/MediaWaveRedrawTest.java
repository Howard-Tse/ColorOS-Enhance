package dev.lsposed.fluidcloud;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaWaveRedrawTest {
    private static void paint(MediaWaveRedraw redraw, MediaWaveEnvelope envelope, float height, float width) {
        for (int i = 0; i < envelope.size(); i++) redraw.record(i, envelope.at(i));
        redraw.finish(envelope.size(), height, width);
    }

    @Test public void smallStepsAccumulateUntilPaintedAndEachViewHasItsOwnPixelScale() {
        var envelope = new MediaWaveEnvelope();
        var small = new MediaWaveRedraw();
        var large = new MediaWaveRedraw();
        assertTrue(small.needed(envelope, false));
        paint(small, envelope, 20, 0);
        paint(large, envelope, 50, 0);
        envelope.sample(new MediaWaveLevels(.02f, 0, 0, 0, 0, 0));
        envelope.step(16);
        assertFalse(small.needed(envelope, false));
        assertTrue(large.needed(envelope, false));
        envelope.step(16);
        assertFalse(small.needed(envelope, false));
        envelope.step(16);
        assertTrue(small.needed(envelope, false));
        assertTrue("A request without a draw must not change the baseline", small.needed(envelope, false));
        paint(small, envelope, 20, 0);
        assertFalse(small.needed(envelope, false));
    }

    @Test public void widthAloneCanTriggerRedrawAndCountChangesAlwaysRepaint() {
        var envelope = new MediaWaveEnvelope();
        var redraw = new MediaWaveRedraw();
        paint(redraw, envelope, 0, 1);
        envelope.configure(MediaWaveOptions.from(Map.of("wave_bar_count", 36, "wave_spring", true)));
        assertTrue(redraw.needed(envelope, false));
        paint(redraw, envelope, 0, 1);
        float[] levels = new float[36];
        levels[35] = 1;
        envelope.sample(new MediaWaveLevels(levels));
        envelope.step(60);
        assertTrue(redraw.needed(envelope, false));
    }

    @Test public void pauseDrawsTheExactRestingDotsOnceEvenWithSubpixelTail() {
        var envelope = new MediaWaveEnvelope();
        envelope.configure(MediaWaveOptions.from(Map.of("wave_spring", true)));
        envelope.sample(new MediaWaveLevels(.8f, 0, 0, 0, 0, 0));
        for (int i = 0; i < 60; i++) envelope.step(16);
        var redraw = new MediaWaveRedraw();
        paint(redraw, envelope, 20, 1);
        envelope.pause();
        int steps = 0, draws = 0;
        while (envelope.moving() && steps < 100) {
            steps++;
            boolean moving = envelope.step(16);
            if (!moving) {
                assertFalse(redraw.needed(envelope, false));
                assertTrue(redraw.needed(envelope, true));
            }
            if (redraw.needed(envelope, !moving)) {
                paint(redraw, envelope, 20, 1);
                draws++;
            }
        }
        assertTrue(draws > 0 && draws < steps);
        assertFalse(envelope.moving());
        assertEquals(0, envelope.at(0), 0);
        assertFalse(redraw.needed(envelope, true));
    }
}
