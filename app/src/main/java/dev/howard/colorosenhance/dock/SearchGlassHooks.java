package dev.howard.colorosenhance.dock;

import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;

import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.SEARCH_GLASS;

/** Launcher draws a child, the plate, then the spotlight, search glyphs and dots. */
public final class SearchGlassHooks {
    private static final String BLUR = "com.android.launcher3.uioverrides.states.blurdrawable.";
    record Api(Method dispatch, Method plate, Method radius, Method visibility, Field child, Field glass,
               Field bounds, Field opacity, Class<?> blur) {
        private static Field field(Class<?> type, String name, Class<?> expected) throws NoSuchFieldException {
            Field field = type.getDeclaredField(name);
            if (Modifier.isStatic(field.getModifiers()) || !expected.isAssignableFrom(field.getType()))
                throw new NoSuchFieldException(name);
            field.setAccessible(true);
            return field;
        }

        static Api resolve(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> type = Class.forName("com.android.launcher.pageindicators.OplusPageIndicator", false, loader);
            Class<?> blur = Class.forName(BLUR + "RenderEffectDrawable", false, loader);
            Class<?> transition = Class.forName(BLUR + "IBlurTransition", false, loader);
            Method draw = type.getDeclaredMethod("dispatchDraw", Canvas.class);
            Method plate = type.getDeclaredMethod("s", Canvas.class, int.class);
            Method radius = type.getDeclaredMethod("getBackgroundRadius");
            Method visibility = View.class.getDeclaredMethod("setTransitionVisibility", int.class);
            if (!ViewGroup.class.isAssignableFrom(type) || !transition.isAssignableFrom(blur)
                    || !Drawable.class.isAssignableFrom(blur) || radius.getReturnType() != int.class
                    || Modifier.isStatic(radius.getModifiers())) throw new NoSuchMethodException("Indicator");
            for (Method method : new Method[]{draw, plate, visibility})
                if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers()))
                    throw new NoSuchMethodException(method.getName());
            visibility.setAccessible(true);
            radius.setAccessible(true);
            return new Api(draw, plate, radius, visibility, field(type, "i0", View.class),
                    field(type, "j0", Drawable.class), field(type, "e0", RectF.class),
                    field(type, "H1", float.class), blur);
        }

        View background(View parent) throws IllegalAccessException {
            View view = (View) child.get(parent);
            return view != null && view.getParent() == parent && view.getVisibility() == View.VISIBLE
                    && glass.get(parent) == null && blur.isInstance(view.getBackground()) ? view : null;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        main.removeCallbacks(refresh);
        main.post(refresh);
    };
    private final SharedPreferences settings, dock;
    private final Api api;
    private SearchGlass config = SearchGlass.DEFAULT;
    private DockConfig style;
    private volatile SearchGlassHost host;
    private WeakReference<View> last = new WeakReference<>(null);
    private boolean failed;
    private boolean motionRequested;

    static boolean isWorkspaceIndicator(View view) {
        // OplusFolder also draws an OplusPageIndicator. It must never replace
        // the workspace session or suppress the folder's own page dots.
        if (view.getId() == View.NO_ID) return false;
        try { return "page_indicator".equals(view.getResources().getResourceEntryName(view.getId())); }
        catch (Resources.NotFoundException missing) { return false; }
    }

    private SearchGlassHooks(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        api = Api.resolve(loader);
        settings = module.getRemotePreferences(SearchGlass.GROUP);
        dock = module.getRemotePreferences(DockOption.GROUP);
    }

    public static void install(XposedModule module, ClassLoader loader) {
        if (Build.VERSION.SDK_INT != 37) {
            DiagnosticReporter.report(SEARCH_GLASS, State.UNSUPPORTED);
            return;
        }
        try {
            new SearchGlassHooks(module, loader).install(module);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            DiagnosticReporter.unavailable(SEARCH_GLASS, unavailable);
        }
    }

    private void install(XposedModule module) {
        DiagnosticReporter.report(SEARCH_GLASS, State.READY);
        HookHandle plate = null, draw = null;
        try {
            module.deoptimize(api.dispatch);
            plate = module.hook(api.plate).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                SearchGlassHost current = host;
                if (current != null && current.view == chain.getThisObject()) {
                    try { current.paint((Canvas) chain.getArg(0), (int) chain.getArg(1)); }
                    catch (ReflectiveOperationException | RuntimeException | LinkageError e) { fail(e); }
                }
                return result;
            });
            draw = module.hook(api.dispatch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                View view = (View) chain.getThisObject();
                if (last.get() != view && !isWorkspaceIndicator(view)) return chain.proceed();
                View child = null;
                SearchGlassHost pass = null;
                Canvas canvas = (Canvas) chain.getArg(0);
                try {
                    if (last.get() != view && view.isAttachedToWindow()) {
                        release();
                        last = new WeakReference<>(view);
                        failed = false;
                    }
                    if (config.enabled() && !failed && view.isAttachedToWindow()) {
                        if (host == null) {
                            host = new SearchGlassHost(view, api, config, style, this::release);
                            LauncherBuild build = host.attach();
                            if (!motionRequested) {
                                // Bind once after the first verified host, outside the draw pass.
                                motionRequested = true;
                                main.post(() -> SearchGlassMotion.install(module,
                                        api.dispatch.getDeclaringClass().getClassLoader(), build.search, () -> host));
                            }
                        }
                        pass = host;
                        child = pass.begin(canvas);
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { fail(e); }
                try { return chain.proceed(); }
                finally {
                    try {
                        if (child != null) api.visibility.invoke(child, View.VISIBLE);
                        if (pass != null && pass == host) pass.end(canvas);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        if (child != null) child.setVisibility(View.VISIBLE);
                        fail(e);
                    }
                }
            });
            settings.registerOnSharedPreferenceChangeListener(listener);
            dock.registerOnSharedPreferenceChangeListener(listener);
            DiagnosticReporter.report(SEARCH_GLASS, State.INSTALLED);
            refresh();
        } catch (RuntimeException | LinkageError e) {
            if (draw != null) draw.unhook();
            if (plate != null) plate.unhook();
            settings.unregisterOnSharedPreferenceChangeListener(listener);
            dock.unregisterOnSharedPreferenceChangeListener(listener);
            throw e;
        }
    }

    private void refresh() {
        try {
            SearchGlass next = SearchGlass.read(settings.getAll());
            if (!next.enabled() && !config.enabled()) {
                DiagnosticReporter.report(SEARCH_GLASS, State.NATIVE);
                return;
            }
            release();
            config = next;
            style = new DockConfig(next.enabled() && next.preset() == 0 ? dock.getAll() : Map.of());
            failed = false;
            DiagnosticReporter.report(SEARCH_GLASS, next.enabled() ? State.WAITING : State.NATIVE);
            View view = last.get();
            if (view != null) view.invalidate();
        } catch (RuntimeException | LinkageError e) { fail(e); }
    }

    private void release() {
        SearchGlassHost current = host;
        host = null;
        if (current != null) current.close();
    }

    private void fail(Throwable error) {
        failed = true;
        release();
        DiagnosticReporter.unavailable(SEARCH_GLASS, error);
    }
}
