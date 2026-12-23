package dev.howard.colorosenhance.dock;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Map;
import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.*;

/** The workspace is discovered through the launcher's own draw, never via a framework-wide hook. */
public final class DesktopGlassHooks {
    static final String BASE = "com.android.launcher3.";
    private static final EnumSet<DiagnosticPoint> OPTIONS = EnumSet.of(ICON_RIM, FOLDER_ICON_RIM, WIDGET_RIM,
            FOLDER_GLASS, OPEN_FOLDER_GLASS, SUGGEST_GLASS);
    final Class<?> bubble, workspace, container;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final Runnable refresh = this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, k) -> {
        if (k == null || OPTIONS.stream().anyMatch(point -> point.key.equals(k))) {
            main.removeCallbacks(refresh);
            main.post(refresh);
        }
    };
    private final EnumSet<DiagnosticPoint> supported = EnumSet.copyOf(OPTIONS);
    private EnumSet<DiagnosticPoint> enabled = EnumSet.noneOf(DiagnosticPoint.class);
    private WeakReference<ViewGroup> last = new WeakReference<>(null);
    private DesktopGlassHost host;
    private FolderPreviewGlass previews;
    private DesktopCards cards;

    static EnumSet<DiagnosticPoint> read(Map<String, ?> values) {
        var result = EnumSet.noneOf(DiagnosticPoint.class);
        for (var point : OPTIONS) if (Boolean.TRUE.equals(values.get(point.key))) result.add(point);
        return result;
    }

    DesktopGlassHooks(SharedPreferences prefs, Class<?> bubble, Class<?> workspace, Class<?> container) {
        this.prefs = prefs;
        this.bubble = bubble;
        this.workspace = workspace;
        this.container = container;
    }

    public static void install(XposedModule module, ClassLoader loader) {
        if (Build.VERSION.SDK_INT != 37) {
            OPTIONS.forEach(p -> DiagnosticReporter.report(p, State.UNSUPPORTED));
            return;
        }
        try {
            new DesktopGlassHooks(module.getRemotePreferences(SearchGlass.GROUP),
                    Class.forName(BASE + "OplusBubbleTextView", false, loader),
                    Class.forName(BASE + "Workspace", false, loader),
                    Class.forName(BASE + "ShortcutAndWidgetContainer", false, loader)).bind(module, loader);
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            OPTIONS.forEach(p -> DiagnosticReporter.unavailable(p, e));
        }
    }

    private void bind(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        var draw = bubble.getDeclaredMethod("onDraw", Canvas.class);
        if (draw.getReturnType() != void.class || !View.class.isAssignableFrom(bubble)
                || !ViewGroup.class.isAssignableFrom(workspace)) throw new NoSuchMethodException();
        OPTIONS.forEach(p -> DiagnosticReporter.report(p, State.READY));
        module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (Looper.myLooper() == Looper.getMainLooper()) {
                try { discover((View) chain.getThisObject()); }
                catch (RuntimeException | LinkageError e) { stop(e); }
            }
            return result;
        });
        try {
            previews = new FolderPreviewGlass(loader);
            module.hook(previews.draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (host != null && enabled.contains(FOLDER_GLASS) && Looper.myLooper() == Looper.getMainLooper()) {
                    try {
                        if (previews.draw((ImageView) chain.getThisObject(), (Canvas) chain.getArg(0), host)) return null;
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        disable(FOLDER_GLASS, e);
                        previews.clear();
                    }
                }
                return chain.proceed();
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { disable(FOLDER_GLASS, e); }
        try {
            FolderIconRims rims = new FolderIconRims(loader);
            module.deoptimize(rims.caller);
            module.hook(rims.draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (Looper.myLooper() == Looper.getMainLooper() && host != null && on(FOLDER_ICON_RIM)) {
                    try {
                        host.drawFolderIcons(rims, chain.getThisObject(), (Canvas) chain.getArg(0),
                                (ArrayList<?>) chain.getArg(2), (Boolean) chain.getArg(3));
                    } catch (IllegalAccessException | RuntimeException | LinkageError error) {
                        disable(FOLDER_ICON_RIM, error);
                        host.disableFolderIcons();
                    }
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { disable(FOLDER_ICON_RIM, e); }
        try {
            DesktopCards api = new DesktopCards(loader);
            module.deoptimize(api.dispatch);
            module.hook(api.dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (host != null && cards != null && Looper.myLooper() == Looper.getMainLooper()) {
                    try { cards.draw((ViewGroup) chain.getThisObject(), (Canvas) chain.getArg(0)); }
                    catch (RuntimeException | LinkageError error) { disableCards(error); }
                }
                return result;
            });
            cards = api;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { disableCards(e); }
        bindFolderPages(module,loader);
        prefs.registerOnSharedPreferenceChangeListener(listener);
        supported.forEach(p -> DiagnosticReporter.report(p, State.INSTALLED));
        refresh();
    }

    private void bindFolderPages(XposedModule module, ClassLoader loader) {
        try {
            Class<?> pages = Class.forName(BASE+"folder.FolderPagedView",false,loader);
            var draw = pages.getDeclaredMethod("dispatchDraw", Canvas.class);
            if (!ViewGroup.class.isAssignableFrom(pages) || draw.getReturnType()!=void.class ||
                    java.lang.reflect.Modifier.isStatic(draw.getModifiers())) return;
            module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (Looper.myLooper()!=Looper.getMainLooper() || host==null || !on(OPEN_FOLDER_GLASS))
                    return chain.proceed();
                Canvas canvas = (Canvas)chain.getArg(0);
                ViewGroup pager = (ViewGroup)chain.getThisObject();
                FolderPanel panel = canvas.isHardwareAccelerated() ? host.movingPanel(pager) : null;
                if (panel==null) return chain.proceed();
                int x=pager.getScrollX(), y=pager.getScrollY(), save;
                try { save=panel.beginPages(canvas,x,y); }
                catch (RuntimeException | LinkageError error) {
                    DiagnosticReporter.report(OPEN_FOLDER_GLASS,State.PARTIAL);
                    return chain.proceed();
                }
                try {
                    Object result=chain.proceed();
                    try { panel.fadePages(canvas,x,y); }
                    catch (RuntimeException | LinkageError error) {
                        DiagnosticReporter.report(OPEN_FOLDER_GLASS,State.PARTIAL);
                    }
                    return result;
                } finally { canvas.restoreToCount(save); }
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // An unrecognised pager keeps its own clipping and page animation.
        }
    }

    private void discover(View icon) {
        if (icon.getClass() != bubble || !container.isInstance(icon.getParent()) || !icon.isAttachedToWindow()) return;
        ViewGroup previous = last.get();
        if (previous != null && previous.getRootView() == icon.getRootView() && previous.isAttachedToWindow()) return;
        for (var p = icon.getParent(); p != null; p = p.getParent()) {
            if (workspace.isInstance(p)) {
                last = new WeakReference<>((ViewGroup) p);
                main.removeCallbacks(refresh);
                main.post(refresh);
                return;
            }
        }
    }

    boolean on(DiagnosticPoint p) { return enabled.contains(p); }
    void disableCards(Throwable error) {
        disable(WIDGET_RIM, error);
        disable(SUGGEST_GLASS, error);
        if (cards != null) cards.clear();
        cards = null;
    }
    void disable(DiagnosticPoint p, Throwable error) {
        enabled.remove(p);
        supported.remove(p);
        DiagnosticReporter.unavailable(p, error);
    }

    private void refresh() {
        try {
            release();
            enabled = read(prefs.getAll());
            enabled.retainAll(supported);
            supported.forEach(p -> DiagnosticReporter.report(p, on(p) ? State.WAITING : State.NATIVE));
            ViewGroup ws = last.get();
            if (enabled.isEmpty() || ws == null || !ws.isAttachedToWindow()) return;
            host = new DesktopGlassHost(this, ws, previews, cards);
            host.attach();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { stop(e); }
    }

    void stop(Throwable error) {
        if (error != null) enabled.forEach(p -> DiagnosticReporter.unavailable(p, error));
        enabled.clear();
        release();
    }

    private void release() {
        DesktopGlassHost old = host;
        host = null;
        if (old != null) old.close();
    }
}
