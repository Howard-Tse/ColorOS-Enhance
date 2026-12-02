package dev.howard.colorosenhance.icons;

import android.content.res.Resources;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.IntSupplier;

/** StatClock measures and resets its paint using a firmware dimension. Scale that same input. */
final class NativeStatusClockSize {
    private record Measurement(Resources resources, int dimension, int percent) {}

    private final ThreadLocal<Measurement> current = new ThreadLocal<>();
    private final Set<TextView> homeClocks = Collections.newSetFromMap(new WeakHashMap<>());
    private final Class<?> clockType;
    private int dimension;

    NativeStatusClockSize(XposedModule module, ClassLoader loader, IntSupplier size) throws ReflectiveOperationException {
        clockType = Class.forName("com.oplus.systemui.statusbar.widget.StatClock", false, loader);
        var measure = clockType.getDeclaredMethod("onMeasure", int.class, int.class);
        var readDimension = Resources.class.getMethod("getDimensionPixelSize", int.class);
        var scoped = module.hook(measure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            int percent = size.getAsInt();
            if (percent == 100 || !(chain.getThisObject() instanceof TextView clock) || !homeClocks.contains(clock))
                return chain.proceed();
            Measurement previous = current.get();
            current.set(new Measurement(clock.getContext().getResources(), dimension, percent));
            try {
                return chain.proceed();
            } finally {
                if (previous == null) current.remove();
                else current.set(previous);
            }
        });
        try {
            module.hook(readDimension).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (size.getAsInt() == 100) return result;
                Measurement measuring = current.get();
                if (measuring == null || measuring.resources() != chain.getThisObject()
                        || measuring.dimension() != (int) chain.getArg(0)) return result;
                return Math.round((int) result * measuring.percent() / 100f);
            });
        } catch (RuntimeException failure) {
            scoped.unhook();
            throw failure;
        }
        module.deoptimize(measure);
    }

    @android.annotation.SuppressLint("DiscouragedApi") // This is the dimension consumed by the OEM clock.
    void registerHome(TextView clock) {
        if (!clockType.isInstance(clock)) return;
        if (dimension == 0)
            dimension = clock.getContext().getResources().getIdentifier("stat_clock_size", "dimen", "com.android.systemui");
        if (dimension != 0) homeClocks.add(clock);
    }

    int baseline(TextView clock) {
        return clock != null && homeClocks.contains(clock)
                ? clock.getContext().getResources().getDimensionPixelSize(dimension) : 0;
    }
}
