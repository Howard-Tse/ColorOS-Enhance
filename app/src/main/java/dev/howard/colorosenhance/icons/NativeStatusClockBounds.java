package dev.howard.colorosenhance.icons;

import android.view.View;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

/** Gives the OEM capsule overlap check the HOME clock's laid out text width. */
final class NativeStatusClockBounds {
    private NativeStatusClockBounds() {}

    static void install(StatusIconsModule module, ClassLoader loader, HomeIconOrder home, BooleanSupplier enabled) {
        try {
            Class<?> pair = Class.forName("kotlin.Pair", false, loader);
            Method first = pair.getMethod("getFirst"), second = pair.getMethod("getSecond");
            Constructor<?> create = pair.getConstructor(Object.class, Object.class);
            Class<?> clockType = Class.forName("com.oplus.systemui.statusbar.widget.StatClock", false, loader);
            Method layout = IconReflection.method(clockType, "onLayout", boolean.class,
                    int.class, int.class, int.class, int.class);
            Class<?> binding = Class.forName("com.oplus.systemui.statusbar.pipeline.shared.ui.binder.StatClockViewBindingImpl",
                    false, loader);
            Method areas = IconReflection.optional(binding, "onLayoutAreasChanged", pair, pair);
            if (areas != null) {
                var inLayout = new ThreadLocal<TextView>();
                module.deoptimize(layout);
                module.hook(layout).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (!enabled.getAsBoolean() || !(chain.getThisObject() instanceof TextView clock)
                            || !home.isHomeClock(clock)) return chain.proceed();
                    inLayout.set(clock);
                    try { return chain.proceed(); }
                    finally { inLayout.remove(); }
                });
                module.hook(areas).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    TextView clock = inLayout.get();
                    if (clock == null) return chain.proceed();
                    return chain.proceed(new Object[]{
                            textArea(clock, chain.getArg(0), first, second, create),
                            textArea(clock, chain.getArg(1), first, second, create)});
                });
            } else {
                Class<?> locations = Class.forName("com.oplus.systemui.statusbar.seeding.ILocationCalculatorKt", false, loader);
                Method location = IconReflection.method(locations, "computeSeedlingHiddenLocation", View.class, boolean.class);
                if (location.getReturnType() != pair) return;
                module.deoptimize(layout);
                module.hook(location).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object nativeArea = chain.proceed();
                    return enabled.getAsBoolean() && chain.getArg(0) instanceof TextView clock && home.isHomeClock(clock)
                            ? textArea(clock, nativeArea, first, second, create) : nativeArea;
                });
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Keep native overlap detection on firmwares without either clock binding.
        }
    }

    private static Object textArea(TextView clock, Object area, Method first, Method second, Constructor<?> create)
            throws ReflectiveOperationException {
        float right = HomeIconOrder.clockTextRight(clock);
        if (!Float.isFinite(right) || right <= 0 || area == null) return area;
        if (!(first.invoke(area) instanceof Integer start) || !(second.invoke(area) instanceof Integer end)
                || end <= start) return area;
        int textEnd = start + Math.round(right * Math.abs(clock.getScaleX()));
        return textEnd < end ? create.newInstance(start, textEnd) : area;
    }
}
