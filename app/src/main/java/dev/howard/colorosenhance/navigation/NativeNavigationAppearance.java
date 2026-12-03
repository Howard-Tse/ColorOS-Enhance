package dev.howard.colorosenhance.navigation;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

/** Changes the existing handle view in its native window, including during recents. */
final class NativeNavigationAppearance {
    private static final DiagnosticPoint POINT = DiagnosticPoint.NAVIGATION_APPEARANCE;
    private final NavigationFollowModule module;
    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<View, Handle> handles = new WeakHashMap<>();
    private final Paint paint = new Paint();
    private NavigationAppearance style = NavigationAppearance.from(Map.of());
    private boolean observed, failed;
    private final Runnable reload = this::reload;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        main.removeCallbacks(reload);
        main.post(reload);
    };
    private static final class Handle {
        final NavigationAppearance.Width width = new NavigationAppearance.Width();
        float darkIntensity = Float.NaN;
    }

    NativeNavigationAppearance(NavigationFollowModule module) {
        this.module = module;
    }

    void install(ClassLoader loader) {
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            prefs = module.getRemotePreferences(NavigationFollowModule.GROUP);
            Class<?> handle = Class.forName("com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle",
                    false, loader);
            Method layout = NavigationFollowModule.method(handle, "onLayout", void.class, boolean.class,
                    int.class, int.class, int.class, int.class);
            Method vertical = NavigationFollowModule.method(handle, "setVertical", void.class, boolean.class);
            Method setIntensity = NavigationFollowModule.method(handle, "setDarkIntensity", void.class, float.class);
            Method draw = NavigationFollowModule.method(handle, "onDraw", void.class, Canvas.class);
            Field height = NavigationFollowModule.field(handle, "mHeight", int.class);
            Field bottom = NavigationFollowModule.field(handle, "mHandleBottom", int.class);
            Field radius = NavigationFollowModule.field(handle, "mRadius", int.class);
            Field press = NavigationFollowModule.field(handle, "longPressAnimProgress", float.class);
            Field growth = NavigationFollowModule.field(handle, "mAdditionalHeightForAnimation", float.class);
            Field nativePaint = NavigationFollowModule.field(handle, "mPaint", Paint.class);
            hooks.add(module.hook(layout).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object result = chain.proceed();
                applyWidth((View) chain.getThisObject(), false);
                return result;
            }));
            hooks.add(module.hook(vertical).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object result = chain.proceed();
                applyWidth((View) chain.getThisObject(), true);
                return result;
            }));
            hooks.add(module.hook(setIntensity).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object result = chain.proceed();
                View view = (View) chain.getThisObject();
                if (Looper.myLooper() == main.getLooper()) {
                    var state = handles.computeIfAbsent(view, unused -> new Handle());
                    float intensity = (float) chain.getArg(0);
                    if (Float.compare(state.darkIntensity, intensity) != 0) {
                        state.darkIntensity = intensity;
                        if (!failed && style.enabled() && style.hasTint()) view.invalidate();
                    }
                }
                return result;
            }));
            hooks.add(module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain -> {
                View view = (View) chain.getThisObject();
                if (!failed && style.changesDrawing() && view.getWidth() > 0 && view.getHeight() > 0) {
                    try {
                        int base = height.getInt(view);
                        float pressed = base + growth.getFloat(view) * press.getFloat(view);
                        if (base > 0 && Float.isFinite(pressed) && pressed > 0 && nativePaint.get(view) instanceof Paint stock) {
                            var shape = style.shape(view.getWidth(), view.getHeight(), base, pressed,
                                    bottom.getInt(view), radius.getInt(view), view.getResources().getDisplayMetrics().density);
                            paint.set(stock);
                            Handle state = handles.get(view);
                            if (state != null && style.hasTint())
                                paint.setColor(style.color(stock.getColor(), state.darkIntensity));
                            ((Canvas) chain.getArg(0)).drawRoundRect(0, shape.top(), view.getWidth(), shape.bottom(),
                                    shape.radius(), shape.radius(), paint);
                            observe();
                            return null;
                        }
                    } catch (IllegalAccessException | RuntimeException | LinkageError error) { deferFailure(error); }
                }
                if (!failed && !observed && style.enabled() && view.isShown()) observe();
                return chain.proceed();
            }));
            reload();
            prefs.registerOnSharedPreferenceChangeListener(listener);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            failed = true;
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(POINT, error);
            module.log(Log.WARN, "COSNavigation", "Navigation appearance interface unavailable", error);
        }
    }

    private void applyWidth(View view, boolean nativeLayout) {
        if (Looper.myLooper() != main.getLooper()) return;
        try {
            var params = view.getLayoutParams();
            if (params == null || params.width <= 0) return;
            var state = handles.computeIfAbsent(view, unused -> new Handle());
            int next = state.width.update(params.width, nativeLayout, style);
            if (params.width != next) {
                params.width = next;
                view.setLayoutParams(params);
            }
        } catch (RuntimeException | LinkageError error) { deferFailure(error); }
    }

    private void reload() {
        if (failed) return;
        NavigationAppearance next;
        try { next = NavigationAppearance.from(prefs.getAll()); }
        catch (RuntimeException unavailable) { next = NavigationAppearance.from(Map.of()); }
        if (!style.equals(next)) {
            observed = false;
            style = next;
            repaint();
        }
        DiagnosticReporter.report(POINT, observed ? DiagnosticPoint.State.ACTIVE
                : style.enabled() ? DiagnosticPoint.State.WAITING : DiagnosticPoint.State.INSTALLED);
    }

    private void repaint() {
        for (View view : new ArrayList<>(handles.keySet())) {
            applyWidth(view, false);
            view.invalidate();
        }
    }

    private void observe() {
        if (observed) return;
        observed = true;
        DiagnosticReporter.report(POINT, DiagnosticPoint.State.ACTIVE);
    }

    private void deferFailure(Throwable error) {
        if (failed) return;
        failed = true;
        style = NavigationAppearance.from(Map.of());
        main.post(this::repaint);
        DiagnosticReporter.report(POINT, DiagnosticPoint.State.FAILED);
        DiagnosticReporter.failure(POINT, error);
        module.log(Log.WARN, "COSNavigation", "Navigation appearance deferred to native behavior", error);
    }
}
