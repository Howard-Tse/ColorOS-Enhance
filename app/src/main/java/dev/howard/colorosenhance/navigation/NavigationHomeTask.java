package dev.howard.colorosenhance.navigation;

import android.os.Handler;
import android.util.Log;
import android.view.Display;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Consumer;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.field;
import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;

/** Tracks the focused Home task through SystemUI's existing task stack listener. */
final class NavigationHomeTask {
    private static final String SHARED = "com.android.systemui.shared.system.";
    private static final int ACTIVITY_TYPE_HOME = 2;

    private final NavigationFollowModule module;
    private final Handler ui;
    private final Consumer<Boolean> changed;
    private final Method register, unregister, focused, activityType;
    private final Field displayId;
    private final Object listeners, listener, taskManager;
    private final Runnable refresh = this::query;
    private boolean registered, querying, changedWhileQuerying, failed;

    NavigationHomeTask(NavigationFollowModule module, ClassLoader loader, Handler ui, Consumer<Boolean> changed)
            throws ReflectiveOperationException {
        this.module = module;
        this.ui = ui;
        this.changed = changed;
        Class<?> stack = Class.forName(SHARED + "TaskStackChangeListeners", false, loader);
        Class<?> callback = Class.forName(SHARED + "TaskStackChangeListener", false, loader);
        listeners = method(stack, "getInstance", stack).invoke(null);
        register = method(stack, "registerTaskStackListener", void.class, callback);
        unregister = method(stack, "unregisterTaskStackListener", void.class, callback);
        listener = Proxy.newProxyInstance(loader, new Class<?>[]{callback}, (proxy, call, args) -> switch (call.getName()) {
            case "onTaskMovedToFront", "onTaskStackChanged" -> {
                ui.removeCallbacks(refresh);
                ui.post(refresh);
                yield null;
            }
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "ColorOS Enhance Home task listener";
            default -> null;
        });
        Class<?> manager = Class.forName("android.app.ActivityTaskManager", false, loader);
        Class<?> service = Class.forName("android.app.IActivityTaskManager", false, loader);
        Class<?> rootTask = Class.forName("android.app.ActivityTaskManager$RootTaskInfo", false, loader);
        Class<?> task = Class.forName("android.app.TaskInfo", false, loader);
        taskManager = method(manager, "getService", service).invoke(null);
        focused = method(service, "getFocusedRootTaskInfo", rootTask);
        activityType = method(task, "getActivityType", int.class);
        displayId = field(task, "displayId", int.class);
    }

    void setEnabled(boolean enabled) {
        if (registered == enabled || (enabled && failed)) return;
        try {
            if (enabled) {
                register.invoke(listeners, listener);
                registered = true;
                query();
            } else {
                unregister.invoke(listeners, listener);
                registered = false;
                ui.removeCallbacks(refresh);
                changed.accept(false);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            module.log(Log.WARN, "COSNavigation", "Home task listener unavailable", error);
        }
    }

    private void query() {
        if (!registered) return;
        if (querying) {
            changedWhileQuerying = true;
            return;
        }
        querying = true;
        ForkJoinPool.commonPool().execute(() -> {
            boolean home = false;
            try {
                Object current = focused.invoke(taskManager);
                home = current != null && displayId.getInt(current) == Display.DEFAULT_DISPLAY
                        && (int) activityType.invoke(current) == ACTIVITY_TYPE_HOME;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                module.log(Log.WARN, "COSNavigation", "Could not read the focused Home task", error);
                ui.post(() -> {
                    failed = true;
                    setEnabled(false);
                });
            }
            boolean currentHome = home;
            ui.post(() -> {
                querying = false;
                if (changedWhileQuerying) {
                    changedWhileQuerying = false;
                    query();
                } else if (registered) changed.accept(currentHome);
            });
        });
    }
}
