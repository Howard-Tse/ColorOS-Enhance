package dev.howard.colorosenhance.navigation;

import static org.junit.Assert.*;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationAppearanceTest {
    @Test public void hardwareThumbnailReadbackRequiresSrgb() {
        assertTrue(NavigationAppearance.canReadHardwareTone(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)));
        assertFalse(NavigationAppearance.canReadHardwareTone(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.BT2020_PQ)));
        assertFalse(NavigationAppearance.canReadHardwareTone(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.BT2020_HLG)));
        assertFalse(NavigationAppearance.canReadHardwareTone(null));
    }

    @Test public void windowFlagsAndOpaqueTaskColorsDescribeTheTargetBar() {
        assertTrue(NavigationAppearance.lightNavigationBackground(16 | 8));
        assertFalse(NavigationAppearance.lightNavigationBackground(8));
        assertEquals(Boolean.TRUE, NavigationAppearance.lightOpaqueBackground(0xfff7f7f7));
        assertEquals(Boolean.FALSE, NavigationAppearance.lightOpaqueBackground(0xff202020));
        assertNull(NavigationAppearance.lightOpaqueBackground(0x80ffffff));
    }

    @Test public void cardProjectionUsesItsActualHeightAndKeepsTheBottomInset() {
        var resting = new NavigationAppearance.Shape(2740, 2750, 5);
        assertEquals(new NavigationAppearance.Shape(1370, 1375, 2.5f),
                NavigationAppearance.projectToCard(resting, 2772, 1386, 0));
        assertEquals(resting, NavigationAppearance.projectToCard(resting, 2772, 2772, 0));
        assertEquals(new NavigationAppearance.Shape(1368.5f, 1373.5f, 2.5f),
                NavigationAppearance.projectToCard(resting, 2772, 1386, -3));
        assertEquals(new NavigationAppearance.Shape(2742, 2752, 5),
                NavigationAppearance.projectToCard(resting, 2772, 2772, 2));
    }

    @Test public void handoffKeepsThePaintedToneAndThenReleasesToTheNativeSample() {
        assertEquals(1f, NavigationAppearance.blendHandoffTone(1f, 0f, 1.2f), 0f);
        assertEquals(.5f, NavigationAppearance.blendHandoffTone(1f, 0f, .5f), .001f);
        assertEquals(.2f, NavigationAppearance.blendHandoffTone(1f, .2f, 0f), 0f);
        assertEquals(.5f, NavigationAppearance.blendHandoffTone(0f, 1f, .5f), .001f);
    }

    @Test public void returningToTheOriginalAppExcludesHomeAndTaskSwitches() {
        assertTrue(NavigationAppearance.restoresOriginalApp(false, 0));
        assertFalse(NavigationAppearance.restoresOriginalApp(true, 0));
        assertFalse(NavigationAppearance.restoresOriginalApp(false, 1));
        assertFalse(NavigationAppearance.restoresOriginalApp(false, -1));
    }

    @Test public void handoffToneWaitsForAStableMatchFromTheRestoredWindow() {
        var tone = new NavigationAppearance.HandoffTone(1f, 0, 1_000);
        assertTrue(Float.isNaN(tone.stableTarget(1f, 50, false, false, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(1f, 200, true, false, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(0f, 250, true, false, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(1f, 310, true, false, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(1f, 469, true, false, 160)));
        assertEquals(1f, tone.stableTarget(1f, 470, true, false, 160), 0f);
    }

    @Test public void openingToneIgnoresTheInitialMatchAndWaitsThroughALateSampleChange() {
        var tone = new NavigationAppearance.HandoffTone(1f, 200, 1_000);
        assertTrue(Float.isNaN(tone.stableTarget(1f, 0, true, true, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(1f, 160, true, true, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(1f, 200, true, true, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(.7f, 318, true, true, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(1f, 330, true, true, 160)));
        assertTrue(Float.isNaN(tone.stableTarget(1f, 489, true, true, 160)));
        assertEquals(1f, tone.stableTarget(1f, 490, true, true, 160), 0f);
    }

    @Test public void aStableTargetCanCorrectInBothDirectionsOnlyWithTheRightOwner() {
        for (float initial : new float[]{0f, .5f, 1f}) {
            float opposite = initial == 0f ? 1f : 0f;
            var tone = new NavigationAppearance.HandoffTone(initial, 200, 1_000);
            assertTrue(Float.isNaN(tone.stableTarget(opposite, 210, true, true, 160)));
            assertTrue(Float.isNaN(tone.stableTarget(opposite, 350, true, false, 160)));
            assertTrue(Float.isNaN(tone.stableTarget(opposite, 410, true, true, 160)));
            assertTrue(Float.isNaN(tone.stableTarget(opposite, 569, true, true, 160)));
            assertEquals(opposite, tone.stableTarget(opposite, 570, true, true, 160), 0f);
        }
    }

    @Test public void movingAppSamplesAreIneligibleEvenWhenTheTaskAlreadyHasFocus() {
        assertFalse(NavigationAppearance.sampledAfterLanding(440, 600, 120, 32));
        assertFalse(NavigationAppearance.sampledAfterLanding(620, 600, 120, 32));
        assertFalse(NavigationAppearance.sampledAfterLanding(663, 600, 632, 32));
        assertTrue(NavigationAppearance.sampledAfterLanding(664, 600, 632, 32));
    }

    @Test public void aCurrentLightRequestCanRefineAGenericBlackThemeInEitherSystemMode() {
        var guess = NavigationAppearance.openingToneFromTheme(false, false, null, false, null);
        assertEquals(Boolean.FALSE, guess.light());
        assertSame(guess, guess.withWindowRequest(false));
        assertEquals(Boolean.TRUE, guess.withWindowRequest(true).light());
        var qq = NavigationAppearance.openingToneFromTheme(false, false, null, false, true);
        assertEquals(Boolean.TRUE, qq.light());
        assertEquals(NavigationAppearance.ToneSource.TASK_HINT, qq.source());
        var dark = NavigationAppearance.openingToneFromTheme(false, false, null, false, null);
        assertEquals(Boolean.FALSE, dark.light());
        assertEquals(NavigationAppearance.ToneSource.THEME_HINT, dark.source());
    }

    @Test public void launchKeepsTheVisiblePartOfAHandleExtendingBelowTheScreen() {
        var display = new android.graphics.Point(1272, 2772);
        var task = new android.graphics.Rect(0, 0, display.x, display.y);
        assertEquals(new android.graphics.Rect(394, 2622, 877, 2772),
                NativeNavigationLaunch.visibleHandleFrame(new android.graphics.Rect(394, 2622, 877, 2776), task, display));
        assertNull(NativeNavigationLaunch.visibleHandleFrame(
                new android.graphics.Rect(394, 2776, 877, 2910), task, display));
    }
    @Test public void widthsUseEachNativeLayoutAndRestoreWithoutCompounding() {
        var width = new NavigationAppearance.Width();
        var wide = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true, NavigationAppearance.LENGTH, 150));
        assertEquals(150, width.update(100, false, wide));
        assertEquals(150, width.update(150, false, wide));
        assertEquals(120, width.update(80, true, wide));
        assertEquals(80, width.update(120, false, NavigationAppearance.from(Map.of())));
    }

    @Test public void pressAndVerticalOffsetFitTheNativeDrawingViewport() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.THICKNESS, 200, NavigationAppearance.BOTTOM, 15));
        var idle = style.shape(160, 40, 6, 6, 5, 3, 2);
        var pressed = style.shape(160, 40, 6, 24, 5, 3, 2);
        assertEquals(new NavigationAppearance.Shape(20, 32, 6), idle);
        assertEquals(new NavigationAppearance.Shape(0, 32, 16), pressed);
    }

    @Test public void differentBackgroundTintsBlendAndKeepTheNativeAlpha() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.DARK_BACKGROUND, "ff0000", NavigationAppearance.LIGHT_BACKGROUND, "#0000FF"));
        assertEquals(0x90ff0000, style.color(0x90cccccc, 0));
        int halfway = style.color(0x90cccccc, .5f);
        assertEquals(0x90, halfway >>> 24);
        assertTrue(((halfway >> 16) & 255) > 0 && (halfway & 255) > 0);
        assertEquals(0x900000ff, style.color(0x90cccccc, 1));
    }

    @Test public void missingOrInvalidColorsKeepTheirOwnNativeEndpoint() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.DARK_BACKGROUND, "bad", NavigationAppearance.LIGHT_BACKGROUND, "102030"));
        assertEquals(0x80dddddd, style.color(0x80dddddd, 0f));
        assertEquals(0x80102030, style.color(0x80dddddd, 1f));
        assertEquals("", NavigationAppearance.normalizeColor(" "));
        assertEquals("#AABB00", NavigationAppearance.normalizeColor(" aabb00 "));
        assertNull(NavigationAppearance.normalizeColor("#aabb"));
    }

    @Test public void opacityUsesTheNativeTransitionWithIndependentEndpoints() {
        int bright = 0xdfffffff, faded = 0x7fffffff;
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.OPACITY_ENABLED, true,
                NavigationAppearance.IDLE_OPACITY, 40, NavigationAppearance.ACTIVE_OPACITY, 100));
        assertTrue(style.changesDrawing());
        assertFalse(style.enabled());
        assertEquals(0x66ffffff, style.opacityColor(faded, bright, faded, true, 0));
        assertEquals(0xb3ffffff, style.opacityColor(0xafffffff, bright, faded, true, 0));
        assertEquals(0xffffffff, style.opacityColor(bright, bright, faded, false, 0));
        assertFalse(NavigationAppearance.from(Map.of()).changesDrawing());
    }

    @Test public void equalOpacitySettingsCancelNativeAlphaAndBrightnessChanges() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.OPACITY_ENABLED, true,
                NavigationAppearance.IDLE_OPACITY, 80, NavigationAppearance.ACTIVE_OPACITY, 80));
        int bright = 0xffffeeee, faded = 0x8faaaabb;
        assertEquals(0xccffeeee, style.opacityColor(bright, bright, faded, false, 0));
        assertEquals(0xccffeeee, style.opacityColor(faded, bright, faded, true, 0));
    }

    @Test public void hiddenIdleStillInterpolateThroughIntermediateAlpha() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.OPACITY_ENABLED, true,
                NavigationAppearance.IDLE_OPACITY, 0, NavigationAppearance.ACTIVE_OPACITY, 100,
                NavigationAppearance.IDLE_DELAY, 35));
        assertEquals(3500L, style.idleDelayMillis());
        assertTrue(style.animateOpacity());
        assertEquals(0x00335566, style.opacityAt(0xff335566, 0f, 0f));
        assertEquals(0x80335566, style.opacityAt(0xff335566, 0f, .5f));
        assertEquals(0xff335566, style.opacityAt(0xff335566, 0f, 1f));
    }

    @Test public void opacityTimingDefaultsAndRejectsUnsupportedDelayValues() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.IDLE_DELAY, 3,
                NavigationAppearance.OPACITY_ANIMATION, false));
        assertEquals(2000L, style.idleDelayMillis());
        assertFalse(style.animateOpacity());
        assertTrue(NavigationAppearance.from(Map.of()).animateOpacity());
    }

    @Test public void aTransitionUsesActiveOpacityAndKeepsTheBackgroundTint() {
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.OPACITY_ENABLED, true, NavigationAppearance.IDLE_OPACITY, 35,
                NavigationAppearance.ACTIVE_OPACITY, 80, NavigationAppearance.DARK_BACKGROUND, "#AABBCC"));
        assertEquals(0xccaabbcc, style.activeColor(0xffffff, 0f));
        var stock = NavigationAppearance.from(Map.of());
        assertEquals(0xbfffffff, stock.activeColor(0xbfffffff, 0f));
    }

    @Test public void openingUsesOpaqueTargetContentAndLeavesMissingHintsUnknown() {
        var light = NavigationAppearance.openingToneFromTheme(null, false, true, false, false);
        var dark = NavigationAppearance.openingToneFromTheme(false, true, false, true, true);
        assertEquals(Boolean.TRUE, light.light());
        assertEquals(Boolean.FALSE, dark.light());
        assertSame(dark, dark.withWindowRequest(true));
        assertNull(NavigationAppearance.openingToneFromTheme(null, false, null, null, false).light());
    }

    @Test public void snapshotToneIgnoresTheIndicatorAndRejectsMixedFooterColors() {
        int[] footer = new int[48];
        java.util.Arrays.fill(footer, 0xffeeeeee);
        java.util.Arrays.fill(footer, 9, 15, 0xff000000);
        java.util.Arrays.fill(footer, 33, 39, 0xff000000);
        assertEquals(Boolean.TRUE, NavigationAppearance.footerTone(footer));
        java.util.Arrays.fill(footer, 24, 48, 0xff000000);
        assertNull(NavigationAppearance.footerTone(footer));
        java.util.Arrays.fill(footer, 0xff202020);
        assertEquals(Boolean.FALSE, NavigationAppearance.footerTone(footer));
    }

    @Test public void liveFooterReadsOpaqueBackgroundAndRejectsAnUndrawnOrMixedLayer() {
        int[] sample = new int[24];
        assertNull(NavigationAppearance.renderedFooterTone(sample));
        java.util.Arrays.fill(sample, 0xff202124);
        assertEquals(Boolean.FALSE, NavigationAppearance.renderedFooterTone(sample));
        java.util.Arrays.fill(sample, 0, 12, 0xfff8f8f8);
        assertNull(NavigationAppearance.renderedFooterTone(sample));
        java.util.Arrays.fill(sample, 12, 24, 0xfff8f8f8);
        assertEquals(Boolean.TRUE, NavigationAppearance.renderedFooterTone(sample));
    }

    @Test public void aNewWindowCanCorrectAnOldDarkPageButCannotOverrideTheRenderedFooter() {
        var old = new NavigationAppearance.OpeningTone(false, NavigationAppearance.ToneSource.PREVIOUS_SAMPLE);
        var fresh = new NavigationAppearance.OpeningTone(false, NavigationAppearance.ToneSource.RENDERED_FOOTER);
        assertEquals(Boolean.TRUE, old.withWindowRequest(true).light());
        assertSame(old, old.withWindowRequest(false));
        assertSame(fresh, fresh.withWindowRequest(true));
    }

    @Test public void desktopOpeningTracksWhiteSplashThenBlackContentWithoutWaitingForASecondRead() {
        var opening = new NavigationLaunchFooterTone.Opening(true, 0);
        var style = NavigationAppearance.from(Map.of(NavigationAppearance.ENABLED, true,
                NavigationAppearance.OPACITY_ENABLED, true, NavigationAppearance.IDLE_OPACITY, 0,
                NavigationAppearance.LIGHT_BACKGROUND, "#111111", NavigationAppearance.DARK_BACKGROUND, "#EEEEEE"));
        var icon = new NavigationAppearance.OpeningTone(false, NavigationAppearance.ToneSource.RENDERED_FOOTER);
        int[] pixels = new int[48];
        java.util.Arrays.fill(pixels, 0xffffffff);
        var splash = opening.observe(icon, NavigationAppearance.renderedFooterTone(pixels));
        assertEquals(0xff111111, style.activeColor(0, splash.intensity()));
        assertSame(splash, opening.observe(splash, null));
        java.util.Arrays.fill(pixels, 0xff000000);
        var content = opening.observe(splash, NavigationAppearance.renderedFooterTone(pixels));
        assertEquals(0xffeeeeee, style.activeColor(0, content.intensity()));
        assertSame(content, content.withWindowRequest(true));
    }

    @Test public void desktopDarkContentOverridesLightWindowRequestOnFirstReliableRead() {
        var window = new NavigationAppearance.OpeningTone(true, NavigationAppearance.ToneSource.WINDOW_REQUEST);
        var opening = new NavigationLaunchFooterTone.Opening(true, 0);
        assertSame(window, opening.observe(window, null));
        int[] pixels = new int[48];
        java.util.Arrays.fill(pixels, 0, 24, 0xff2f2f2f);
        java.util.Arrays.fill(pixels, 24, 48, 0xff181818);
        var dark = opening.observe(window, NavigationAppearance.renderedFooterTone(pixels));
        assertEquals(Boolean.FALSE, dark.light());
        assertEquals(NavigationAppearance.ToneSource.RENDERED_FOOTER, dark.source());
        var other = new NavigationLaunchFooterTone.Opening(false, 0);
        assertSame(window, other.observe(window, false));
        assertEquals(dark, other.observe(window, false));
    }

    @Test public void desktopCacheOnlyUsesTheLastTwoReadingsOfTheCompletedDestination() {
        var opening = new NavigationLaunchFooterTone.Opening(true, 0);
        var settled = new NavigationLaunchFooterTone.WarmCache();
        var warm = new NavigationLaunchFooterTone.WarmCache();
        var key = new NavigationLaunchFooterTone.WarmCache.Key(1, new android.content.ComponentName("app", "Detail"), 32, 32, 0);
        settled.remember(key, false, 0);
        var old = new NavigationAppearance.OpeningTone(false, NavigationAppearance.ToneSource.PREVIOUS_SAMPLE);
        var splash = opening.observe(old, true);
        assertEquals(Boolean.TRUE, splash.light());
        opening.observe(splash, true);
        opening.observe(splash, false);
        opening.remember(warm, settled, key, 600);
        assertEquals(Boolean.FALSE, settled.get(key, 601));
        assertNull(warm.get(key, 601));

        var next = new NavigationLaunchFooterTone.Opening(true, 700);
        next.observe(old, true);
        next.observe(splash, null);
        next.observe(splash, true);
        next.remember(warm, settled, key, 1000);
        assertNull(warm.get(key, 1001));
        next.observe(splash, true);
        next.remember(warm, settled, key, 1200);
        assertEquals(Boolean.TRUE, warm.get(key, 1201));
        assertNull(settled.get(key, 1201));
    }

    @Test public void desktopSamplingSkipsMissedSlotsAndCoversLateSplashChanges() {
        var opening = new NavigationLaunchFooterTone.Opening(true, 1000);
        assertTrue(opening.nextAt(1000) < 1100);
        assertTrue(opening.nextAt(1175) > 1175);
        assertTrue(opening.nextAt(1175) < 1245);
        assertTrue(opening.nextAt(1500) > 1500);
        assertFalse(opening.expired(1600));
        assertEquals(-1, opening.nextAt(1700));
        assertTrue(opening.expired(1701));
        var other = new NavigationLaunchFooterTone.Opening(false, 1000);
        assertEquals(1016, other.nextAt(1000));
        assertEquals(-1, other.nextAt(1300));
        assertTrue(other.expired(1381));
    }

    @Test public void settledToneExpiresAndTwoNewSamplesDisplaceThePreviousPage() {
        var cache = new NavigationLaunchFooterTone.WarmCache();
        var key = new NavigationLaunchFooterTone.WarmCache.Key(1, new android.content.ComponentName("app", "Detail"), 16, 16, 0);
        assertTrue(cache.remember(key, false, 100));
        assertFalse(cache.remember(key, false, 500));
        assertEquals(Boolean.FALSE, cache.get(key, 60100));
        assertNull(cache.get(key, 60501));
        assertTrue(cache.remember(key, false, 61000));
        var old = new NavigationAppearance.OpeningTone(false, NavigationAppearance.ToneSource.PREVIOUS_SAMPLE);
        assertFalse(old.acceptsFirstFooter(true));
        assertTrue(old.acceptsFirstFooter(false));
        var warm = new NavigationLaunchFooterTone.WarmCache();
        assertFalse(warm.observe(key, null, true, 61050));
        assertEquals(Boolean.FALSE, cache.get(key, 61050));
        assertTrue(warm.observe(key, true, true, 61100));
        cache.forgetConflict(key, true);
        assertNull(cache.get(key, 61100));
        assertEquals(Boolean.TRUE, warm.get(key, 61100));
    }

    @Test public void consecutiveDarkFooterSamplesInformTheNextOpening() {
        var cache = new NavigationLaunchFooterTone.WarmCache();
        var activity = new android.content.ComponentName("com.android.settings", ".Settings");
        var key = new NavigationLaunchFooterTone.WarmCache.Key(14, activity, 32, 32, 0);
        assertFalse(cache.observe(key, null, false, 100));
        assertNull(cache.get(key, 110));
        assertTrue(cache.observe(key, false, false, 200));
        assertEquals(Boolean.FALSE, cache.get(key, 220));

        assertFalse(cache.observe(key, false, true, 300));
        assertEquals(Boolean.FALSE, cache.get(key, 310));
        assertTrue(cache.observe(key, true, true, 400));
        assertEquals(Boolean.TRUE, cache.get(key, 410));
        assertNull(cache.get(key, 60_401));
    }

    @Test public void warmFooterToneBelongsToTheExactTaskActivityThemeAndRotation() {
        var cache = new NavigationLaunchFooterTone.WarmCache();
        var activity = new android.content.ComponentName("com.android.settings", ".Settings");
        var another = new android.content.ComponentName("com.android.settings", ".Apps");
        var key = new NavigationLaunchFooterTone.WarmCache.Key(14, activity, 32, 32, 0);
        assertTrue(cache.observe(key, false, false, 200));
        for (var other : java.util.List.of(
                new NavigationLaunchFooterTone.WarmCache.Key(15, activity, 32, 32, 0),
                new NavigationLaunchFooterTone.WarmCache.Key(14, another, 32, 32, 0),
                new NavigationLaunchFooterTone.WarmCache.Key(14, activity, 16, 32, 0),
                new NavigationLaunchFooterTone.WarmCache.Key(14, activity, 32, 16, 0),
                new NavigationLaunchFooterTone.WarmCache.Key(14, activity, 32, 32, 1))) {
            assertNull(cache.get(other, 220));
        }
        assertEquals(Boolean.FALSE, cache.get(key, 220));
    }

    @Test public void liveFooterUsesTheHandleAreaInTaskCoordinates() {
        var task = new android.graphics.Rect(0, 100, 1272, 2772);
        var handle = new android.graphics.Rect(394, 2638, 877, 2780);
        assertEquals(new android.graphics.Rect(394, 2608, 877, 2672),
                NavigationLaunchFooterTone.region(handle, task));
        assertTrue(NavigationLaunchFooterTone.region(new android.graphics.Rect(0, 0, 32, 32), task).isEmpty());
    }

    @Test public void focusConfirmationRequiresTheSameActivityAndTaskEvenWithinOneApp() {
        var detail = new android.content.ComponentName("dev.example", "Detail");
        var list = new android.content.ComponentName("dev.example", "List");
        var focus = new NavigationHomeTask.Focus(false, 42, detail);
        assertTrue(focus.matches(42, detail));
        assertFalse(focus.matches(42, list));
        assertFalse(focus.matches(43, detail));
        assertFalse(new NavigationHomeTask.Focus(true, 42, detail).matches(42, detail));
    }

    @Test public void retainsThePaintedToneAcrossActivitiesWithinTheSameTask() {
        var splash = new android.content.ComponentName("dev.example", "Splash");
        var page = new android.content.ComponentName("dev.example", "Page");
        var unrelated = new android.content.ComponentName("dev.other", "Page");
        var focus = new NavigationHomeTask.Focus(false, 42, page);
        assertTrue(focus.matchesTask(42, splash));
        assertFalse(focus.matchesTask(43, splash));
        assertFalse(focus.matchesTask(42, unrelated));
        assertFalse(new NavigationHomeTask.Focus(true, 42, page).matchesTask(42, splash));
    }
}
