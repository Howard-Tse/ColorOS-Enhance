package dev.howard.colorosenhance.navigation;

import android.graphics.Point;
import android.view.InputDevice;
import android.view.MotionEvent;
import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.SettingsCoordinator;
import io.github.libxposed.api.XposedInterface.Chain;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class BackGestureHeightTest {
    static final class NewDetector {
        final Point mDisplaySize = new Point(1080, 2400);
        final int mStatusBarHeight = 95;
        boolean mIsBackGestureAllowed = true;
        boolean mIsWithinInsets, mAllowGesture;
        int returnedDowns;

        void down(int x, int y, boolean gameImmediate) {
            mIsWithinInsets = y > mStatusBarHeight && y < mDisplaySize.y - 50
                    && (x <= 32 || x >= mDisplaySize.x - 32);
            mAllowGesture = mIsWithinInsets && mIsBackGestureAllowed;
            // Both layouts discard an out-of-insets DOWN before considering immediate delivery.
            if (mIsWithinInsets && (!mAllowGesture || gameImmediate)) returnedDowns++;
        }
        void onMotionEventImpl(MotionEvent event, Map<?, ?> displays) { }
    }

    static final class OldDetector {
        final Point mDisplaySize = new Point(2400, 1080);
        boolean mIsBackGestureAllowed = true;
        boolean mIsWithinInsets, mAllowGesture;
        void onMotionEventImpl(MotionEvent event) { }
    }

    static final class UnsupportedDetector {
        final Point mDisplaySize = new Point(1080, 2400);
        int mStatusBarHeight = 95;
        void onMotionEventImpl(MotionEvent event) { }
    }

    private static void dispatch(Object detector, int percent, int action, float x, float y, int source,
                                 Runnable nativeHandler) throws Throwable {
        var properties = new MotionEvent.PointerProperties();
        properties.id = 0;
        properties.toolType = MotionEvent.TOOL_TYPE_FINGER;
        var point = new MotionEvent.PointerCoords();
        point.x = x;
        point.y = y;
        var event = MotionEvent.obtain(10, 10, action, 1, new MotionEvent.PointerProperties[]{properties},
                new MotionEvent.PointerCoords[]{point}, 0, 0, 1, 1, 0, 0, source, 0);
        int[] count = {0};
        var chain = (Chain) Proxy.newProxyInstance(Chain.class.getClassLoader(), new Class<?>[]{Chain.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getThisObject" -> detector;
                    case "getArg" -> event;
                    case "proceed" -> { count[0]++; nativeHandler.run(); yield null; }
                    default -> throw new AssertionError(method);
                });
        try {
            new BackGestureHeight(detector.getClass()).onMotion(chain, percent);
        } finally {
            event.recycle();
            assertEquals(1, count[0]);
        }
    }

    @Test public void outsideHeightReachesNativeDeliveryAndInsideKeepsBackOnBothEdges() throws Throwable {
        var detector = new NewDetector();
        for (int x : new int[]{1, 1079}) {
            for (int y : new int[]{15, 96, 1199, 1200, 1800, 2390}) {
                int before = detector.returnedDowns;
                dispatch(detector, 50, MotionEvent.ACTION_DOWN, x, y, InputDevice.SOURCE_TOUCHSCREEN,
                        () -> detector.down(x, y, false));
                assertEquals(y > 95 && y < 2350, detector.mIsWithinInsets);
                assertEquals(y >= 1200 && y < 2350, detector.mAllowGesture);
                assertEquals(y > 95 && y < 1200 ? 1 : 0, detector.returnedDowns - before);
                assertTrue(detector.mIsBackGestureAllowed);
            }
        }
        dispatch(detector, 50, MotionEvent.ACTION_DOWN, 500, 300, InputDevice.SOURCE_TOUCHSCREEN,
                () -> detector.down(500, 300, false));
        assertFalse(detector.mIsWithinInsets);
        assertEquals(4, detector.returnedDowns);
    }

    @Test public void landscapeGameAndCrossingTheBoundaryKeepOneOwnerPerStream() throws Throwable {
        var detector = new NewDetector();
        detector.mDisplaySize.set(2400, 1080);
        for (int y : new int[]{539, 540}) {
            dispatch(detector, 50, MotionEvent.ACTION_DOWN, 2399, y, InputDevice.SOURCE_TOUCHSCREEN,
                    () -> detector.down(2399, y, y < 540));
            assertTrue(detector.mIsWithinInsets);
            for (int action : new int[]{MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
                dispatch(detector, 50, action, 2200, 1079 - y, InputDevice.SOURCE_TOUCHSCREEN, () -> {
                    assertTrue(detector.mIsBackGestureAllowed);
                    assertEquals(y >= 540, detector.mAllowGesture);
                });
            }
            assertEquals(1, detector.returnedDowns);
        }
    }

    @Test public void leavesOtherActionsSourcesAndDisabledGesturesAlone() throws Throwable {
        var detector = new NewDetector();
        for (int action : new int[]{MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP})
            dispatch(detector, 50, action, 2, 200, InputDevice.SOURCE_TOUCHSCREEN,
                    () -> assertTrue(detector.mIsBackGestureAllowed));
        dispatch(detector, 50, MotionEvent.ACTION_DOWN, 2, 200, InputDevice.SOURCE_MOUSE,
                () -> assertTrue(detector.mIsBackGestureAllowed));
        for (int percent : new int[]{9, 100, 101})
            dispatch(detector, percent, MotionEvent.ACTION_DOWN, 2, 200, InputDevice.SOURCE_TOUCHSCREEN,
                    () -> assertTrue(detector.mIsBackGestureAllowed));
        detector.mIsBackGestureAllowed = false;
        dispatch(detector, 50, MotionEvent.ACTION_DOWN, 2, 200, InputDevice.SOURCE_TOUCHSCREEN,
                () -> assertFalse(detector.mIsBackGestureAllowed));
        assertFalse(detector.mIsBackGestureAllowed);
    }

    @Test public void previousLayoutUsesCurrentRotationAndRestoresEvenOnFailure() throws Throwable {
        var detector = new OldDetector();
        dispatch(detector, 50, MotionEvent.ACTION_DOWN, 1, 600, InputDevice.SOURCE_TOUCHSCREEN,
                () -> assertTrue(detector.mIsBackGestureAllowed));
        detector.mDisplaySize.set(1080, 2400);
        assertThrows(IllegalStateException.class, () ->
                dispatch(detector, 50, MotionEvent.ACTION_DOWN, 1, 600, InputDevice.SOURCE_TOUCHSCREEN, () -> {
                    assertFalse(detector.mIsBackGestureAllowed);
                    throw new IllegalStateException();
                }));
        assertTrue(detector.mIsBackGestureAllowed);
        assertThrows(NoSuchFieldException.class, () -> new BackGestureHeight(UnsupportedDetector.class));
        assertThrows(NoSuchMethodException.class, () -> new BackGestureHeight(Object.class));
    }

    @Test public void heightIsIndependentOfVisibilityAndHandleAndInvalidPreferencesUseStock() {
        String key = BackGestureHeight.KEY;
        var values = Map.<String, Object>of("enabled", false, BackGestureAppearance.MODE, 3, key, 39);
        assertEquals(39, BackGestureHeight.read(values));
        assertTrue(SettingsCatalog.controlEnabled("navigation", key, values));
        assertEquals(100, BackGestureHeight.read(Map.of()));
        for (Object invalid : List.of(0, 9, 101, "50", false)) {
            assertFalse(SettingsCoordinator.validValue("navigation", key, invalid));
            assertEquals(100, BackGestureHeight.read(Map.of(key, invalid)));
        }
    }
}
