package dev.lsposed.fluidcloud;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Read the same bottom border and damping as the keyguard stack. Never run
 * apply() here: it mutates the live view states, including hidden/alpha flags. */
record NotificationStackProjection(Field extension, Method border, Class<?> ordinary, Method children,
                                   Object algorithm, Method initialize, Method dimensions, Method padding,
                                   Method large, Method compute, Method top, Method scale) {
    record Placement(float y, float scale) { }
    record Layout(float bottom, float gap, int largeHeight, Object dimensions, View tail) {
        boolean restart(View child, int height) {
            return child != tail || height > largeHeight;
        }
    }

    static NotificationStackProjection resolve(Context system) {
        try {
            ClassLoader loader = system.getClassLoader();
            String base = "com.android.systemui.statusbar.notification.";
            Class<?> stack = Reflect.type(loader, base + "stack.NotificationStackScrollLayout");
            Field extension = Reflect.field(stack, "mExt", Object.class);
            String path = "com.oplus.systemui.notification.lockscreen.stack.algorithm.";
            Class<?> type = Reflect.type(loader, path + "DynamicStackAlgorithm");
            Class<?> dims = Reflect.type(loader, path + "DynamicStackDimens");
            Class<?> result = Reflect.type(loader, type.getName() + "$DampedStackLayout");
            return new NotificationStackProjection(extension,
                    Reflect.method(extension.getType(), "getStackedBottomBorder", float.class),
                    Reflect.type(loader, base + "row.ExpandableNotificationRow"),
                    Reflect.method(stack, "getVisibleChildren", List.class),
                    type.getConstructor(Context.class).newInstance(system),
                    Reflect.method(type, "initializeDimensCache", void.class),
                    Reflect.method(type, "currentDynamicStackDimens", dims),
                    Reflect.method(dims, "getPaddingBetweenElements", float.class),
                    Reflect.method(dims, "getLargeNotificationHeight", int.class),
                    Reflect.method(type, "computeDampedStackLayout", result,
                            float.class, float.class, float.class, dims, boolean.class),
                    Reflect.method(result, "getTranslationY", float.class),
                    Reflect.method(result, "getScale", float.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    Layout layout(ViewGroup stack) {
        if (!extension.getDeclaringClass().isInstance(stack)) return null;
        float bottom = (float) Reflect.call(border, Reflect.get(extension, stack));
        if (!(bottom > 0) || !Float.isFinite(bottom)) return null;
        Reflect.call(initialize, algorithm);
        Object dims = Reflect.call(dimensions, algorithm);
        var rows = (List<?>) Reflect.call(children, stack);
        return new Layout(bottom, (float) Reflect.call(padding, dims), (int) Reflect.call(large, dims),
                dims, notificationTail(rows, ordinary));
    }

    static View notificationTail(List<?> rows, Class<?> ordinary) {
        // A custom card can be the last movable view while SystemUI still has
        // rows below it. Reserve early end damping for a terminal notification.
        if (rows == null || rows.isEmpty()) return null;
        Object last = rows.get(rows.size() - 1);
        return last instanceof View view && ordinary.isInstance(view) ? view : null;
    }

    Placement place(Layout layout, float y, int height, View child) {
        if (y + height <= layout.bottom()) return new Placement(y, 1f);
        Object result = Reflect.call(compute, algorithm, y, (float) height, layout.bottom(),
                layout.dimensions(), layout.restart(child, height));
        return new Placement((float) Reflect.call(top, result), (float) Reflect.call(scale, result));
    }
}
