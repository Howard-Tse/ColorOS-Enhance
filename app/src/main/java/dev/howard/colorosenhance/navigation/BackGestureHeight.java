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

/** Restricts back recognition while preserving ColorOS's native delivery of intercepted edge touches. */
public final class BackGestureHeight {
    public static final String KEY = "side_back_height_percent";
    public static final int MIN = 10, DEFAULT = 100;
    private static final DiagnosticPoint POINT = DiagnosticPoint.NAVIGATION_BACK_HEIGHT;
    private final Method motion;
    private final Field size, backAllowed, withinInsets, allowGesture;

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
        backAllowed = field(detector, "mIsBackGestureAllowed", boolean.class);
        withinInsets = field(detector, "mIsWithinInsets", boolean.class);
        allowGesture = field(detector, "mAllowGesture", boolean.class);
        if (Modifier.isStatic(motion.getModifiers()) || Modifier.isStatic(size.getModifiers())
                || Modifier.isStatic(backAllowed.getModifiers()) || Modifier.isFinal(backAllowed.getModifiers())
                || Modifier.isStatic(withinInsets.getModifiers()) || Modifier.isStatic(allowGesture.getModifiers()))
            throw new NoSuchFieldException("Expected per-detector back gesture state");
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
        if (!Float.isFinite(y) || y < 0 || y >= limit || !backAllowed.getBoolean(detector)) return chain.proceed();
        // The input service already owns the edge. Only (withinInsets && !allowGesture)
        // lets the detector hand the DOWN back immediately outside game mode.
        backAllowed.setBoolean(detector, false);
        try {
            chain.proceed();
        } finally {
            backAllowed.setBoolean(detector, true);
        }
        if (withinInsets.getBoolean(detector) && !allowGesture.getBoolean(detector)) POINT.observed();
        return null;
    }
}
