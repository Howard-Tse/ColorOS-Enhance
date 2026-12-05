package dev.howard.colorosenhance.navigation;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.WeakHashMap;

/** Suppresses paint from the navigation bar's own drawable while retaining its transition state. */
final class NativeNavigationBackground {
    private static final DiagnosticPoint POINT = DiagnosticPoint.NAVIGATION_BACKGROUND;
    private static final String KEY = NavigationFollowModule.TRANSPARENT_BACKGROUND;
    // QuickStepContract.NAV_BAR_MODE_GESTURAL.
    private static final int GESTURAL_MODE = 2;
    private final NavigationFollowModule module;
    private final Handler main = new Handler(Looper.getMainLooper());
    // Navigation views and their drawables are created, drawn and invalidated on the UI thread.
    private final WeakHashMap<Drawable, WeakReference<Object>> owners = new WeakHashMap<>();
    private final HashSet<Method> drawHooks = new HashSet<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (key == null || KEY.equals(key)) main.post(this::reload);
    };
    private SharedPreferences prefs;
    private boolean enabled;
    private boolean observed;

    NativeNavigationBackground(NavigationFollowModule module) {
        this.module = module;
    }

    void install(ClassLoader loader) {
        var hooks = new ArrayList<HookHandle>();
        try {
            Class<?> transitions;
            try {
                transitions = Class.forName("com.android.systemui.navigationbar.views.NavigationBarTransitions",
                        false, loader);
            } catch (ClassNotFoundException olderFirmware) {
                transitions = Class.forName("com.android.systemui.navigationbar.NavigationBarTransitions",
                        false, loader);
            }
            Field background = transitions.getSuperclass().getDeclaredField("mBarBackground");
            if (!Drawable.class.isAssignableFrom(background.getType())) throw new NoSuchFieldException("mBarBackground");
            background.setAccessible(true);
            Field mode = NavigationFollowModule.field(transitions, "mNavBarMode", int.class);
            Class<?> view = transitions.getDeclaredField("mView").getType();
            if (!View.class.isAssignableFrom(view)) throw new NoSuchFieldException("mView");
            Method setMode;
            try {
                setMode = NavigationFollowModule.method(view, "setNavBarMode", void.class, int.class, boolean.class);
            } catch (NoSuchMethodException olderFirmware) {
                setMode = NavigationFollowModule.method(view, "setNavBarMode", void.class, int.class);
            }
            prefs = module.getRemotePreferences(NavigationFollowModule.GROUP);
            for (var constructor : transitions.getDeclaredConstructors()) {
                hooks.add(module.hook(constructor).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    bind(chain.getThisObject(), background, mode);
                    return result;
                }));
            }
            hooks.add(module.hook(setMode).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                Drawable drawable = ((View) chain.getThisObject()).getBackground();
                if (enabled && owners.containsKey(drawable)) {
                    observed = false;
                    DiagnosticReporter.report(POINT, DiagnosticPoint.State.WAITING);
                    drawable.invalidateSelf();
                }
                return result;
            }));
            prefs.registerOnSharedPreferenceChangeListener(listener);
            main.post(this::reload);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            hooks.forEach(HookHandle::unhook);
            reportUnavailable(unavailable);
        }
    }

    private void bind(Object transitions, Field background, Field mode) {
        try {
            if (!(background.get(transitions) instanceof Drawable drawable)) return;
            Method draw = drawable.getClass().getMethod("draw", Canvas.class);
            if (draw.getReturnType() != void.class || Modifier.isAbstract(draw.getModifiers())
                    || draw.getDeclaringClass() == Drawable.class) throw new NoSuchMethodException("navigation background draw");
            if (!drawHooks.contains(draw)) {
                module.hook(draw).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (!enabled) return chain.proceed();
                    WeakReference<Object> owner = owners.get(chain.getThisObject());
                    Object value = owner == null ? null : owner.get();
                    if (value == null || mode.getInt(value) != GESTURAL_MODE) return chain.proceed();
                    if (!observed) {
                        observed = true;
                        DiagnosticReporter.report(POINT, DiagnosticPoint.State.ACTIVE);
                    }
                    Canvas canvas = (Canvas) chain.getArg(0);
                    int save = canvas.save();
                    try {
                        // A clipped draw still advances the native solid and gradient animations.
                        canvas.clipRect(0, 0, 0, 0);
                        return chain.proceed();
                    } finally {
                        canvas.restoreToCount(save);
                    }
                });
                drawHooks.add(draw);
            }
            owners.put(drawable, new WeakReference<>(transitions));
            DiagnosticReporter.report(POINT, enabled ? DiagnosticPoint.State.WAITING : DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            reportUnavailable(unavailable);
        }
    }

    private void reload() {
        boolean next = false;
        try {
            next = prefs.getBoolean(KEY, false);
        } catch (RuntimeException unavailable) {
            DiagnosticReporter.failure(POINT, unavailable);
        }
        if (enabled == next) return;
        enabled = next;
        observed = false;
        if (!owners.isEmpty()) {
            DiagnosticReporter.report(POINT, enabled ? DiagnosticPoint.State.WAITING : DiagnosticPoint.State.INSTALLED);
            new ArrayList<>(owners.keySet()).forEach(Drawable::invalidateSelf);
        }
    }

    private void reportUnavailable(Throwable error) {
        DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
        DiagnosticReporter.failure(POINT, error);
        module.log(Log.WARN, "COSNavigation", "Navigation bar background interface unavailable", error);
    }
}
