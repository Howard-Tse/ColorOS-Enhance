package dev.howard.colorosenhance.navigation;

import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.view.View;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NativeNavigationOverviewTest {
    @Test public void oldIdleDeadlineCannotDimANewLandingAndToneDoesNotExtendOpacity() {
        var owner = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        try {
            View view = new View(owner.get());
            owner.get().setContentView(view);
            var appearance = new NativeNavigationAppearance(null);
            var style = NavigationAppearance.from(java.util.Map.of(
                    NavigationAppearance.OPACITY_ENABLED, true, NavigationAppearance.IDLE_DELAY, 5,
                    NavigationAppearance.OPACITY_ANIMATION, false));
            ReflectionHelpers.setField(appearance, "style", style);
            ReflectionHelpers.setField(appearance, "opacityEvents", true);
            appearance.landed(view);
            java.util.Map<View, ?> handles = ReflectionHelpers.getField(appearance, "handles");
            Object state = handles.get(view);
            var main = shadowOf(Looper.getMainLooper());
            main.idleFor(Duration.ofMillis(500));
            assertEquals(0f, (float) ReflectionHelpers.getField(state, "activity"), 0f);
            appearance.landed(view);
            main.idleFor(Duration.ofMillis(450));
            var overview = overview(false);
            ReflectionHelpers.setField(overview, "handle", new WeakReference<>(view));
            long order = overview.nextTransitionOrder();
            overview.beginLaunch(order, true);
            assertTrue(overview.holdsActiveOpacity(view));
            assertTrue(overview.endLaunch(new Binder(), order, false, Float.NaN, 1f, 12, null));
            appearance.landed(view);
            main.idleFor(Duration.ofMillis(499));
            assertEquals(1f, (float) ReflectionHelpers.getField(state, "activity"), 0f);
            main.idleFor(Duration.ofMillis(1));
            assertEquals(0f, (float) ReflectionHelpers.getField(state, "activity"), 0f);
            assertFalse(overview.holdsActiveOpacity(view));
            assertTrue(overview.hasActiveAppearance(view));
        } finally { owner.pause().stop().destroy(); }
    }

    @Test public void landingRetainsActivePaintEvenWithoutTheOptionalBrightenCallback() {
        var overview = overview(false);
        View view = new View(RuntimeEnvironment.getApplication());
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(view));
        long order = overview.nextTransitionOrder();
        overview.beginLaunch(order, true);
        assertTrue(overview.hasActiveAppearance(view));
        assertTrue(overview.endLaunch(new Binder(), order, false, Float.NaN, Float.NaN, 12, null));
        assertTrue(overview.hasActiveAppearance(view));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertFalse(overview.hasActiveAppearance(view));
    }

    @Test public void aHiddenDesktopDoesNotTransferResidualOpacityToTheScreenBottom() {
        for (boolean hidden : new boolean[]{true, false}) {
            var overview = overview(hidden);
            ReflectionHelpers.setField(overview, "desktopDeparture", true);
            ReflectionHelpers.setField(overview, "alpha", .7f);
            assertEquals(hidden ? 0f : .7f, overview.beginLaunch(overview.nextTransitionOrder(), true), 0f);
            assertEquals(!hidden, overview.isRestingHandleVisible());
        }
    }

    @Test public void parallelOpeningFromAHomeIconDoesNotUseTheRecentsCardThreshold() {
        var overview = overview();
        var recents = new Binder();
        assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN));
        ReflectionHelpers.setField(overview, "overviewRequested", true);
        ReflectionHelpers.callInstanceMethod(overview, "scheduleHomeDetach", from(IBinder.class, recents),
                from(long.class, overview.nextTransitionOrder()), from(Runnable.class, () -> {}));
        assertEquals(NavigationTransitionMotion.Kind.OPEN_HOME, overview.openingMotion());
        overview.launcherOverviewTarget(true);
        assertEquals(NavigationTransitionMotion.Kind.OPEN_RECENTS, overview.openingMotion());
        overview.launcherOverviewSettled(true);
        overview.launcherOverviewTarget(false);
        assertEquals(NavigationTransitionMotion.Kind.OPEN_RECENTS, overview.openingMotion());
    }

    @Test public void repeatedHomeReversalsKeepTheParallelOpeningUntilTheGestureSettles() {
        for (boolean hideHome : new boolean[]{true, false}) {
            var overview = overview(hideHome);
            var recents = new Binder();
            assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN));
            long opening = overview.nextTransitionOrder();
            overview.beginLaunch(opening, true);
            overview.launchFrame(0);
            // One Shell opening survives more than two original timeout periods.
            for (int i = 0; i < 11; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
                overview.noteLaunchGesture(recents, android.os.SystemClock.uptimeMillis());
                assertEquals(2000, overview.remainingLaunchTimeout(opening, 2000));
                assertFalse(overview.isRestingHandleVisible());
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800));
            overview.noteLaunchGesture(new Binder(), android.os.SystemClock.uptimeMillis());
            assertEquals(1200, overview.remainingLaunchTimeout(opening, 2000));
            assertTrue(overview.endLaunch(recents, opening, false, Float.NaN, Float.NaN, 12, null));
            assertEquals(0, overview.remainingLaunchTimeout(opening, 2000));
            assertTrue(overview.isRestingHandleVisible());
        }
    }

    @Test public void abandonedAndReplacedOpeningsCannotKeepTheTimeoutAlive() {
        var overview = overview();
        var recents = new Binder();
        assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN));
        long first = overview.nextTransitionOrder();
        overview.beginLaunch(first, true);
        overview.noteLaunchGesture(recents, android.os.SystemClock.uptimeMillis());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2001));
        assertEquals(0, overview.remainingLaunchTimeout(first, 2000));
        overview.noteLaunchGesture(recents, android.os.SystemClock.uptimeMillis());
        long second = overview.nextTransitionOrder();
        overview.beginLaunch(second, true);
        assertEquals(0, overview.remainingLaunchTimeout(first, 2000));
        assertEquals(0, overview.remainingLaunchTimeout(second, 2000));
        assertTrue(commitHome(overview, new Binder(), overview.nextTransitionOrder()));
        overview.noteLaunchGesture(recents, android.os.SystemClock.uptimeMillis());
        assertEquals(0, overview.remainingLaunchTimeout(second, 2000));
    }

    @Test public void keyboardDuringAnOpeningKeepsTheCardUntilShellHandsBackTheRestingHandle() {
        for (boolean keyboardAlreadyShown : new boolean[]{false, true}) {
            var overview = overview();
            var handle = new View(RuntimeEnvironment.getApplication()) {
                @Override public boolean isAttachedToWindow() { return true; }
            };
            handle.layout(0, 0, 300, 44);
            ReflectionHelpers.setField(overview, "handle", new WeakReference<>(handle));
            ReflectionHelpers.setField(overview, "imeVisible", keyboardAlreadyShown);
            assertNotNull(overview.launchHandle(true, false, true));
            long opening = overview.nextTransitionOrder();
            overview.beginLaunch(opening, true);
            overview.launchFrame(0);
            ReflectionHelpers.setField(overview, "imeVisible", true);
            ReflectionHelpers.callInstanceMethod(overview, "updateIdleAlpha");
            assertTrue(overview.canKeepLaunch(true));
            assertFalse(overview.canKeepLaunch());
            assertNull(overview.launchHandle(true, false, false));
            assertFalse(overview.isRestingHandleVisible());
            assertTrue(overview.endLaunch(new Binder(), opening, false, Float.NaN, Float.NaN, 12, null));
            assertTrue(overview.isRestingHandleVisible());
            ReflectionHelpers.setField(overview, "locked", true);
            assertNull(overview.launchHandle(true, true, true));
        }
    }

    @Test public void keyboardReversalsCanKeepTheSameOpeningWithoutANativeDetach() {
        var overview = overview();
        var shell = new TestShell();
        var transitions = NavigationPlayingTransitions.resolve(shell);
        assertNotNull(transitions);
        var app = new TestShell.ActiveTransition();
        var recents = new TestShell.ActiveTransition();
        shell.tracks.add(app);
        long opening = overview.nextTransitionOrder();
        overview.beginLaunch(opening, true);
        overview.launchFrame(0);
        ReflectionHelpers.setField(overview, "imeVisible", true);
        assertFalse(overview.startNativeRecents(recents.mToken, overview.nextTransitionOrder(), true, Float.NaN));
        for (int i = 0; i < 3; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2000));
            assertEquals(0, overview.remainingLaunchTimeout(opening, 2000));
            assertFalse(overview.hasNewerNavigationOwner(opening));
            assertFalse(overview.isRestingHandleVisible());
            transitions.check(app.mToken, playing -> assertTrue(playing));
            shell.runCheck();
            // The next two checks see the same opening behind Recents.
            recents.remote = app;
            shell.tracks.set(0, recents);
        }
        recents.remote = null;
        transitions.check(app.mToken, playing -> assertFalse(playing));
        shell.runCheck();
        assertTrue(overview.endLaunch(app.mToken, opening, false, Float.NaN, Float.NaN, 12, null));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void keyboardRecentsNeedsACardAndOnlyTheCurrentGestureCanReturnToTheApp() {
        var overview = overview();
        var first = new Binder();
        var second = new Binder();
        assertFalse(overview.needsKeyboardCard());
        ReflectionHelpers.setField(overview, "imeVisible", true);
        assertTrue(overview.needsKeyboardCard());
        assertFalse(overview.startNativeRecents(first, overview.nextTransitionOrder(), true, Float.NaN));
        assertTrue(overview.startNativeRecents(first, overview.nextTransitionOrder(), true, Float.NaN, false, true));
        assertTrue(overview.startNativeRecents(second, overview.nextTransitionOrder(), true, Float.NaN, false, true));
        overview.finishNativeRecents(first);
        ReflectionHelpers.setField(overview, "imeVisible", false);
        ReflectionHelpers.setField(overview, "atHome", true);
        assertFalse(overview.finishOriginalAppReturn(first));
        assertTrue(overview.finishOriginalAppReturn(second));
        overview.finishNativeRecents(second);
        assertTrue(overview.isRestingHandleVisible());
        assertFalse(overview.needsKeyboardCard());
    }

    @Test public void keyboardGestureReturningHomeCannotExposeTheRestingHandle() {
        var overview = overview();
        var recents = new Binder();
        ReflectionHelpers.setField(overview, "imeVisible", true);
        assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN, false, true));
        ReflectionHelpers.setField(overview, "imeVisible", false);
        assertTrue(commitHome(overview, recents, overview.nextTransitionOrder()));
        overview.finishNativeRecents(recents);
        assertFalse(overview.finishOriginalAppReturn(recents));
        assertFalse(overview.isRestingHandleVisible());
        ReflectionHelpers.setField(overview, "imeVisible", true);
        ReflectionHelpers.setField(overview, "locked", true);
        assertFalse(overview.needsKeyboardCard());
        assertFalse(overview.startNativeRecents(new Binder(), overview.nextTransitionOrder(), true, Float.NaN, false, true));
    }

    @Test public void missingNavigationWindowResumesTheGestureExactlyOnce() {
        var overview = overview();
        int[] resumed = {0};
        overview.afterNavigationFrame(null, () -> resumed[0]++);
        assertEquals(1, resumed[0]);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertEquals(1, resumed[0]);
    }

    @Test public void keyboardReturnIgnoresATransientOppositeToneThenBlendsToTheStableColor() {
        var overview = overview();
        var view = new View(RuntimeEnvironment.getApplication());
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(view));
        ReflectionHelpers.setField(overview, "imeVisible", true);
        overview.holdGestureTone(.2f);
        assertEquals(.2f, overview.handleToneIntensity(view, 1f), .001f);
        assertEquals(.2f, overview.currentGestureTone(view), .001f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        ReflectionHelpers.setField(overview, "imeVisible", false);
        assertEquals(.2f, overview.handleToneIntensity(view, 0f), .001f);
        ReflectionHelpers.setField(overview, "imeVisible", true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
        assertEquals(.6f, overview.handleToneIntensity(view, 1f), .001f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60));
        assertEquals(1f, overview.handleToneIntensity(view, 1f), .001f);
        assertTrue(Float.isNaN(overview.currentGestureTone(view)));
    }

    @Test public void keyboardOpeningKeepsItsLastToneButCannotColorTheNextTaskOrHome() {
        var overview = overview();
        var view = new View(RuntimeEnvironment.getApplication());
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(view));
        ReflectionHelpers.setField(overview, "imeVisible", true);
        assertTrue(overview.canPresentOpening(true));
        assertFalse(overview.canPresentOpening(false));
        long opening = overview.nextTransitionOrder();
        overview.beginLaunch(opening, true);
        assertTrue(overview.endLaunch(new Binder(), opening, false, Float.NaN, 1f, 12, null));
        assertEquals(1f, overview.handleToneIntensity(view, 0f), .001f);
        assertTrue(commitHome(overview, new Binder(), overview.nextTransitionOrder()));
        assertEquals(0f, overview.handleToneIntensity(view, 0f), .001f);
        overview.holdGestureTone(1f);
        overview.beginLaunch(overview.nextTransitionOrder(), true);
        assertEquals(0f, overview.handleToneIntensity(view, 0f), .001f);
    }

    @Test public void aQueuedCheckRejectsAnAbortedOrReplacedCardAndUnrelatedTracks() {
        var shell = new TestShell();
        var transitions = NavigationPlayingTransitions.resolve(shell);
        var app = new TestShell.ActiveTransition();
        var recents = new TestShell.ActiveTransition();
        recents.remote = app;
        shell.tracks.add(recents);
        shell.tracks.add(new TestShell.ActiveTransition());
        transitions.check(app.mToken, playing -> assertFalse(playing));
        app.mAborted = true;
        shell.runCheck();
        app.mAborted = false;
        recents.mAborted = true;
        transitions.check(app.mToken, playing -> assertFalse(playing));
        shell.runCheck();
        recents.mAborted = false;
        transitions.check(app.mToken, playing -> assertFalse(playing));
        recents.remote = new TestShell.ActiveTransition();
        shell.runCheck();
        assertNull(NavigationPlayingTransitions.resolve(new Object()));
    }

    private static final class TestShell {
        private static final class ActiveTransition {
            final IBinder mToken = new Binder();
            boolean mAborted;
            ActiveTransition remote;
        }

        private final ArrayList<ActiveTransition> tracks = new ArrayList<>();
        private Runnable pending;
        Executor getMainExecutor() { return command -> pending = command; }
        ArrayList<ActiveTransition> getPlayingTransitions() { return tracks; }
        ActiveTransition getTmpRemoteFromRecent(ActiveTransition track) { return track.remote; }

        void runCheck() {
            assertNotNull(pending);
            pending.run();
            pending = null;
        }
    }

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

    @Test public void shallowSwipeReturnKeepsTheHandleDuringStaleLauncherFocusAndOverviewFlags() {
        for (boolean hideHome : new boolean[]{true, false}) {
            var overview = overview(hideHome);
            var recents = new Binder();
            assertTrue(overview.startNativeRecents(recents, overview.nextTransitionOrder(), true, Float.NaN));
            ReflectionHelpers.setField(overview, "atHome", true);
            ReflectionHelpers.setField(overview, "overviewRequested", true);
            overview.launcherOverviewSettled(true);

            overview.finishOriginalAppReturn(recents);
            overview.finishNativeRecents(recents);
            overview.launcherOverviewSettled(true);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
            assertTrue(overview.isRestingHandleVisible());

            assertTrue(overview.startNativeRecents(new Binder(), overview.nextTransitionOrder(), true, Float.NaN));
            overview.launcherOverviewTarget(true);
            overview.launcherOverviewSettled(true);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
            assertFalse(overview.isRestingHandleVisible());
        }
    }

    @Test public void samplingMayResumeBeforeTheAppGestureFinishesWithoutHidingTheHandle() {
        var overview = overview();
        var gesture = new Binder();
        assertTrue(overview.startNativeRecents(gesture, overview.nextTransitionOrder(), true, Float.NaN));
        ReflectionHelpers.setField(overview, "atHome", true);
        ReflectionHelpers.setField(overview, "carriedByApp", false);
        ReflectionHelpers.callInstanceMethod(overview, "updateIdleAlpha");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300));
        assertTrue(overview.isRestingHandleVisible());

        overview.finishOriginalAppReturn(gesture);
        overview.finishNativeRecents(gesture);
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void pageAnimationCanRestoreTheWindowBeforeTheGestureFinishes() {
        var overview = overview();
        var gesture = new Binder();
        assertTrue(overview.startNativeRecents(gesture, overview.nextTransitionOrder(), true, 0f, true));
        ReflectionHelpers.callInstanceMethod(overview, "onLumaSampling", from(boolean.class, false));
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(overview.needsGestureCover(gesture));
        ReflectionHelpers.setField(overview, "overviewRequested", true);
        ReflectionHelpers.setField(overview, "atHome", true);
        ReflectionHelpers.callInstanceMethod(overview, "onLumaSampling", from(boolean.class, true));
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(overview.needsGestureCover(gesture));
        assertFalse(overview.needsGestureCover(new Binder()));
        assertFalse(overview.isNativeNavigationRestored());
        assertTrue(overview.finishOriginalAppReturn(gesture));
        assertFalse(overview.needsGestureCover(gesture));
        overview.finishNativeRecents(gesture);
        overview.nativeCarrierTransactionCommitted(gesture);
        assertTrue(overview.isNativeNavigationRestored());
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void pageCoverCannotResurfaceAfterHomeOrAnotherOpeningOwnsTheGesture() {
        var overview = overview();
        var old = new Binder();
        assertTrue(overview.startNativeRecents(old, overview.nextTransitionOrder(), true, Float.NaN));
        assertTrue(overview.needsGestureCover(old));
        assertTrue(commitHome(overview, old, overview.nextTransitionOrder()));
        assertFalse(overview.needsGestureCover(old));
        var next = new Binder();
        assertTrue(overview.startNativeRecents(next, overview.nextTransitionOrder(), true, Float.NaN));
        assertTrue(overview.needsGestureCover(next));
        assertFalse(overview.needsGestureCover(old));
        overview.beginLaunch(overview.nextTransitionOrder(), true);
        assertFalse(overview.needsGestureCover(next));
    }

    @Test public void supersededShallowSwipeReturnCannotRevealTheHandleOverHome() {
        var overview = overview();
        var gesture = new Binder();
        assertTrue(overview.startNativeRecents(gesture, overview.nextTransitionOrder(), true, Float.NaN));
        assertTrue(commitHome(overview, new Binder(), overview.nextTransitionOrder()));
        overview.finishOriginalAppReturn(gesture);
        assertFalse(overview.isRestingHandleVisible());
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

    @Test public void directAppReturnCanFollowAnOpeningWithAnUnfinishedRecentsRestore() {
        var overview = overview();
        var parent = new ComponentName("example.app", "Main");
        var child = new ComponentName("example.app", "Child");
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, parent));
        long order = overview.nextTransitionOrder();
        overview.beginLaunch(order);
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 4, child));
        ReflectionHelpers.setField(overview, "nativeNavigationRestored", false);
        ReflectionHelpers.setField(overview, "appHandoff", true);

        assertTrue(overview.endLaunch(new Binder(), order, false, Float.NaN, 1f, 4, child, true));
        assertFalse(overview.waitsForOpeningCarrier(true));
        assertTrue(overview.waitsForOpeningCarrier(false));
        assertFalse(ReflectionHelpers.getField(overview, "appHandoff"));

        ReflectionHelpers.setField(overview, "carriedByApp", true);
        assertTrue(overview.waitsForOpeningCarrier(true));
        assertFalse(overview.canFinishPresentedOpening());
    }

    @Test public void externalLaunchKeepsTheHiddenHandleUntilTheMatchingOpeningStarts() {
        var overview = overview(false, true);
        var destination = new ComponentName("example.target", "Entry");
        var earlier = new Object();
        var action = new Object();
        ReflectionHelpers.setField(overview, "notificationFlag", true);
        overview.beginExternalOpening(new NavigationLaunchEntry.Request(earlier, "example.target", -1));
        overview.beginExternalOpening(new NavigationLaunchEntry.Request(action, "example.target", 3));
        ReflectionHelpers.setField(overview, "notificationFlag", false);

        var token = new Binder();
        long order = overview.nextTransitionOrder();
        overview.failExternalOpening(earlier);
        overview.adoptExternalOpening(new Binder(), order, 4, destination);
        assertFalse(overview.waitsForExternalFrame(order));
        overview.adoptExternalOpening(token, order, 3, destination);
        assertTrue(overview.waitsForExternalFrame(order));
        overview.finishExternalOpening(new Binder());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertFalse(overview.isRestingHandleVisible());

        assertEquals(0f, overview.beginLaunch(order, true), 0f);
        assertFalse(overview.waitsForExternalFrame(order));
        assertTrue(overview.endLaunch(token, order, false, Float.NaN, Float.NaN, 3, destination));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void failedExternalDispatchReleasesOnlyItsOwnRequest() {
        var overview = overview(false, true);
        var destination = new ComponentName("example.target", "Entry");
        var action = new Object();
        ReflectionHelpers.setField(overview, "controlsFlag", true);
        overview.beginExternalOpening(new NavigationLaunchEntry.Request(action, "example.target", 3));
        ReflectionHelpers.setField(overview, "controlsFlag", false);
        long order = overview.nextTransitionOrder();
        overview.adoptExternalOpening(new Binder(), order, 3, destination);
        assertTrue(overview.waitsForExternalFrame(order));
        overview.failExternalOpening(action);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void aMergedOpeningCanChangeTasksWithinTheSameApp() {
        var dispatcher = new ComponentName("example.app", "Dispatcher");
        var target = new ComponentName("example.app", "Target");
        var other = new ComponentName("example.other", "Entry");
        assertTrue(NativeNavigationLaunch.sameAppTaskRedirect(3, dispatcher, 4, target));
        assertFalse(NativeNavigationLaunch.sameAppTaskRedirect(3, dispatcher, 3, target));
        assertFalse(NativeNavigationLaunch.sameAppTaskRedirect(3, dispatcher, 4, other));
        assertFalse(NativeNavigationLaunch.sameAppTaskRedirect(-1, dispatcher, 4, target));
    }

    @Test public void overviewBackgroundDismissalStaysHiddenBeforeHomeTakesFocus() {
        var overview = overview();
        var app = new ComponentName("example.app", "Entry");
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, app));
        long oldOpening = overview.nextTransitionOrder();
        overview.beginLaunch(oldOpening, true);
        overview.launcherOverviewSettled(true);
        overview.beginOverviewReturnHome();
        overview.launcherOverviewSettled(false);

        assertFalse(overview.endLaunch(new Binder(), oldOpening, false, Float.NaN, 1f, 3, app));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertFalse(overview.isRestingHandleVisible());
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(true, 2, new ComponentName("example.launcher", "Home")));
        assertFalse(overview.isRestingHandleVisible());
        assertFalse(ReflectionHelpers.getField(overview, "overviewReturningHome"));
    }

    @Test public void selectingAnOverviewCardRestoresTheHandleAfterTheDestinationOwnsIt() {
        var overview = overview();
        var app = new ComponentName("example.app", "Entry");
        overview.launcherOverviewTarget(true);
        overview.launcherOverviewSettled(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertFalse(overview.isRestingHandleVisible());
        long opening = overview.nextTransitionOrder();
        overview.beginLaunch(opening, true);
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, app));
        assertTrue(overview.endLaunch(new Binder(), opening, false, Float.NaN, 1f, 3, app));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void nativeCarrierRestoreWaitsForItsOwnFinishTransaction() {
        var overview = overview();
        var token = new Binder();
        assertTrue(overview.startNativeRecents(token, overview.nextTransitionOrder(), true, Float.NaN, true));
        ReflectionHelpers.callInstanceMethod(overview, "onLumaSampling", from(boolean.class, false));
        shadowOf(Looper.getMainLooper()).idle();
        ReflectionHelpers.callInstanceMethod(overview, "onLumaSampling", from(boolean.class, true));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertFalse(overview.isNativeNavigationRestored());
        overview.nativeCarrierTransactionCommitted(new Binder());
        assertFalse(overview.isNativeNavigationRestored());
        overview.nativeCarrierTransactionCommitted(token);
        assertTrue(overview.isNativeNavigationRestored());
    }

    @Test public void openingToneNeedsItsOwnCommittedFrameBeforeAcceptingASample() {
        var overview = overview();
        var destination = new ComponentName("example.target", "Entry");
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, destination));
        navigationOwner(overview, destination.getPackageName());
        var token = new Binder();
        long order = overview.nextTransitionOrder();
        overview.beginLaunch(order, true);
        assertTrue(overview.endLaunch(token, order, false, Float.NaN, 1f, 3, destination));
        overview.openingFrameCommitted(new Binder());
        ReflectionHelpers.callInstanceMethod(overview, "acceptNavigationSample",
                from(boolean.class, false), from(long.class, android.os.SystemClock.uptimeMillis()));
        assertNull(ReflectionHelpers.getField(overview, "navigationSample"));
        overview.openingFrameCommitted(token);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        ReflectionHelpers.callInstanceMethod(overview, "acceptNavigationSample",
                from(boolean.class, false), from(long.class, android.os.SystemClock.uptimeMillis()));
        assertNotNull(ReflectionHelpers.getField(overview, "navigationSample"));
    }

    @Test public void changingPagesWithinOneTaskKeepsTheSystemHandle() {
        var overview = overview();
        var orders = new ComponentName("example.app", "Orders");
        var home = new ComponentName("example.app", "Home");
        var other = new ComponentName("example.other", "Entry");
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, orders));

        assertEquals(NativeNavigationOverview.AppSwitchScope.IN_TASK, overview.appSwitchScope(3, home, 3, orders));
        assertEquals(NativeNavigationOverview.AppSwitchScope.IN_TASK, overview.appSwitchScope(3, home, -1, null));
        assertEquals(NativeNavigationOverview.AppSwitchScope.UNCONFIRMED_SAME_PACKAGE,
                overview.appSwitchScope(-1, home, -1, orders));
        assertEquals(NativeNavigationOverview.AppSwitchScope.DISTINCT, overview.appSwitchScope(4, home, 3, orders));
        assertEquals(NativeNavigationOverview.AppSwitchScope.DISTINCT, overview.appSwitchScope(3, home, 3, other));

        // Focus still supplies the task pair when no visible glyph needed to be captured.
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, home));
        assertEquals(NativeNavigationOverview.AppSwitchScope.IN_TASK,
                overview.appSwitchScope(-1, home, -1, orders));
        assertEquals(NativeNavigationOverview.AppSwitchScope.UNCONFIRMED_SAME_PACKAGE,
                overview.appSwitchScope(-1, home, -1, home));
    }

    @Test public void returningToAnotherTaskKeepsTheClosingHandleAfterFocusMoves() {
        var overview = overview();
        var parent = new ComponentName("example.app", "Main");
        var child = new ComponentName("example.app", "Child");
        var other = new ComponentName("example.app", "Other");
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 4, child));
        View handle = new View(RuntimeEnvironment.getApplication()) {
            @Override public boolean isShown() { return true; }
        };
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(handle));
        ReflectionHelpers.setField(overview, "alpha", .7f);
        ReflectionHelpers.setField(overview, "nativeHandleTone", 1f);
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, parent));
        ReflectionHelpers.setField(overview, "nativeHandleTone", 0f);
        long order = overview.nextTransitionOrder();

        assertNull(overview.applicationSource(order, 3, parent, 3, other));
        assertNull(overview.applicationSource(order, 3, parent, 5, child));
        assertEquals(NativeNavigationOverview.AppSwitchScope.DISTINCT,
                overview.appSwitchScope(-1, parent, -1, child));
        var source = overview.applicationSource(order, -1, parent, -1, child);
        assertNotNull(source);
        assertEquals(.7f, source.alpha(), 0f);
        assertEquals(1f, source.tone(), 0f);
        overview.beginLaunch(order);
        assertNull(overview.applicationSource(order, 3, parent, 4, child));
    }

    @Test public void anOpeningPresentationLosesOwnershipWhenTheDestinationChanges() {
        var overview = overview();
        long order = overview.nextTransitionOrder();
        overview.beginLaunch(order);
        assertFalse(overview.ownsOpeningPresentation(order));
        overview.endLaunch(new Binder(), order, false, Float.NaN, Float.NaN, 2, null);
        assertTrue(overview.ownsOpeningPresentation(order));
        ReflectionHelpers.setField(overview, "controlsFlag", true);
        assertFalse(overview.ownsOpeningPresentation(order));
        ReflectionHelpers.setField(overview, "controlsFlag", false);
        assertTrue(commitHome(overview, new Binder(), overview.nextTransitionOrder()));
        assertFalse(overview.ownsOpeningPresentation(order));
    }

    @Test public void floatOverHomeStaysHiddenUntilTheSameTaskBecomesFullscreen() {
        var overview = overview();
        var launcher = new ComponentName("example.launcher", "Home");
        var app = new ComponentName("example.app", "Entry");
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(true, 2, launcher));
        navigationOwner(overview, launcher.getPackageName());
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, app, true));
        navigationOwner(overview, app.getPackageName());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertFalse(overview.isRestingHandleVisible());

        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, app));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void aFloatingMenuDoesNotChangeWhetherTheUnderlyingWindowIsHome() {
        var overview = overview();
        var launcher = new ComponentName("example.launcher", "Home");
        var app = new ComponentName("example.app", "Entry");
        var floating = new ComponentName("example.float", "Entry");
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(true, 2, launcher));
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 3, app));
        navigationOwner(overview, app.getPackageName());
        overview.onFocusedTaskChanged(new NavigationHomeTask.Focus(false, 4, floating, true));
        navigationOwner(overview, "com.android.systemui");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertTrue(overview.isRestingHandleVisible());

        navigationOwner(overview, launcher.getPackageName());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertFalse(overview.isRestingHandleVisible());
        navigationOwner(overview, "com.android.systemui");
        navigationOwner(overview, floating.getPackageName());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertFalse(overview.isRestingHandleVisible());

        navigationOwner(overview, app.getPackageName());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertTrue(overview.isRestingHandleVisible());
    }

    @Test public void floatingExchangeChangesToneAsTheNewTaskCoversTheHandleAndIgnoresOldTokens() {
        var overview = overview();
        var first = new Binder();
        var second = new Binder();
        var app = new ComponentName("example.app", "Entry");
        var handle = new Rect(100, 200, 200, 210);
        var view = new View(RuntimeEnvironment.getApplication());
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(view));
        overview.beginFloatingExchange(first, 3, app, 0f, 1f);
        assertEquals(0f, overview.handleToneIntensity(view, 1f), 0f);
        float coverage = NativeNavigationLaunch.floatingExchangeFooterCoverage(handle, 110, 190, 150, 220);
        assertEquals(.4f, coverage, .0001f);
        assertEquals(0f, NativeNavigationLaunch.floatingExchangeFooterCoverage(handle, 0, 0, 300, 199), 0f);
        overview.floatingExchangeFooter(first, coverage);
        assertEquals(.4f, overview.handleToneIntensity(view, 0f), .0001f);

        overview.beginFloatingExchange(second, 4, app, 1f, 1f);
        overview.floatingExchangeDestinationTone(second, false, true);
        overview.floatingExchangeDestinationTone(second, true, false);
        overview.floatingExchangeFooter(first, 1f);
        overview.finishFloatingExchange(first, true);
        assertEquals(1f, overview.handleToneIntensity(view, 0f), 0f);
        overview.floatingExchangeFooter(second, coverage);
        assertEquals(.6f, overview.handleToneIntensity(view, 0f), .0001f);
        overview.floatingExchangeFooter(second, 1f);
        overview.finishFloatingExchange(second, true);
        assertEquals(0f, overview.handleToneIntensity(view, 1f), 0f);
    }

    private static void navigationOwner(NativeNavigationOverview overview, String owner) {
        ReflectionHelpers.callInstanceMethod(overview, "updateNavigationOwner", from(String.class, owner));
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
                from(BooleanSupplier.class, () -> hideControlCenter), from(BooleanSupplier.class, () -> false));
    }

    @Test public void footerFillFollowsOnlyItsSettledActivityAndLeavesPanelsAndImeToTheSystem() {
        var overview = overview(false);
        var handle = new View(RuntimeEnvironment.getApplication());
        var activity = new ComponentName("com.example.app", "com.example.app.MainActivity");
        var fill = new NavigationFooterFill(activity, 25, 0, 1260, 56, 0xff4ec4e0, 1);
        var owner = new NavigationHomeTask.Focus(false, 25, activity);
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(handle));
        ReflectionHelpers.setField(overview, "focusedWindow", owner);
        navigationOwner(overview, activity.getPackageName());
        assertTrue(overview.ownsFooterFill(fill, handle));

        var otherActivity = new ComponentName("com.example.app", "com.example.app.ListActivity");
        ReflectionHelpers.setField(overview, "focusedWindow", new NavigationHomeTask.Focus(false, 25, otherActivity));
        assertFalse(overview.ownsFooterFill(fill, handle));
        ReflectionHelpers.setField(overview, "focusedWindow", new NavigationHomeTask.Focus(false, 26, activity));
        assertFalse(overview.ownsFooterFill(fill, handle));

        ReflectionHelpers.setField(overview, "focusedWindow", owner);
        ReflectionHelpers.setField(overview, "notificationFraction", .2f);
        assertFalse(overview.ownsFooterFill(fill, handle));
        ReflectionHelpers.setField(overview, "notificationFraction", 0f);
        ReflectionHelpers.setField(overview, "imeVisible", true);
        assertFalse(overview.ownsFooterFill(fill, handle));
        ReflectionHelpers.setField(overview, "imeVisible", false);
        ReflectionHelpers.setField(overview, "launching", true);
        assertFalse(overview.ownsFooterFill(fill, handle));
    }

    @Test public void seedlingOverlayCanRetainTheUnderlyingAppsFillWithoutColoringOtherScenes() {
        var overview = overview(false);
        var handle = new View(RuntimeEnvironment.getApplication());
        var activity = new ComponentName("com.example.app", "com.example.app.MainActivity");
        var fill = new NavigationFooterFill(activity, 25, 0, 1260, 56, 0xff4ec4e0, 1);
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(handle));
        ReflectionHelpers.setField(overview, "focusedWindow", new NavigationHomeTask.Focus(false, 25, activity));
        navigationOwner(overview, "com.android.systemui");
        assertFalse(overview.ownsFooterFill(fill, handle));
        assertTrue(overview.ownsFooterFill(fill.forSeedlingOverlay(), handle));

        ReflectionHelpers.setField(overview, "launcherOverviewVisible", true);
        assertFalse(overview.ownsFooterFill(fill.forSeedlingOverlay(), handle));
        ReflectionHelpers.setField(overview, "launcherOverviewVisible", false);
        ReflectionHelpers.setField(overview, "imeVisible", true);
        assertFalse(overview.ownsFooterFill(fill.forSeedlingOverlay(), handle));
        ReflectionHelpers.setField(overview, "imeVisible", false);
        ReflectionHelpers.setField(overview, "focusedWindow", new NavigationHomeTask.Focus(false, 26, activity));
        assertFalse(overview.ownsFooterFill(fill.forSeedlingOverlay(), handle));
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
