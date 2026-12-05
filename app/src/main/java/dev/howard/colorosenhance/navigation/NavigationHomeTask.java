package dev.howard.colorosenhance.navigation;

import android.os.Handler;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.ComponentName;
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
    record Focus(boolean home, int taskId, ComponentName activity) {
        boolean matches(int task, ComponentName component) {
            return !home && taskId == task && activity != null && activity.equals(component);
        }

        boolean matchesTask(int task, ComponentName component) {
            return !home && taskId == task && activity != null && component != null
                    && activity.getPackageName().equals(component.getPackageName());
        }
    }

    private static final String SHARED = "com.android.systemui.shared.system.";
    private static final int ACTIVITY_TYPE_HOME = 2;

    private final NavigationFollowModule module;
    private final Handler ui;
    private final Consumer<Focus> changed;
    private final Method register, unregister, focused, activityType;
    private final Field displayId, focusedTask, taskId, topActivity;
    private final Object listeners, listener, taskManager;
    private final Runnable refresh = this::query;
    private boolean registered, querying, changedWhileQuerying, failed;

    NavigationHomeTask(NavigationFollowModule module, ClassLoader loader, Handler ui,
                       Consumer<Focus> changed)
            throws ReflectiveOperationException {
        this.module = module;
        this.ui = ui;
        this.changed = changed;
        Class<?> stack = Class.forName(SHARED + "TaskStackChangeListeners", false, loader);
        Class<?> callback = Class.forName(SHARED + "TaskStackChangeListener", false, loader);
        listeners = method(stack, "getInstance", stack).invoke(null);
        register = method(stack, "registerTaskStackListener", void.class, callback);
        unregister = method(stack, "unregisterTaskStackListener", void.class, callback);
        Class<?> task = Class.forName("android.app.TaskInfo", false, loader);
        activityType = method(task, "getActivityType", int.class);
        displayId = field(task, "displayId", int.class);
        taskId = field(task, "taskId", int.class);
        topActivity = field(task, "topActivity", ComponentName.class);
        Field focusedField;
        try { focusedField = field(task, "isFocused", boolean.class); }
        catch (NoSuchFieldException unavailable) { focusedField = null; }
        focusedTask = focusedField;
        listener = Proxy.newProxyInstance(loader, new Class<?>[]{callback}, (proxy, call, args) -> switch (call.getName()) {
            case "onTaskMovedToFront", "onTaskStackChanged" -> {
                ui.removeCallbacks(refresh);
                // The posted focus query can still be reporting the app we just left.
                if (registered && args != null && args.length == 1 && args[0] instanceof RunningTaskInfo taskInfo
                        && displayId.getInt(taskInfo) == Display.DEFAULT_DISPLAY && focusedTask != null
                        && focusedTask.getBoolean(taskInfo)) {
                    Focus focus = readFocus(taskInfo);
                    if (focus != null) changed.accept(focus);
                    if (querying) changedWhileQuerying = true;
                }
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
        taskManager = method(manager, "getService", service).invoke(null);
        focused = method(service, "getFocusedRootTaskInfo", rootTask);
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
                changed.accept(null);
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
            Focus focus = null;
            try {
                Object current = focused.invoke(taskManager);
                if (current != null && displayId.getInt(current) == Display.DEFAULT_DISPLAY) focus = readFocus(current);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                module.log(Log.WARN, "COSNavigation", "Could not read the focused Home task", error);
                ui.post(() -> {
                    failed = true;
                    setEnabled(false);
                });
            }
            Focus result = focus;
            ui.post(() -> {
                querying = false;
                if (changedWhileQuerying) {
                    changedWhileQuerying = false;
                    query();
                } else if (registered && result != null) changed.accept(result);
            });
        });
    }

    private Focus readFocus(Object info) throws ReflectiveOperationException {
        int type = (int) activityType.invoke(info);
        return type == 0 ? null : new Focus(type == ACTIVITY_TYPE_HOME, taskId.getInt(info),
                (ComponentName) topActivity.get(info));
    }

    void refreshFocus() {
        ui.removeCallbacks(refresh);
        query();
    }
}
