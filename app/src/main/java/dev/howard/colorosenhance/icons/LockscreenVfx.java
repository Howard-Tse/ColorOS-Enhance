package dev.howard.colorosenhance.icons;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Trace;
import android.view.SurfaceControl;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.util.function.IntConsumer;

/** Observe ColorOS display effects without changing the animator or its transaction. */
final class LockscreenVfx {
    static final long STALE_MS = 100;
    private final Handler main;
    private final IntConsumer applyDetail;
    private final Runnable deliver = this::deliverLatest;
    private final Runnable expire = this::checkExpiry;
    private volatile boolean enabled;
    private volatile int background = LockscreenInk.UNKNOWN;
    private boolean sleeping, posted, watching;
    private long lastUpdate;
    private int latest, applied = 255;

    LockscreenVfx(Handler main, IntConsumer applyDetail) {
        this.main = main;
        this.applyDetail = applyDetail;
    }

    @android.annotation.SuppressLint("PrivateApi") // Optional methods in the SystemUI host.
    void install(XposedModule module, ClassLoader loader) {
        try {
            var type = Class.forName("com.oplus.keyguard.VFXController", false, loader);
            var state = IconReflection.method(type, "getSOAState");
            var update = IconReflection.method(type, "updateVFX", SurfaceControl.class, int.class, float.class,
                    float[].class, float.class, float.class, String.class, String.class, boolean.class);
            if (state.getReturnType() != int.class || update.getReturnType() != void.class)
                throw new NoSuchMethodException();
            module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (enabled && "SOA".equals(chain.getArg(6))) {
                    try {
                        int phase = (int) state.invoke(chain.getThisObject());
                        DiagnosticPoint.ICON_WAKE.observed("SOA_progress");
                        sample(LockscreenInk.loss((int) chain.getArg(1), phase, (float) chain.getArg(2)));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                        DiagnosticReporter.report(DiagnosticPoint.ICON_WAKE, DiagnosticPoint.State.PARTIAL);
                        sample(0);
                    }
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            DiagnosticReporter.report(DiagnosticPoint.ICON_WAKE, DiagnosticPoint.State.UNSUPPORTED);
            return; // No matching VFX means no compensation, even on a valid wake event.
        }
        DiagnosticReporter.report(DiagnosticPoint.ICON_WAKE, DiagnosticPoint.State.INSTALLED);
        try {
            var type = Class.forName("com.oplus.systemui.statusbar.OplusKeyguardStatusBarColorController", false, loader);
            var color = IconReflection.method(type, "onColorBitmapChanged", boolean.class, Bitmap.class);
            module.hook(color).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (enabled) {
                    try { background = LockscreenInk.background((Bitmap) chain.getArg(1)); }
                    catch (RuntimeException | LinkageError unavailable) { background = LockscreenInk.UNKNOWN; }
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Use the bright-wallpaper estimate if the color helper does not exist.
        }
    }

    // Lifecycle calls arrive on the UI thread. Neither doze nor screen-on alone
    // is evidence of dimming and an interrupted wake must not keep its old ink.
    void enable(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (!value) {
            background = LockscreenInk.UNKNOWN;
            reset();
        }
    }

    void screen(boolean sleep) {
        synchronized (this) { sleeping = sleep; }
        if (sleep) reset();
    }

    private void reset() {
        synchronized (this) { latest = 0; }
        apply(255);
        if (watching) main.removeCallbacks(expire);
        watching = false;
    }

    // ColorOS submits transactions on the keyguard animation thread. Collapse
    // pending samples rather than replaying late frames on the main thread.
    synchronized void sample(int loss) {
        if (!enabled || sleeping || loss == 0 && latest == 0) return;
        latest = loss;
        lastUpdate = SystemClock.uptimeMillis();
        if (!posted) posted = main.post(deliver);
    }

    private void deliverLatest() {
        int loss;
        synchronized (this) {
            posted = false;
            loss = SystemClock.uptimeMillis() - lastUpdate < STALE_MS ? latest : 0;
        }
        apply(LockscreenInk.detail(loss, background));
        if (loss != 0 && !watching) watching = main.postDelayed(expire, STALE_MS);
    }

    // Only a failsafe for a missing end event. Time never drives the brightness.
    private void checkExpiry() {
        long remaining;
        synchronized (this) {
            remaining = latest == 0 ? 0 : lastUpdate + STALE_MS - SystemClock.uptimeMillis();
            if (remaining <= 0) latest = 0;
        }
        watching = remaining > 0 && main.postDelayed(expire, remaining);
        if (!watching) apply(255);
    }

    private void apply(int detail) {
        if (applied == detail) return;
        applied = detail;
        if (Trace.isEnabled()) Trace.setCounter("CEWakeDetail", detail);
        applyDetail.accept(detail);
    }
}
