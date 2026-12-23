package dev.howard.colorosenhance.navigation;

import android.app.Activity;
import android.content.ComponentName;
import android.os.Binder;
import android.os.Looper;
import android.view.View;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationDesktopOpeningTest {
    private static final NavigationHomeTask.Focus HOME =
            new NavigationHomeTask.Focus(true, 1, new ComponentName("example.launcher", "Home"));
    private static final NavigationHomeTask.Focus SPLASH =
            new NavigationHomeTask.Focus(false, 2, new ComponentName("example.app", "Splash"));
    private static final NavigationHomeTask.Focus MAIN =
            new NavigationHomeTask.Focus(false, 2, new ComponentName("example.app", "Main"));

    private final NavigationFollowModule module = new NavigationFollowModule();
    private final NativeNavigationAppearance appearance = new NativeNavigationAppearance(module);

    private NativeNavigationOverview desktop() {
        BooleanSupplier enabled = () -> true;
        BooleanSupplier disabled = () -> false;
        var overview = ReflectionHelpers.callConstructor(NativeNavigationOverview.class,
                from(BooleanSupplier.class, enabled), from(BooleanSupplier.class, enabled),
                from(BooleanSupplier.class, enabled), from(BooleanSupplier.class, enabled),
                from(BooleanSupplier.class, disabled), from(BooleanSupplier.class, disabled));
        var launch = ReflectionHelpers.callConstructor(NativeNavigationLaunch.class,
                from(NavigationFollowModule.class, module), from(ClassLoader.class, getClass().getClassLoader()),
                from(NativeNavigationOverview.class, overview), from(BooleanSupplier.class, enabled));
        ReflectionHelpers.setField(overview, "launch", launch);
        ReflectionHelpers.setField(module, "appearance", appearance);
        overview.onFocusedTaskChanged(HOME);
        advance(500);
        assertFalse(overview.isRestingHandleVisible());
        return overview;
    }

    private static void advance(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    @Test public void switchingFromSplashToMainBeforeReadyStillOpensFromTheDesktop() {
        var overview = desktop();
        overview.onFocusedTaskChanged(SPLASH);
        overview.onFocusedTaskChanged(MAIN);
        for (var target : new NavigationHomeTask.Focus[]{SPLASH, MAIN}) {
            assertEquals(NativeNavigationOverview.AppSwitchScope.DISTINCT,
                    overview.appSwitchScope(target.taskId(), target.activity(), -1, null));
        }
        assertEquals(NativeNavigationOverview.AppSwitchScope.IN_TASK,
                overview.appSwitchScope(2, MAIN.activity(), 2, SPLASH.activity()));
        overview.beginLaunch(overview.nextTransitionOrder(), true);
        assertEquals(NativeNavigationOverview.AppSwitchScope.IN_TASK,
                overview.appSwitchScope(2, SPLASH.activity(), -1, null));
    }

    @Test public void slowOpeningOwnsTheHiddenBottomAcrossBothFocusOrdersAndAMerge() {
        for (boolean focusFirst : new boolean[]{true, false}) {
            var overview = desktop();
            var token = new Binder();
            var playing = new Binder();
            long order = overview.nextTransitionOrder();
            if (focusFirst) overview.onFocusedTaskChanged(SPLASH);
            assertTrue(overview.expectsDesktopOpening(2, false));
            overview.requestDesktopOpening(token, order, 2);
            if (!focusFirst) overview.onFocusedTaskChanged(SPLASH);
            advance(400);
            overview.mergeDesktopOpening(token, playing);
            overview.finishDesktopOpening(token, true);
            overview.onFocusedTaskChanged(MAIN);
            advance(800);
            assertFalse(overview.isRestingHandleVisible());
            assertEquals(0f, overview.beginLaunch(order, true), 0f);
            overview.finishDesktopOpening(playing, true);
            assertFalse(overview.isRestingHandleVisible());
            assertTrue(overview.endLaunch(playing, order, false, Float.NaN, Float.NaN, 2, MAIN.activity()));
            assertTrue(overview.isRestingHandleVisible());
        }
    }

    @Test public void homeCancellationAndAMissingFinishDoNotStrandTheNextApp() {
        var overview = desktop();
        var token = new Binder();
        overview.requestDesktopOpening(token, overview.nextTransitionOrder(), 2);
        overview.onFocusedTaskChanged(SPLASH);
        overview.onFocusedTaskChanged(HOME);
        overview.finishDesktopOpening(token, true);
        advance(500);
        assertFalse(overview.isRestingHandleVisible());
        overview.requestDesktopOpening(new Binder(), overview.nextTransitionOrder(), 2);
        overview.onFocusedTaskChanged(MAIN);
        advance(5000);
        assertTrue(overview.isRestingHandleVisible());
        assertFalse(overview.expectsDesktopOpening(2, false));
    }

    @Test public void lateReadyAndFinishCannotReplaceTheNextLaunchOrBrightenACancelledOne() {
        var overview = desktop();
        var first = new Binder();
        var second = new Binder();
        long firstOrder = overview.nextTransitionOrder();
        long secondOrder = overview.nextTransitionOrder();
        overview.requestDesktopOpening(first, firstOrder, 2);
        overview.requestDesktopOpening(second, secondOrder, 2);
        overview.onFocusedTaskChanged(MAIN);
        var view = new View(org.robolectric.RuntimeEnvironment.getApplication());
        ReflectionHelpers.setField(overview, "handle", new WeakReference<>(view));
        overview.requestDesktopOpening(first, firstOrder, 2);
        assertTrue(overview.supersededByDesktopOpening(firstOrder));
        overview.finishDesktopOpening(first, true);
        advance(400);
        assertFalse(overview.isRestingHandleVisible());
        assertFalse(overview.holdsActiveOpacity(view));
        overview.finishDesktopOpening(second, false);
        advance(200);
        assertTrue(overview.isRestingHandleVisible());
        assertFalse(overview.holdsActiveOpacity(view));
    }

    @Test public void confirmedHomeExitStillWinsWhenTheFocusGraceAlreadyExpired() {
        var overview = desktop();
        overview.onFocusedTaskChanged(SPLASH);
        advance(500);
        overview.onFocusedTaskChanged(MAIN);
        assertFalse(overview.expectsDesktopOpening(2, false));
        assertTrue(overview.expectsDesktopOpening(2, true));
        long order = overview.nextTransitionOrder();
        overview.requestDesktopOpening(new Binder(), order, 2);
        assertFalse(overview.isRestingHandleVisible());
        assertEquals(0f, overview.beginLaunch(order, true), 0f);
    }

    @Test public void focusOnlyLandingRestartsZeroIdleOpacityAndRespectsTheNextTimeout() {
        var owner = Robolectric.buildActivity(Activity.class).setup();
        try {
            var overview = desktop();
            View view = new View(owner.get());
            owner.get().setContentView(view);
            ReflectionHelpers.setField(overview, "handle", new WeakReference<>(view));
            var style = NavigationAppearance.from(Map.of(NavigationAppearance.OPACITY_ENABLED, true,
                    NavigationAppearance.IDLE_OPACITY, 0, NavigationAppearance.IDLE_DELAY, 5,
                    NavigationAppearance.OPACITY_ANIMATION, false));
            ReflectionHelpers.setField(appearance, "style", style);
            ReflectionHelpers.setField(appearance, "opacityEvents", true);
            appearance.landed(view);
            advance(500);
            Map<View, ?> handles = ReflectionHelpers.getField(appearance, "handles");
            Object state = handles.get(view);
            assertEquals(0f, (float) ReflectionHelpers.getField(state, "activity"), 0f);
            overview.onFocusedTaskChanged(MAIN);
            advance(400);
            assertTrue(overview.isRestingHandleVisible());
            assertEquals(1f, (float) ReflectionHelpers.getField(state, "activity"), 0f);
            advance(500);
            assertEquals(0f, (float) ReflectionHelpers.getField(state, "activity"), 0f);
        } finally { owner.pause().stop().destroy(); }
    }
}
