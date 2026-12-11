package dev.howard.colorosenhance.navigation;

import static org.junit.Assert.*;

import android.content.ComponentName;
import android.graphics.Color;
import android.graphics.Rect;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationFooterFillTest {
    @Test public void samplesOnlyAboveTheEffectiveInsetAndRejectsZero() {
        var screen = new Rect(0, 0, 1260, 2760);
        assertEquals(new Rect(126, 2623, 1134, 2695),
                NavigationFooterFill.sampleArea(screen, screen, new Rect(0, 2704, 1260, 2760), 3));
        assertEquals(new Rect(126, 2655, 1134, 2727),
                NavigationFooterFill.sampleArea(screen, screen, new Rect(0, 2736, 1260, 2760), 3));
        assertNull(NavigationFooterFill.sampleArea(screen, screen, new Rect(0, 2760, 1260, 2760), 3));
    }

    @Test public void samplesTheAppSurfaceLocallyWhenContentStopsAtTheInset() {
        var screen = new Rect(0, 0, 1260, 2760);
        var inset = new Rect(0, 2704, 1260, 2760);
        assertEquals(new Rect(126, 2543, 1134, 2615), NavigationFooterFill.sampleArea(
                screen, new Rect(0, 80, 1260, 2704), inset, 3));
        assertNull(NavigationFooterFill.sampleArea(screen, new Rect(0, 80, 1260, 2600), inset, 3));
    }

    @Test public void applicationSurfaceBandUsesTheEffectiveInsetInTaskCoordinates() {
        var screen = new Rect(10, 70, 1270, 2830);
        var inset = new Rect(10, 2774, 1270, 2830);
        assertEquals(new Rect(0, 2704, 1260, 2760), NavigationFooterFill.surfaceBand(screen, screen, inset));
        assertNull(NavigationFooterFill.surfaceBand(new Rect(20, 80, 1270, 2830), screen, inset));
        assertNull(NavigationFooterFill.surfaceBand(screen, screen, new Rect(10, 2830, 1270, 2830)));
    }

    @Test public void colorRequiresAnOpaqueConsensusRatherThanSamplingTextOrMixedContent() {
        int cyan = 0xff4ec4e0;
        int[] pixels = new int[72];
        Arrays.fill(pixels, cyan);
        Arrays.fill(pixels, 0, 12, Color.BLACK);
        assertEquals(Integer.valueOf(cyan), NavigationFooterFill.dominantColor(pixels));
        Arrays.fill(pixels, 0, 34, Color.WHITE);
        assertNull(NavigationFooterFill.dominantColor(pixels));
        Arrays.fill(pixels, Color.TRANSPARENT);
        assertNull(NavigationFooterFill.dominantColor(pixels));
    }

    @Test public void lightAndDarkUseTheRegionSamplersLumaAndCarryAnExactWindowOwner() {
        var activity = new ComponentName("com.example.app", "com.example.app.HomeActivity");
        var light = new NavigationFooterFill(activity, 20, 0, 1260, 56, 0xff4ec4e0, 34);
        var dark = new NavigationFooterFill(activity, 20, 0, 1260, 56, 0xff222222, 34);
        assertTrue(light.luma() > .65f);
        assertTrue(dark.luma() < .5f);
        assertEquals(light, NavigationFooterFill.read(light.bundle()));
        assertEquals(light.forSeedlingOverlay(), NavigationFooterFill.read(light.forSeedlingOverlay().bundle()));
        var stale = light.bundle();
        stale.putInt("rotation", 1);
        assertNull(NavigationFooterFill.read(stale));
    }

    @Test public void stablePageChangesConfirmQuicklyEvenWhenTheColorsHaveSimilarLuma() {
        var samples = new NavigationFooterFill.Samples();
        int cyan = 0xff4ec4e0, green = 0xff61c9a1;

        var initial = samples.observe(true, cyan, 100);
        assertNull(initial.color());
        assertEquals(48, initial.delay());
        assertEquals(Integer.valueOf(cyan), samples.observe(true, cyan, 148).color());

        var changed = samples.observe(true, green, 328);
        assertEquals(Integer.valueOf(cyan), changed.color());
        assertEquals(48, changed.delay());
        var confirmed = samples.observe(true, green, 376);
        assertEquals(Integer.valueOf(green), confirmed.color());
        assertEquals(180, confirmed.delay());
    }

    @Test public void transientMixedPixelsKeepTheSameWindowColorAndPersistentMixedPixelsReleaseIt() {
        var samples = new NavigationFooterFill.Samples();
        samples.observe(true, Color.WHITE, 0);
        samples.observe(true, Color.WHITE, 48);
        assertEquals(Integer.valueOf(Color.WHITE), samples.observe(true, null, 228).color());
        assertEquals(48, samples.observe(true, null, 276).delay());
        assertNull(samples.observe(true, null, 428).color());
    }

    @Test public void rejectedReadsAndWindowChangesDiscardBothTheOldColorAndPendingConfirmation() {
        var samples = new NavigationFooterFill.Samples();
        samples.observe(true, Color.WHITE, 0);
        samples.observe(true, Color.WHITE, 48);
        samples.observe(true, Color.BLACK, 228);
        assertNull(samples.observe(false, Color.BLACK, 276).color());
        assertNull(samples.observe(true, Color.BLACK, 456).color());
        samples.reset();
        assertNull(samples.observe(true, Color.BLACK, 504).color());
        assertEquals(Integer.valueOf(Color.BLACK), samples.observe(true, Color.BLACK, 552).color());
    }

    @Test public void returningToTheSameWindowStartsFromItsPreviouslyConfirmedColor() {
        var samples = new NavigationFooterFill.Samples();
        samples.resume(Color.WHITE);
        assertEquals(Integer.valueOf(Color.WHITE), samples.observe(true, Color.BLACK, 100).color());
        assertEquals(Integer.valueOf(Color.BLACK), samples.observe(true, Color.BLACK, 148).color());
    }
}
