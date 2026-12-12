package dev.lsposed.fluidcloud;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.lsposed.fluidcloud.CapsuleMarqueeOptions.Mode.*;

public class CapsuleMarqueeOptionsTest {
    @Test public void optionsAreOptInAndSurviveConfigCopies() {
        assertEquals(CapsuleMarqueeOptions.DEFAULTS, CapsuleMarqueeOptions.from(Map.of()));
        var values = Map.of(CapsuleMarqueeOptions.ENABLED, true, CapsuleMarqueeOptions.SPEED, 200,
                CapsuleMarqueeOptions.PAUSE, -1, CapsuleMarqueeOptions.REPEATS, 0);
        assertFalse(CloudConfig.from(values).capsuleMarquee().enabled());
        var config = CloudConfig.from(Map.of("enabled", true, CapsuleMarqueeOptions.ENABLED, true,
                CapsuleMarqueeOptions.SPEED, 200, CapsuleMarqueeOptions.PAUSE, -1, CapsuleMarqueeOptions.REPEATS, 0,
                CapsuleMarqueeOptions.REVERSE, true, CapsuleMarqueeOptions.STOP_AT_END, true,
                CapsuleMarqueeOptions.MODE, SCROLL_ICON.ordinal(), CapsuleMarqueeOptions.FOLLOW_ICON, true,
                CapsuleMarqueeOptions.AVOID_CUTOUT, true));
        var options = new CapsuleMarqueeOptions(true, 100, 0, 0, true, true, SCROLL_ICON, true, true, 0);
        assertEquals(options, config.capsuleMarquee());
        assertEquals(options, config.forOrientation(true).withCapsuleOnTop(true).capsuleMarquee());
    }

    @Test public void cameraWidthIsRetainedIndependentlyOfTheSwitchAndBounded() {
        String width = CapsuleMarqueeOptions.CUTOUT_WIDTH;
        assertEquals(0, CapsuleMarqueeOptions.from(Map.of(width, -8)).cutoutWidthDp());
        assertEquals(0, CapsuleMarqueeOptions.from(Map.of(width, "12")).cutoutWidthDp());
        assertEquals(96, CapsuleMarqueeOptions.from(Map.of(width, 200)).cutoutWidthDp());
        var options = CapsuleMarqueeOptions.from(Map.of(width, 23));
        assertEquals(23, options.cutoutWidthDp());
        assertFalse(options.avoidCutout());
        assertFalse(options.followIcon());
    }

    @Test public void savedScrollModeKeepsOldConfigurationsInTheNativeTextArea() {
        String mode = CapsuleMarqueeOptions.MODE;
        assertEquals(TEXT_AREA, CapsuleMarqueeOptions.from(Map.of()).mode());
        assertEquals(TEXT_AREA, CapsuleMarqueeOptions.from(Map.of(mode, -1)).mode());
        assertEquals(TEXT_AREA, CapsuleMarqueeOptions.from(Map.of(mode, 3)).mode());
        assertEquals(FIXED_ICON, CapsuleMarqueeOptions.from(Map.of(mode, 1)).mode());
        assertEquals(SCROLL_ICON, CapsuleMarqueeOptions.from(Map.of(mode, 2)).mode());
    }

    @Test public void scrollsAtConfiguredSpeedAndStopsAfterRepeats() {
        var options = CapsuleMarqueeOptions.from(Map.of(CapsuleMarqueeOptions.ENABLED, true,
                CapsuleMarqueeOptions.SPEED, 50, CapsuleMarqueeOptions.PAUSE, 500));
        assertEquals(new CapsuleMarqueeOptions.Frame(0, 500), options.frame(100, 180, 2, 0));
        assertEquals(new CapsuleMarqueeOptions.Frame(50, 16), options.frame(100, 180, 2, 1_000));
        assertEquals(new CapsuleMarqueeOptions.Frame(100, 500), options.frame(100, 180, 2, 1_500));
        assertEquals(new CapsuleMarqueeOptions.Frame(140, 16), options.frame(100, 180, 2, 2_400));
        assertEquals(new CapsuleMarqueeOptions.Frame(0, 500), options.frame(100, 180, 2, 2_800));
        assertEquals(new CapsuleMarqueeOptions.Frame(0, -1), options.frame(100, 180, 2, 5_600));
        assertEquals(new CapsuleMarqueeOptions.Frame(0, -1), options.frame(0, 80, 2, 0));
    }

    @Test public void unlimitedModeDoesNotStopAtARoundBoundary() {
        var options = new CapsuleMarqueeOptions(true, 20, 0, 0, true, true, TEXT_AREA);
        assertEquals(new CapsuleMarqueeOptions.Frame(20, 16), options.frame(40, 60, 1, 22_000));
        assertEquals(new CapsuleMarqueeOptions.Frame(50, 16), options.frame(40, 60, 1, 23_500));
        assertEquals(40.02f, options.frame(40, 60, 1, 23_999).offset(), 0.001f);
        assertEquals(new CapsuleMarqueeOptions.Frame(40, 16), options.frame(40, 60, 1, 24_000));
    }

    @Test public void reversedMotionStartsAtTheTailAndWrapsContinuously() {
        var options = new CapsuleMarqueeOptions(true, 50, 500, 0, true, false, TEXT_AREA);
        assertEquals(new CapsuleMarqueeOptions.Frame(100, 500), options.frame(100, 180, 2, 0));
        assertEquals(new CapsuleMarqueeOptions.Frame(75, 16), options.frame(100, 180, 2, 750));
        assertEquals(new CapsuleMarqueeOptions.Frame(0, 500), options.frame(100, 180, 2, 1_500));
        assertEquals(new CapsuleMarqueeOptions.Frame(140, 16), options.frame(100, 180, 2, 2_400));
        assertEquals(100.1f, options.frame(100, 180, 2, 2_799).offset(), 0.001f);
        assertEquals(new CapsuleMarqueeOptions.Frame(100, 500), options.frame(100, 180, 2, 2_800));
    }

    @Test public void finalEdgeIsIndependentOfDirection() {
        for (boolean reverse : new boolean[]{false, true}) {
            for (boolean stopAtEnd : new boolean[]{false, true}) {
                var options = new CapsuleMarqueeOptions(true, 50, 500, 2, reverse, stopAtEnd, TEXT_AREA);
                long finalArrival = reverse == stopAtEnd ? 5_600 : 4_300;
                var resting = new CapsuleMarqueeOptions.Frame(stopAtEnd ? 100 : 0, -1);
                assertTrue(options.frame(100, 180, 2, finalArrival - 1).delay() > 0);
                assertEquals(resting, options.frame(100, 180, 2, finalArrival));
                assertEquals(resting, options.frame(100, 180, 2, 12_000));
            }
        }
    }
}
