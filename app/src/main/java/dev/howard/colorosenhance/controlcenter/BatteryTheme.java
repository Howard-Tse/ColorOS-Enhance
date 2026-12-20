package dev.howard.colorosenhance.controlcenter;

import android.content.res.Configuration;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

/** Restore the current theme revision. SystemUI still decides which pictures fit the battery style. */
final class BatteryTheme {
    private static final String PIPELINE = "com.oplus.systemui.statusbar.pipeline.battery.";
    private BatteryTheme() { }

    static void install(XposedInterface module, ClassLoader loader) {
        try {
            Class<?> owner = loader.loadClass(PIPELINE + "ui.viewmodel.LocationBasedBatteryViewModel");
            Method id = SystemUiTheme.method(owner, "getThemeId$default", true, int.class, owner);
            boolean split;
            try {
                owner.getDeclaredField("locationThemeStyle");
                split = true;
            } catch (NoSuchFieldException legacy) {
                split = false;
            }
            Class<?> model = loader.loadClass(PIPELINE + "data.model." + (split ? "BatteryThemeModel" : "BatteryStyleModel"));
            Field style = SystemUiTheme.field(owner, split ? "locationThemeStyle" : "batteryStyle", model);
            Field thirdParty = SystemUiTheme.field(model, "isThirdTheme", boolean.class);
            Method mode = SystemUiTheme.method(model, "getUiMode", false, int.class);
            Method revision = SystemUiTheme.method(model, "getThemeChanged", false, int.class);
            AtomicBoolean observed = new AtomicBoolean();
            for (Method caller : owner.getDeclaredMethods()) {
                if (isCaller(caller, owner)) module.deoptimize(caller);
            }
            module.hook(id).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object nativeId = chain.proceed();
                if (!Integer.valueOf(0).equals(nativeId) || chain.getArg(0) == null) return nativeId;
                Object current = style.get(chain.getArg(0));
                if (current == null || !thirdParty.getBoolean(current)
                        || ((int) mode.invoke(current) & Configuration.UI_MODE_NIGHT_MASK)
                        != Configuration.UI_MODE_NIGHT_YES) return nativeId;
                int value = (int) revision.invoke(current);
                if (value <= 0) return nativeId;
                if (observed.compareAndSet(false, true)) detail(State.ACTIVE, "restored third-party revision");
                return value;
            });
            detail(State.INSTALLED, "installed " + model.getSimpleName());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            detail(State.UNSUPPORTED, "unavailable " + error.getClass().getSimpleName());
        }
    }

    private static boolean isCaller(Method method, Class<?> owner) {
        if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != Object.class
                || method.getParameterCount() != 2 || method.getParameterTypes()[0] != owner) return false;
        String continuation = method.getParameterTypes()[1].getName();
        return switch (method.getName()) {
            case "updateIconStyle$default" -> continuation.equals("kotlin.coroutines.Continuation");
            case "updateBatteryChargingIcon$default", "updateWirelessChargingReverseIcon$default" ->
                    continuation.equals("kotlin.coroutines.jvm.internal.ContinuationImpl");
            default -> false;
        };
    }

    private static void detail(State state, String message) {
        SystemUiTheme.detail(state, "SystemUI battery theme: " + message);
    }
}
