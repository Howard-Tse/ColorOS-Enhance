package dev.howard.colorosenhance.navigation;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import dev.howard.colorosenhance.BuildConfig;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Optional observations of the existing side window. Never requests a draw or a capture. */
final class BackGestureDiagnostics {
    static final boolean ENABLED = BuildConfig.SIDE_BACK_DIAGNOSTICS;
    private static final DiagnosticPoint POINT = DiagnosticPoint.NAVIGATION_BACK_MATERIAL;
    private static final String PREFIX = "sideBack module=" + BuildConfig.VERSION_NAME + " ";
    private static final long SAMPLE_MS = 32;
    private static long nextDrawReport, nextSkipReport;
    private static BackGestureAppearance lastDraw;
    private static String lastSkip;

    static void event(State state, String detail) {
        try {
            DiagnosticReporter.detail(POINT, state, PREFIX + detail);
        } catch (RuntimeException | LinkageError ignored) { }
    }

    static void error(String stage, Throwable cause) {
        event(State.PARTIAL, "error=" + stage);
        try {
            DiagnosticReporter.failure(POINT, cause);
        } catch (RuntimeException | LinkageError ignored) { }
    }

    static void draw(BackGestureAppearance options, boolean renderer) {
        long now = SystemClock.uptimeMillis();
        if (now < nextDrawReport && lastDraw == options) return;
        lastDraw = options;
        nextDrawReport = now + 15_000;
        event(State.INSTALLED, "onDraw renderer=" + renderer + " " + options.diagnosticSummary());
    }

    static void skipped(int mode, String reason) {
        if (mode != BackGestureAppearance.SYSTEM && mode != BackGestureAppearance.BLUR) return;
        long now = SystemClock.uptimeMillis();
        if (now < nextSkipReport && reason.equals(lastSkip)) return;
        lastSkip = reason;
        nextSkipReport = now + 5_000;
        event(State.WAITING, "mode=" + mode + " skip=" + reason);
    }

    // The QS checks are contextual evidence only. Never feed them back into the gesture.
    static String capabilities(ClassLoader loader, Context context) {
        Boolean disabled = flag(loader, "com.oplus.systemui.plugins.qs.util.QSColorUtil", "isGaussBlurDisabled");
        Boolean low = flag(loader, "com.oplusos.systemui.common.util.ScrimUtil", "isLowGaussianLevel", context, false);
        Boolean mix = disabled == null ? null : flag(loader, "com.oplus.systemui.qs.base.widget.QsViewBackgroundKt",
                "isMixColorSupport", context, disabled);
        return "qsDisabled=" + value(disabled) + " lowGaussian=" + value(low) + " qsMix=" + value(mix);
    }

    private static Boolean flag(ClassLoader loader, String owner, String name, Object... args) {
        try {
            Class<?> type = Class.forName(owner, false, loader);
            Method query = args.length == 0 ? type.getMethod(name) : type.getMethod(name, Context.class, boolean.class);
            if (query.getReturnType() == boolean.class && java.lang.reflect.Modifier.isStatic(query.getModifiers()))
                return (Boolean) query.invoke(null, args);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        return null;
    }

    private static String value(Boolean flag) {
        return flag == null ? "?" : flag.toString();
    }

    private final long started = SystemClock.uptimeMillis();
    private long nextSample;
    private int draws, samples;
    private long registeredMs = -1, pendingMs = -1, imageMs = -1, shaderPaintMs = -1;
    private boolean readFailed;
    private volatile boolean position, translated;
    private final BackGestureAppearance options;
    private final int radius;
    private final boolean scoped;
    private Readback readback;

    BackGestureDiagnostics(BackGestureAppearance options, int radius, boolean scoped) {
        this.options = options;
        this.radius = radius;
        this.scoped = scoped;
    }

    void position(boolean corrected) {
        position = true;
        if (corrected) translated = true;
    }

    void submitted(Drawable drawable) {
        draws++;
        long now = SystemClock.uptimeMillis();
        if (now < nextSample || shaderPaintMs >= 0) return;
        nextSample = now + SAMPLE_MS;
        sample(drawable, now);
    }

    private void sample(Drawable drawable, long now) {
        if (readFailed) return;
        try {
            if (readback == null) readback = new Readback(drawable.getClass());
            long elapsed = now - started;
            // The render thread promotes pending images while holding this same lock.
            synchronized (readback.lock.invoke(drawable)) {
                if (registeredMs < 0 && readback.registered.getBoolean(drawable)) registeredMs = elapsed;
                if (pendingMs < 0 && readback.valid(readback.pending.invoke(drawable))) pendingMs = elapsed;
                if (readback.valid(readback.drawing.invoke(drawable))) {
                    if (imageMs < 0) imageMs = elapsed;
                    if (shaderPaintMs < 0 && ((Paint) readback.paint.invoke(drawable)).getShader() != null)
                        shaderPaintMs = elapsed;
                }
                samples++;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            readFailed = true;
            error("readback", unavailable);
        }
    }

    void finish(View view, Drawable drawable) {
        long now = SystemClock.uptimeMillis();
        if (draws > 0) sample(drawable, now);
        String side = "?";
        try {
            side = switch (view.getClass().getField("position").getInt(view)) {
                case 0 -> "left";
                case 1 -> "right";
                default -> "?";
            };
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        event(state(), "end side=" + side + " " + summary(now) + " "
                + capabilities(drawable.getClass().getClassLoader(), view.getContext()));
    }

    State state() {
        if (readFailed) return State.PARTIAL;
        if (shaderPaintMs >= 0) return State.ACTIVE;
        if (imageMs < 0) return State.WAITING;
        return options.mode() == BackGestureAppearance.SYSTEM ? State.PARTIAL : State.ACTIVE;
    }

    String summary(long now) {
        return options.diagnosticSummary() + " radiusPx=" + radius + " scoped=" + scoped
                + " durationMs=" + (now - started) + " draws=" + draws + " position=" + position
                + " translated=" + translated + " samples=" + samples + " readFailed=" + readFailed
                + " registeredMs=" + registeredMs + " pendingMs=" + pendingMs + " imageMs=" + imageMs
                + " shaderPaintMs=" + shaderPaintMs;
    }

    private static final class Readback {
        final Method lock, pending, drawing, released, paint;
        final Field registered;

        Readback(Class<?> type) throws ReflectiveOperationException {
            lock = type.getMethod("getDataLock");
            registered = type.getField("isRegistered");
            pending = type.getMethod("getPendingImageInfo");
            drawing = type.getMethod("getDrawingImageInfo");
            released = drawing.getReturnType().getMethod("isRelease");
            paint = type.getMethod("getDrawableShaderPaint");
        }

        boolean valid(Object info) throws ReflectiveOperationException {
            return info != null && !(boolean) released.invoke(info);
        }
    }
}
