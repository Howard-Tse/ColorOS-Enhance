package dev.howard.colorosenhance.navigation;

import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NativeNavigationOverviewTest {
    @Test public void lateOpeningFinishDoesNotRevealTheHandleAfterParallelReturnHome() {
        var overview = overview();
        var lastOpening = new Binder();
        overview.beginLaunch(overview.nextTransitionOrder()); // App A is closing.
        long openingOrder = overview.nextTransitionOrder();
        overview.beginLaunch(openingOrder); // App B opens before A has finished.
        overview.launchFrame(0f);
        var recents = new Binder();
        assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN));
        var lastExit = new Binder(); // The committed Home uses a different Shell token.
        assertTrue(commitHome(overview, lastExit, overview.nextTransitionOrder()));
        overview.finishNativeRecents(lastExit);
        overview.launchFrame(1f);
        assertFalse(overview.isRestingHandleVisible());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
        assertFalse(overview.endLaunch(lastOpening, openingOrder, false, Float.NaN, Float.NaN, -1, null));
        assertFalse(overview.isRestingHandleVisible());

        // Launcher focus is confirmed after the two transitions have reported their destinations.
        ReflectionHelpers.setField(overview, "atHome", true);
        ReflectionHelpers.callInstanceMethod(overview, "confirmHomeFocus");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertFalse(overview.isRestingHandleVisible());
    }

    @Test public void aNewOpeningCanRevealTheHandleAfterAHomeCommit() {
        var overview = overview();
        long delayedOpening = overview.nextTransitionOrder();
        assertTrue(commitHome(overview, new Binder(), overview.nextTransitionOrder()));
        assertTrue(overview.supersededByHome(delayedOpening));
        assertFalse(overview.startNativeRecents(new Binder(), delayedOpening, true, Float.NaN));
        long nextOpening = overview.nextTransitionOrder();
        assertFalse(overview.supersededByHome(nextOpening));
        overview.beginLaunch(nextOpening);
        assertTrue(overview.endLaunch(new Binder(), nextOpening, false, Float.NaN, Float.NaN, 2, null));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void lateHomeCommitFromThePreviousAppDoesNotCancelTheNewAppOpening() {
        var overview = overview();
        var exit = new Binder();
        long homeOrder = overview.nextTransitionOrder();
        long openingOrder = overview.nextTransitionOrder();
        overview.beginLaunch(openingOrder);
        assertFalse(commitHome(overview, exit, homeOrder));
        assertTrue(overview.endLaunch(new Binder(), openingOrder, false, Float.NaN, Float.NaN, 2, null));
        overview.finishHomeWithoutLaunch(exit, homeOrder);
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void nativeRecentsCleanupDoesNotChangeTheCommittedHomeDestination() {
        var overview = overview();
        var recents = new Binder();
        assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN));
        assertTrue(commitHome(overview, recents, overview.nextTransitionOrder()));
        ReflectionHelpers.setField(overview, "atHome", true);
        ReflectionHelpers.callInstanceMethod(overview, "confirmHomeFocus");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
        finishRecentsWithoutHome(overview, recents);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
        assertFalse(overview.isRestingHandleVisible());
    }

    @Test public void nativeRecentsCancellationCanStillRestoreTheAppHandleBeforeFocusReturns() {
        var overview = overview();
        var recents = new Binder();
        ReflectionHelpers.setField(overview, "atHome", true);
        ReflectionHelpers.callInstanceMethod(overview, "updateIdleAlpha");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertFalse(overview.isRestingHandleVisible());
        assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN));
        finishRecentsWithoutHome(overview, recents);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void openingReversalReturnsToTheAppWithoutAHomeCommit() {
        var overview = overview();
        var preview = new Binder();
        long order = overview.nextTransitionOrder();
        overview.beginLaunch(order);
        overview.launchFrame(0f);
        assertTrue(overview.startNativeRecents(new Binder(), overview.nextTransitionOrder(), true, Float.NaN));
        assertTrue(overview.endLaunch(preview, order, false, Float.NaN, Float.NaN, 2, null));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void disablingDesktopHideKeepsNormalAppHandoffs() {
        var overview = overview(false);
        long order = overview.nextTransitionOrder();
        overview.beginLaunch(order);
        assertTrue(overview.endLaunch(new Binder(), order, true, Float.NaN, Float.NaN, 1, null));
        assertTrue(overview.isRestingHandleVisible());
        assertFalse(overview.supersededByHome(order));
    }

    private static NativeNavigationOverview overview() { return overview(true); }

    private static NativeNavigationOverview overview(boolean hideHome) {
        return overview(hideHome, false);
    }

    private static NativeNavigationOverview overview(boolean hideHome, boolean hideControlCenter) {
        BooleanSupplier enabled = () -> true;
        return ReflectionHelpers.callConstructor(NativeNavigationOverview.class,
                from(BooleanSupplier.class, enabled), from(BooleanSupplier.class, enabled),
                from(BooleanSupplier.class, () -> hideHome), from(BooleanSupplier.class, enabled),
                from(BooleanSupplier.class, () -> hideControlCenter));
    }

    @Test public void eitherPanelHidesTheHandleWithoutChangingTheUnderlyingTransitionAlpha() {
        for (String fraction : new String[]{"notificationFraction", "controlsFraction"}) {
            var enabled = overview(false, true);
            var nativeVisibility = overview(false);
            ReflectionHelpers.setField(enabled, fraction, 1f);
            ReflectionHelpers.setField(nativeVisibility, fraction, 1f);
            assertEquals(0f, panelAdjustedAlpha(enabled), 0f);
            assertEquals(.8f, panelAdjustedAlpha(nativeVisibility), 0f);
            ReflectionHelpers.setField(enabled, fraction, 0f);
            assertEquals(.8f, panelAdjustedAlpha(enabled), 0f);
        }
    }

    @Test public void sideBackSamplesUnderOffsetLeftAndRightWindowsAndKeepsLostPosition() {
        var surface = new android.graphics.Rect(8, 120, 34, 200);
        assertEquals(new android.graphics.Rect(8, 860, 34, 940),
                NativeBackGestureMaterial.screenPosition(surface, 0, 740));
        assertEquals(new android.graphics.Rect(1208, 860, 1234, 940),
                NativeBackGestureMaterial.screenPosition(surface, 1200, 740));
        assertEquals(new android.graphics.Rect(8, 120, 34, 200), surface);
        var lost = new android.graphics.Rect();
        assertEquals(lost, NativeBackGestureMaterial.screenPosition(lost, 1200, 740));
    }

    @Test public void sideBackMaterialControlsRetainDefaultsAndAdjustNativeDrawingValues() {
        var blur = BackGestureAppearance.from(java.util.Map.of(BackGestureAppearance.MODE, BackGestureAppearance.BLUR));
        assertEquals(22, blur.blurRadiusDp());
        assertEquals(46, blur.tintAlpha(190));
        var material = BackGestureAppearance.from(java.util.Map.of(BackGestureAppearance.MODE, BackGestureAppearance.SYSTEM,
                BackGestureAppearance.MATERIAL_RADIUS, 55, BackGestureAppearance.MATERIAL_OPACITY, 40));
        assertEquals(165, material.materialRadiusPx(300));
        assertEquals(102, material.materialAlpha());
        assertEquals(18, material.tintAlpha(190));
        var minimum = BackGestureAppearance.from(java.util.Map.of(BackGestureAppearance.MODE,
                BackGestureAppearance.SYSTEM, BackGestureAppearance.MATERIAL_RADIUS, 0));
        assertEquals(0, minimum.materialRadiusPercent());
        assertEquals(1, minimum.materialRadiusPx(250));
        assertEquals(250, BackGestureAppearance.ORIGINAL.materialRadiusPx(250));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void liveSideBackDrawRetainsTheCompletedPathAndArrowMatrix() {
        var nativePath = new android.graphics.Path();
        nativePath.addRect(0, 10, 20, 70, android.graphics.Path.Direction.CW);
        var nativeArrow = new android.graphics.Matrix();
        nativeArrow.setTranslate(8, 34);
        var frame = new NativeBackGestureGeometry.Snapshot(nativePath, nativeArrow);

        nativePath.reset();
        nativeArrow.reset();
        var bounds = new android.graphics.RectF();
        frame.mask().computeBounds(bounds, true);
        assertEquals(new android.graphics.RectF(0, 10, 20, 70), bounds);
        float[] arrowPosition = {0f, 0f};
        frame.arrow().mapPoints(arrowPosition);
        assertEquals(8f, arrowPosition[0], 0f);
        assertEquals(34f, arrowPosition[1], 0f);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void sideBackCompositorRegionsStayInsideTheGestureMask() {
        var path = new android.graphics.Path();
        path.moveTo(0, 0);
        path.lineTo(190, 200);
        path.lineTo(0, 400);
        path.close();
        var clip = new android.graphics.Rect(0, 12, 200, 390);
        var shape = new android.graphics.Region();
        shape.setPath(path, new android.graphics.Region(clip));
        var strips = NativeBackGestureCompositorBlur.containedRegions(path, clip);
        assertFalse(strips.isEmpty());
        assertTrue(strips.size() <= NativeBackGestureCompositorBlur.MAX_REGIONS);

        var coverage = new android.graphics.Region();
        for (var strip : strips) coverage.op(strip, android.graphics.Region.Op.UNION);
        assertTrue(coverage.contains(50, 200));
        coverage.op(shape, android.graphics.Region.Op.DIFFERENCE);
        assertTrue(coverage.isEmpty());
    }

    private static float panelAdjustedAlpha(NativeNavigationOverview overview) {
        return ReflectionHelpers.callInstanceMethod(overview, "panelAdjustedAlpha", from(float.class, .8f));
    }

    private static boolean commitHome(NativeNavigationOverview overview, IBinder token, long order) {
        return ReflectionHelpers.callInstanceMethod(overview, "prepareHomeHandoff",
                from(IBinder.class, token), from(long.class, order));
    }

    private static void finishRecentsWithoutHome(NativeNavigationOverview overview, IBinder token) {
        ReflectionHelpers.callInstanceMethod(overview, "finishRecentsWithoutHome",
                from(IBinder.class, token), from(boolean.class, false));
    }
}
