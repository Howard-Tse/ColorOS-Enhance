package dev.howard.colorosenhance.navigation;

import android.graphics.Point;
import android.view.InputDevice;
import android.view.MotionEvent;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.function.IntSupplier;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.field;
import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;

/** Narrows the native side detector's initial hit test. The detector still owns the entire stream. */
public final class BackGestureHeight {
    public static final String KEY = "side_back_height_percent";
    public static final int MIN = 10, DEFAULT = 100;
    private static final DiagnosticPoint POINT = DiagnosticPoint.NAVIGATION_BACK_HEIGHT;
    private final Method motion;
    private final Field size, statusBar;

    public static int read(Map<String, ?> values) {
        return values.get(KEY) instanceof Integer n && n >= MIN && n <= DEFAULT ? n : DEFAULT;
    }

    static int top(int height, int percent) {
        return Math.round(height * ((100 - percent) / 100f));
    }

    BackGestureHeight(Class<?> detector) throws ReflectiveOperationException {
        Method entry;
        try {
            entry = method(detector, "onMotionEventImpl", void.class, MotionEvent.class, Map.class);
        } catch (NoSuchMethodException older) {
            entry = method(detector, "onMotionEventImpl", void.class, MotionEvent.class);
        }
        motion = entry;
        size = field(detector, "mDisplaySize", Point.class);
        statusBar = field(detector, "mStatusBarHeight", int.class);
        if (Modifier.isStatic(motion.getModifiers()) || Modifier.isStatic(size.getModifiers())
                || Modifier.isStatic(statusBar.getModifiers()) || Modifier.isFinal(statusBar.getModifiers()))
            throw new NoSuchFieldException("Expected a per-detector gesture boundary");
    }

    static void install(NavigationFollowModule module, ClassLoader loader, IntSupplier height) {
        try {
            var contract = new BackGestureHeight(Class.forName(
                    "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector", false, loader));
            module.hook(contract.motion).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> contract.onMotion(chain, height.getAsInt()));
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            DiagnosticReporter.unavailable(POINT, unsupported);
        }
    }

    Object onMotion(XposedInterface.Chain chain, int percent) throws Throwable {
        if (percent < MIN || percent >= DEFAULT) return chain.proceed();
        MotionEvent event = (MotionEvent) chain.getArg(0);
        if (event.getActionMasked() != MotionEvent.ACTION_DOWN || !event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return chain.proceed();
        Object detector = chain.getThisObject();
        Point display = (Point) size.get(detector);
        if (display == null || display.y <= 0) return chain.proceed();
        int limit = top(display.y, percent);
        float y = event.getY();
        if (y >= limit || !Float.isFinite(y)) return chain.proceed();
        int original = statusBar.getInt(detector);
        // Both layouts reject y <= mStatusBarHeight before starting input interception.
        // Leave stock exclusions and touches inside the requested range completely untouched.
        if (original < 0 || y <= original) return chain.proceed();
        statusBar.setInt(detector, limit);
        try {
            Object result = chain.proceed();
            POINT.observed();
            return result;
        } finally {
            if (statusBar.getInt(detector) == limit) statusBar.setInt(detector, original);
        }
    }
}
