package dev.howard.colorosenhance.controlcenter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import static dev.howard.colorosenhance.controlcenter.SystemUiTheme.method;

/** ColorOS device cards are hosted in SystemUI. Keep the SDK's own theme and edit-mode checks. */
final class DeviceCardTheme {
    private static final String SDK = "com.oplus.deviceplugin.sdk.";
    private static final String BATTERY = SDK + "ui.view.battery.";
    private static final String PROGRESS = SDK + "ui.view.progressbar.";
    private static final String CHARGING = "status_qs_device_charging_image_color";
    private final XposedInterface module;
    private final ClassLoader loader;
    private final Method applied, color;
    private final ThreadLocal<Context> drawing = new ThreadLocal<>();

    private DeviceCardTheme(XposedInterface module, ClassLoader loader) throws ReflectiveOperationException {
        this.module = module;
        this.loader = loader;
        Class<?> platform = loader.loadClass(SDK + "utils.PlatformUtils");
        applied = method(platform, "isGlobalThemeApplied", true, boolean.class, Resources.class);
        color = method(platform, "getSystemUIColor", true, Integer.class, String.class, float.class);
    }

    static void install(XposedInterface module, ClassLoader loader) {
        DeviceCardTheme cards;
        try {
            cards = new DeviceCardTheme(module, loader);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            unavailable("platform", unavailable);
            return;
        }
        cards.attempt("headset and charging", cards::installDrawing);
        cards.attempt("device icon", cards::installIcon);
        cards.attempt("ring", cards::installRing);
        cards.attempt("single headset", cards::installHeadset);
    }

    private interface Install { void run() throws ReflectiveOperationException; }

    private void attempt(String part, Install install) {
        try {
            install.run();
            SystemUiTheme.detail(State.INSTALLED, "Device card theme: installed " + part);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            unavailable(part, error);
        }
    }

    private static void unavailable(String part, Throwable error) {
        SystemUiTheme.detail(State.UNSUPPORTED, "Device card theme: unavailable " + part + " " + error.getClass().getSimpleName());
    }

    private boolean themed(Context context) throws ReflectiveOperationException {
        return (boolean) applied.invoke(null, context.getResources());
    }

