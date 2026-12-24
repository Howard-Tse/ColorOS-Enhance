package dev.howard.colorosenhance.controlcenter;

import android.util.Log;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/** Shares panel identity between the independent zoom and material settings. */
final class ControlCenterBackground {
    private static final DiagnosticPoint POINT = DiagnosticPoint.CONTROL_CENTER_BACKGROUND;
    private volatile float controls, notification;
    private boolean observed;
    private ShadeBackdrop material;
    private boolean hasPanelProgress;

    boolean supportsGlass() { return hasPanelProgress; }

    void install(ControlCenterModule module, ClassLoader loader, BooleanSupplier enabled, BooleanSupplier styled) {
        var hooks = new ArrayList<HookHandle>();
        try {
            try {
                installPanelProgress(module, loader, styled);
            } catch (ReflectiveOperationException | LinkageError missing) {
                ShadeBackdrop.unavailable(missing);
                installPagerProgress(module, loader, hooks);
            }
            BooleanSupplier suppress = () -> enabled.getAsBoolean() && hasExpandedPanel(controls, notification);
            boolean mirror = installMirrorScale(module, loader, hooks, suppress);
            boolean launcher = installZoomOutput(module, loader, hooks, suppress,
                    "com.android.systemui.shared.recents.ILauncherProxy$Stub$Proxy", "iconPaperZoomOut");
            boolean wallpaper = installZoomOutput(module, loader, hooks, suppress,
                    "com.android.systemui.util.WallpaperController", "setNotificationShadeZoom");
            if (!mirror && !launcher && !wallpaper) throw new NoSuchMethodException("Shade background scale");
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            hooks.forEach(HookHandle::unhook);
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(POINT, unavailable);
            module.log(Log.DEBUG, "ControlCenter", "Shade background zoom interface unavailable", unavailable);
        }
    }

    void resetMaterial() {
        if (material != null) material.reset();
    }

    private void installPanelProgress(ControlCenterModule module, ClassLoader loader, BooleanSupplier styled)
            throws ReflectiveOperationException {
        var shade = NativePanelExpansion.shade(loader);
        module.hook(shade.callback()).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object panelType = chain.getArg(4);
            float fraction = (float) chain.getArg(0);
            boolean qs = panelType == shade.quickSettingsPanel();
            if (Float.isFinite(fraction) && (qs || panelType == shade.notificationPanel())) {
                if (qs) {
                    controls = fraction;
                    ControlCenterGlass.panel(fraction,(boolean)chain.getArg(2));
                }
                else notification = fraction;
                if (material != null) material.panel(qs, fraction, (boolean) chain.getArg(2));
            }
            return chain.proceed();
        });
        hasPanelProgress = true;
        material = ShadeBackdrop.install(module, loader, styled);
    }

    private void installPagerProgress(ControlCenterModule module, ClassLoader loader, ArrayList<HookHandle> hooks)
            throws ReflectiveOperationException {
        String pager = "com.oplus.systemui.separate.OplusPanelViewPagerController";
        Method qs = method(loader, pager, "updateQSExpandFraction", float.class, boolean.class, boolean.class, float.class);
        Method shade = method(loader, pager, "updateNotifyExpandFraction", float.class, boolean.class);
        hooks.add(module.hook(qs).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            float fraction = (float) chain.getArg(0);
            if (Float.isFinite(fraction)) controls = fraction;
            return chain.proceed();
        }));
        hooks.add(module.hook(shade).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            float fraction = (float) chain.getArg(0);
            if (Float.isFinite(fraction)) notification = fraction;
            return chain.proceed();
        }));
    }

    private boolean installMirrorScale(ControlCenterModule module, ClassLoader loader, ArrayList<HookHandle> hooks,
                                       BooleanSupplier suppress) {
        try {
            Class<?> proxy = Class.forName("com.oplusos.systemui.common.blurability.ViewBlurProxy", false, loader);
            Method scale = method(loader, "com.oplusos.systemui.common.util.NotifiAndQsPlatformBlurExKt",
                    "applyPanelMirrorScale", boolean.class, float.class, proxy);
            // Motion blur's scrim calls this helper separately from its blur-radius update.
            String scrim = "com.oplus.systemui.scrim.ScrimViewExImp";
            for (String name : new String[]{"setBlurAndScaleAmount", "setScaleAmount"}) {
                try { module.deoptimize(method(loader, scrim, name, float.class, String.class)); }
                catch (ReflectiveOperationException ignored) { }
            }
            hooks.add(module.hook(scale).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!suppress.getAsBoolean() || !(boolean) chain.getArg(0) || (float) chain.getArg(1) == 0f)
                    return chain.proceed();
                observed();
                return chain.proceed(new Object[]{true, 0f, chain.getArg(2)});
            }));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            module.log(Log.DEBUG, "ControlCenter", "Scrim mirror scale interface unavailable", missing);
            return false;
        }
    }

    private boolean installZoomOutput(ControlCenterModule module, ClassLoader loader, ArrayList<HookHandle> hooks,
                                      BooleanSupplier suppress, String owner, String name) {
        try {
            Method output = method(loader, owner, name, float.class);
            hooks.add(module.hook(output).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!suppress.getAsBoolean() || (float) chain.getArg(0) == 0f) return chain.proceed();
                observed();
                return chain.proceed(new Object[]{0f});
            }));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            module.log(Log.DEBUG, "ControlCenter", owner + "." + name + " unavailable", missing);
            return false;
        }
    }

    private void observed() {
        if (observed) return;
        observed = true;
        DiagnosticReporter.report(POINT, DiagnosticPoint.State.ACTIVE);
    }

    private static Method method(ClassLoader loader, String owner, String name, Class<?>... parameters)
            throws ReflectiveOperationException {
        Method method = Class.forName(owner, false, loader).getDeclaredMethod(name, parameters);
        if (method.getReturnType() != void.class) throw new NoSuchMethodException(owner + "." + name);
        return method;
    }

    static boolean hasExpandedPanel(float controls, float notification) {
        return controls > 0f || notification > 0f;
    }
}
