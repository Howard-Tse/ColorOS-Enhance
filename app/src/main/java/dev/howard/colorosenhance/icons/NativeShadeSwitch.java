package dev.howard.colorosenhance.icons;

import android.graphics.PointF;
import android.view.MotionEvent;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Tracks the OEM top-edge panel switch through dragging and native settling. */
final class NativeShadeSwitch implements BooleanSupplier {
    private final Field from, finishing;
    private WeakReference<Object> controller = new WeakReference<>(null);
    private boolean dragging;

    private NativeShadeSwitch(Field from, Field finishing) {
        this.from = from;
        this.finishing = finishing;
    }

    static void install(StatusIconsModule module, ClassLoader loader, ShadeIconOrder ordering)
            throws ReflectiveOperationException {
        Class<?> type = Class.forName("com.oplus.systemui.separate.OplusPanelViewPagerController", false, loader);
        var start = IconReflection.method(type, "onScrollYStart", float.class, MotionEvent.class);
        var end = IconReflection.method(type, "onScrollYEnd", PointF.class, float.class, MotionEvent.class, boolean.class);
        Field from = type.getDeclaredField("downExpanded"), finishing = type.getDeclaredField("fractionListeners");
        if (start.getReturnType() != void.class || end.getReturnType() != void.class
                || !from.getType().isEnum() || !Set.class.isAssignableFrom(finishing.getType()))
            throw new NoSuchMethodException("Native vertical panel switch");
        from.setAccessible(true);
        finishing.setAccessible(true);
        var state = new NativeShadeSwitch(from, finishing);
        var startHook = module.hook(start).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            state.begin(chain.getThisObject());
            return chain.proceed();
        });
        try {
            module.hook(end).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                try { return chain.proceed(); }
                finally { if (state.controller.get() == chain.getThisObject()) state.dragging = false; }
            });
        } catch (RuntimeException | LinkageError unavailable) {
            startHook.unhook();
            throw unavailable;
        }
        ordering.nativeSwitch(state);
    }

    private void begin(Object owner) throws IllegalAccessException {
        Object panel = from.get(owner);
        dragging = panel instanceof Enum<?> value
                && ("QS".equals(value.name()) || "NOTIFICATION".equals(value.name()));
        controller = new WeakReference<>(dragging ? owner : null);
    }

    @Override public boolean getAsBoolean() {
        Object owner = controller.get();
        if (owner == null) return false;
        if (dragging) return true;
        try {
            if (finishing.get(owner) instanceof Set<?> pending && !pending.isEmpty()) return true;
        } catch (IllegalAccessException | RuntimeException unavailable) {
            // The view-based switch detection remains available.
        }
        controller.clear();
        return false;
    }
}