    private void installDrawing() throws ReflectiveOperationException {
        Method dark = method(applied.getDeclaringClass(), "isDarkMode", true, boolean.class, Context.class);
        AtomicBoolean observed = new AtomicBoolean();
        module.hook(dark).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object original = chain.proceed();
            Context current = drawing.get();
            if (current == null || current != chain.getArg(0) || !Boolean.TRUE.equals(original)
                    || !themed(current)) return original;
            observed(observed, "headset or charging");
            return false;
        });
        for (String name : new String[]{"LeftHeadsetView", "RightHeadsetView"}) {
            attempt(name, () -> scope(method(view(BATTERY + name), "onDraw", false, void.class, Canvas.class)));
        }
        attempt("lightning", () -> {
            Class<?> bolt = view(BATTERY + "CustomLightningView");
            Method refresh = method(bolt, "a", false, void.class);
            Constructor<?> init = bolt.getDeclaredConstructor(Context.class, AttributeSet.class, int.class);
            scope(init);
            scope(refresh);
        });
        attempt("horizontal progress", () -> {
            Class<?> bar = view(PROGRESS + "E");
            SystemUiTheme.field(bar, "b", view(BATTERY + "LeftHeadsetView"));
            SystemUiTheme.field(bar, "c", view(BATTERY + "RightHeadsetView"));
            Method refresh = method(bar, "a$2", false, void.class);
            module.deoptimize(method(bar, "a", false, void.class, loader.loadClass(SDK + "entity.BatteryInfo")));
            scope(refresh);
        });
    }

    // Other users of PlatformUtils (including the unblurred remote icon path) must see real night mode.
    private void scope(Executable caller) {
        module.deoptimize(caller);
        module.hook(caller).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Context previous = drawing.get();
            Context context = caller instanceof Constructor<?> ? (Context) chain.getArg(0)
                    : ((View) chain.getThisObject()).getContext();
            drawing.set(context);
            try {
                return chain.proceed();
            } finally {
                if (previous == null) drawing.remove();
                else drawing.set(previous);
            }
        });
    }

    private void installIcon() throws ReflectiveOperationException {
        Class<?> circle = view(PROGRESS + "BatteryCircularProgressLayout");
        Method night = method(circle, "c", false, boolean.class);
        Method normal = method(circle, "a", false, void.class, int.class, int.class);
        Method animated = method(circle, "b", false, void.class, int.class, int.class);
        method(circle, "setDeviceIconWithAnimation", false, void.class, int.class);
        module.deoptimize(normal);
        module.deoptimize(animated);
        AtomicBoolean observed = new AtomicBoolean();
        module.hook(night).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object original = chain.proceed();
            if (!Boolean.TRUE.equals(original) || !themed(((View) chain.getThisObject()).getContext())) return original;
            observed(observed, "device icon");
            return false;
        });
    }

    // These views read Configuration.uiMode directly and clear the colors after the themed branch.
    private void installRing() throws ReflectiveOperationException {
        Class<?> circle = view(PROGRESS + "BatteryCircularProgressLayout");
        Class<?> bar = view(PROGRESS + "BatteryCircularProgressBar");
        Method setColor = method(bar, "setProgressBarColor", false, void.class, int.class);
        after(method(circle, "onConfigurationChanged", false, void.class, Configuration.class), "ring", root -> {
            View progress = child(root, "battery_progress");
            if (!bar.isInstance(progress)) return false;
            Integer tint = tint(CHARGING);
            if (tint == null) return false;
            setColor.invoke(progress, tint);
            progress.invalidate();
            return true;
        });
    }

    private void installHeadset() throws ReflectiveOperationException {
        Class<?> single = view(BATTERY + "SingleHeadSetBatteryView");
        Method config = method(single, "onConfigurationChanged", false, void.class, Configuration.class);
        Method bind = method(single, "a", false, void.class, loader.loadClass(SDK + "entity.BatteryInfo"), int.class);
        after(config, "headset configuration", root -> restoreHeadset(root, true));
        after(bind, "headset battery", root -> root.getVisibility() == View.VISIBLE && restoreHeadset(root, false));
    }

    private boolean restoreHeadset(View root, boolean configuration) throws ReflectiveOperationException {
        Integer active = tint("status_bar_qs_tile_icon_color_active");
        if (active == null || !(child(root, "charging") instanceof ImageView charge)) return false;
        if (configuration) {
            if (!(child(root, "icon") instanceof ImageView icon)
                    || !(child(root, "progress_text") instanceof TextView label)) return false;
            Integer text = tint("status_bar_qs_highlight_tile_label_color_active");
            if (text != null) label.setTextColor(text);
            icon.setColorFilter(active, PorterDuff.Mode.SRC_IN);
        }
        charge.setColorFilter(active, PorterDuff.Mode.SRC_IN);
        return true;
    }

    private interface Restore { boolean apply(View root) throws ReflectiveOperationException; }

    private void after(Method method, String part, Restore restore) {
        AtomicBoolean observed = new AtomicBoolean();
        module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object original = chain.proceed();
            View root = (View) chain.getThisObject();
            if (root.getResources().getConfiguration().isNightModeActive() && themed(root.getContext())
                    && restore.apply(root)) observed(observed, part);
            return original;
        });
    }

    private static void observed(AtomicBoolean flag, String part) {
        if (flag.compareAndSet(false, true)) SystemUiTheme.detail(State.ACTIVE, "Device card theme: restored " + part);
    }

    private Class<? extends View> view(String name) throws ClassNotFoundException {
        return loader.loadClass(name).asSubclass(View.class);
    }

    private Integer tint(String resource) throws ReflectiveOperationException {
        return (Integer) color.invoke(null, resource, 1f);
    }

    @SuppressLint("DiscouragedApi") // The IDs are owned by the installed SystemUI build.
    private static View child(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }
}
