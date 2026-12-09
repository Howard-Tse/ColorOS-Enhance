package dev.howard.colorosenhance.navigation;

import android.util.Log;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.reflect.Method;
import java.util.ArrayList;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;

/** Uses the same raw expansion as the native panel, including a reversed drag. */
final class NavigationPanelProgress {
    interface Listener { void changed(boolean controls, float fraction); }

    private NavigationPanelProgress() { }

    static void install(NavigationFollowModule module, ClassLoader loader, ArrayList<HookHandle> hooks,
                        Listener listener) {
        try {
            Class<?> type = Class.forName(
                    "com.oplus.systemui.panelanimation.OplusPanelAnimationExImpl$PanelExpandedFraction", false, loader);
            var changed = method(type, "notifyFractionChange", void.class);
            var read = method(type, "getRawFraction", float.class);
            hooks.add(module.hook(changed).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                listener.changed(false, (float) read.invoke(chain.getThisObject()));
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Notification panel progress unavailable", unavailable);
        }
        try {
            var changed = dev.howard.colorosenhance.controlcenter.NativePanelExpansion.controls(loader);
            hooks.add(module.hook(changed).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                listener.changed(true, (float) chain.getArg(0));
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Control center progress unavailable", unavailable);
        }
        installCollapse(module, loader, hooks, listener, false);
        installCollapse(module, loader, hooks, listener, true);
    }

    private static void installCollapse(NavigationFollowModule module, ClassLoader loader,
                                        ArrayList<HookHandle> hooks, Listener listener, boolean controls) {
        try {
            Class<?> window = Class.forName("com.android.systemui.shade.NotificationShadeWindowControllerImpl",
                    false, loader);
            Method visible = method(window, controls ? "setQSPanelVisible" : "setPanelVisible",
                    void.class, boolean.class);
            hooks.add(module.hook(visible).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                // Back and other immediate dismissals can skip the last expansion callback.
                if (Boolean.FALSE.equals(chain.getArg(0))) listener.changed(controls, 0f);
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Panel window close signal unavailable", unavailable);
        }
    }
}
