package dev.howard.colorosenhance.controlcenter;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

/** The host process, first package and crash guard are checked by ControlCenterModule. */
final class SystemUiTheme {
    private static final DiagnosticPoint POINT = DiagnosticPoint.SYSTEM_UI_THEME;

    private SystemUiTheme() { }

    static void install(XposedInterface module, ClassLoader loader, boolean enabled) {
        if (!enabled) {
            DiagnosticReporter.report(POINT, State.NATIVE);
            return;
        }
        try {
            Class<?> base = loader.loadClass("android.content.res.OplusBaseFile");
            Class<?> resources = loader.loadClass("android.content.res.IResourcesImplExt");
            Class<?> theme = loader.loadClass("android.content.res.OplusThemeResources");
            Method reject = base.getDeclaredMethod("rejectTheme", resources, String.class);
            Method update = theme.getDeclaredMethod("checkUpdate");
            if (!Modifier.isStatic(reject.getModifiers()) || reject.getReturnType() != boolean.class
                    || Modifier.isStatic(update.getModifiers()) || update.getReturnType() != boolean.class) {
                throw new NoSuchMethodException("Unexpected theme resource contract");
            }

            // The small static predicate can be inlined into its sole caller in the boot image.
            boolean deoptimized = module.deoptimize(update);
            AtomicBoolean observed = new AtomicBoolean();
            module.hook(reject).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (!Boolean.TRUE.equals(result) || !DiagnosticPoint.Scope.UI.packageName.equals(chain.getArg(1))) {
                    return result;
                }
                if (observed.compareAndSet(false, true)) {
                    detail(State.ACTIVE, "SystemUI rejectTheme: first rejection overridden");
                }
                return false;
            });
            DiagnosticReporter.report(POINT, State.INSTALLED);
            detail(State.INSTALLED, "SystemUI rejectTheme: installed, caller deoptimized=" + deoptimized);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            DiagnosticReporter.report(POINT, State.UNSUPPORTED);
            detail(State.UNSUPPORTED, "SystemUI rejectTheme: unavailable " + unavailable.getClass().getSimpleName());
            return;
        }
        BatteryTheme.install(module, loader);
        DeviceCardTheme.install(module, loader);
    }

    static Method method(Class<?> type, String name, boolean isStatic, Class<?> returns, Class<?>... parameters)
            throws NoSuchMethodException {
        Method method = type.getDeclaredMethod(name, parameters);
        if (Modifier.isStatic(method.getModifiers()) != isStatic || method.getReturnType() != returns
                || Modifier.isAbstract(method.getModifiers())) throw new NoSuchMethodException(name);
        method.setAccessible(true);
        return method;
    }

    static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) || field.getType() != type) throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }

    static void detail(State state, String message) {
        if (state == State.ACTIVE) POINT.observed();
        DiagnosticReporter.detail(POINT, state, message);
    }
}
