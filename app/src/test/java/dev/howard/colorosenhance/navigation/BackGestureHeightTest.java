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
        int mStatusBarHeight = 95;
        void onMotionEventImpl(MotionEvent event, Map<?, ?> displays) { }
    }

    static final class OldDetector {
        final Point mDisplaySize = new Point(2400, 1080);
        int mStatusBarHeight = 76;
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

    @Test public void heightOnlyRestrictsStartsOnEitherSideAndRestoresDetector() throws Throwable {
        var detector = new NewDetector();
        for (int x : new int[]{1, 1079}) {
            for (int y : new int[]{15, 96, 1199, 1200, 1800}) {
                dispatch(detector, 50, MotionEvent.ACTION_DOWN, x, y, InputDevice.SOURCE_TOUCHSCREEN,
                        () -> assertEquals(y >= 1200, y > detector.mStatusBarHeight));
                assertEquals(95, detector.mStatusBarHeight);
            }
        }
        for (int action : new int[]{MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP})
            dispatch(detector, 50, action, 2, 200, InputDevice.SOURCE_TOUCHSCREEN,
                    () -> assertEquals(95, detector.mStatusBarHeight));
        dispatch(detector, 50, MotionEvent.ACTION_DOWN, 2, 200, InputDevice.SOURCE_MOUSE,
                () -> assertEquals(95, detector.mStatusBarHeight));
        dispatch(detector, 100, MotionEvent.ACTION_DOWN, 2, 200, InputDevice.SOURCE_TOUCHSCREEN,
                () -> assertEquals(95, detector.mStatusBarHeight));
        dispatch(detector, 99, MotionEvent.ACTION_DOWN, 2, 20, InputDevice.SOURCE_TOUCHSCREEN,
                () -> assertEquals(95, detector.mStatusBarHeight));
    }

    @Test public void previousLayoutUsesCurrentRotationAndRestoresEvenOnFailure() throws Throwable {
        var detector = new OldDetector();
        dispatch(detector, 50, MotionEvent.ACTION_DOWN, 1, 300, InputDevice.SOURCE_TOUCHSCREEN,
                () -> assertEquals(540, detector.mStatusBarHeight));
        detector.mDisplaySize.set(1080, 2400);
        assertThrows(IllegalStateException.class, () ->
                dispatch(detector, 50, MotionEvent.ACTION_DOWN, 1, 300, InputDevice.SOURCE_TOUCHSCREEN, () -> {
                    assertEquals(1200, detector.mStatusBarHeight);
                    throw new IllegalStateException();
                }));
        assertEquals(76, detector.mStatusBarHeight);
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
