package dev.howard.colorosenhance.icons;

import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.lsposed.fluidcloud.CapsuleAvoidance;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Intercept only the capsule controller's area report. Never replace the dispatcher's other policies. */
final class NativeCapsuleAreas {
    interface Sender { void send(Object owner, Object location, List<Rect> areas) throws ReflectiveOperationException; }

    private static final class Entry {
        final Rect stock = new Rect(), sent = new Rect();
    }
    private static final class Window {
        final Map<Object, Entry> entries = new HashMap<>();
        final Rect projected = new Rect();
        boolean measured;
    }
    private final Map<View, Window> windows = new WeakHashMap<>();
    private final Map<Object, Window> controllers = new WeakHashMap<>();
    private final Sender sender;
    private int mode;

    NativeCapsuleAreas(Sender sender) { this.sender = sender; }

    static NativeCapsuleAreas install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> controller = Class.forName("com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController", false, loader);
        // The Kotlin suffix may change when the controller is rebuilt. Require the exact argument types.
        Method report = null;
        for (Method candidate : controller.getDeclaredMethods()) {
            String name = candidate.getName();
            if (!name.equals("setHiddenIconAreas") && !name.startsWith("setHiddenIconAreas$")) continue;
            Class<?>[] args = candidate.getParameterTypes();
            if (args.length != 2 || args[1] != List.class || candidate.getReturnType() != void.class
                    || java.lang.reflect.Modifier.isStatic(candidate.getModifiers())
                    || !args[0].getName().equals("com.android.systemui.statusbar.phone.StatusBarLocation")) continue;
            if (report != null) throw new NoSuchMethodException("Ambiguous capsule areas");
            report = candidate;
        }
        if (report == null) throw new NoSuchMethodException("Capsule areas");
        report.setAccessible(true);
        Method notifyRect = IconReflection.optional(controller, "notifyRect", report.getParameterTypes()[0]);
        if (notifyRect != null) module.deoptimize(notifyRect);
        var original = module.getInvoker(report).setType(XposedInterface.Invoker.Type.ORIGIN);
        var bridge = new NativeCapsuleAreas((owner, where, areas) -> original.invoke(owner, where, areas));
        module.deoptimize(report);
        module.hook(report).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object owner = chain.getThisObject(), where = chain.getArg(0);
            if (Looper.myLooper() == Looper.getMainLooper() && chain.getArg(1) instanceof List<?> areas
                    && areas.size() == 1 && areas.get(0) instanceof Rect stock
                    && ("HOME".equals(String.valueOf(where)) || "KEYGUARD".equals(String.valueOf(where)))
                    && IconReflection.read(owner, "mView") instanceof View host) {
                Rect next = bridge.report(host.getRootView(), owner, where, stock);
                if (!stock.equals(next)) return chain.proceed(new Object[]{where, List.of(next)});
            }
            return chain.proceed();
        });
        return bridge;
    }

    Rect report(View root, Object owner, Object where, Rect stock) {
        Window window = windows.computeIfAbsent(root, ignored -> new Window());
        controllers.put(owner, window);
        Entry entry = window.entries.computeIfAbsent(where, ignored -> new Entry());
        entry.stock.set(stock);
        entry.sent.set(resolve(window, stock));
        return new Rect(entry.sent);
    }

    private Rect resolve(Window window, Rect stock) {
        if (mode == CapsuleAvoidance.STOCK || stock.isEmpty()) return stock;
        if (mode == CapsuleAvoidance.IGNORE) {
            DiagnosticPoint.CAPSULE_AVOIDANCE.observed("ignore");
            return new Rect();
        }
        // Keep the OEM budget until the first real frame. An observed empty band releases it.
        if (!window.measured) return stock;
        if (window.projected.isEmpty()) return new Rect();
        return new Rect(window.projected.left, stock.top, window.projected.right, stock.bottom);
    }

    void configure(int next) {
        if (mode == next) return;
        mode = next;
        for (Window window : windows.values()) {
            window.measured = false;
            replay(window);
        }
    }

    void frame(View root, int left, int right, boolean measured) {
        if (mode != CapsuleAvoidance.SMART) return;
        Window window = windows.computeIfAbsent(root, ignored -> new Window());
        if (window.measured == measured && window.projected.left == left && window.projected.right == right) return;
        window.measured = measured;
        window.projected.set(left, 0, right, 1);
        replay(window);
    }

    private void replay(Window window) {
        // The OEM method already posts to its host. Send at most one change per location per frame.
        controllers.forEach((owner, current) -> {
            if (window != current) return;
            window.entries.forEach((where, entry) -> {
                Rect next = resolve(window, entry.stock);
                if (entry.sent.equals(next)) return;
                try {
                    sender.send(owner, where, List.of(new Rect(next)));
                    entry.sent.set(next);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    DiagnosticReporter.report(DiagnosticPoint.CAPSULE_AVOIDANCE, DiagnosticPoint.State.PARTIAL);
                }
            });
        });
    }
}
