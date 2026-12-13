package dev.howard.colorosenhance.icons;

import android.os.Handler;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.Objects;

/** ColorOS 17 composes stacked_mobile without child ImageViews. Observe its existing model reads. */
final class StackedSignalState {
    private record Dual(int firstId, int firstLevel, int secondId, int secondLevel, int topResource, int bottomResource) { }
    private volatile Dual dual;
    volatile String type;
    volatile int activity;
    private volatile ArrowVisibility arrows;
    private volatile boolean observedArrows;
    private volatile boolean hideActivity;

    // Read a state owned by SystemUI's Compose runtime in the OEM getter. This lets
    // Compose redraw just the arrow when the setting changes, even on an idle link.
    private record ArrowVisibility(Object state, Method read, Method write) {
        static ArrowVisibility create(ClassLoader loader) {
            try {
                String pkg = "androidx.compose.runtime.";
                Class<?> factory = Class.forName(pkg + "SnapshotStateKt", false, loader);
                Class<?> policy = Class.forName(pkg + "SnapshotMutationPolicy", false, loader);
                Object equality = factory.getMethod("structuralEqualityPolicy").invoke(null);
                Object state = factory.getMethod("mutableStateOf", Object.class, policy).invoke(null, false, equality);
                return new ArrowVisibility(state, IconReflection.method(state.getClass(), "getValue"),
                        IconReflection.method(state.getClass(), "setValue", Object.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return null; }
        }
    }
    void hideArrows(boolean hide) {
        hideActivity = hide;
        var visibility = arrows;
        if (visibility == null) return;
        try { visibility.write.invoke(visibility.state, hide); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { arrows = null; }
    }
    boolean handlesArrows() { return observedArrows && arrows != null; }
    void bindArrows(ClassLoader loader) {
        arrows = ArrowVisibility.create(loader);
        observedArrows = false;
    }
    int visibleActivity(int original) {
        var visibility = arrows;
        if (visibility == null) return original;
        try {
            boolean hidden = Boolean.TRUE.equals(visibility.read.invoke(visibility.state));
            observedArrows = true;
            return hidden ? 0 : original;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            arrows = null;
            return original;
        }
    }

    int level(int id, StatusSignals signals) {
        Dual d = dual;
        if (d != null && d.firstId == id && d.firstLevel >= 0) return d.firstLevel;
        if (d != null && d.secondId == id && d.secondLevel >= 0) return d.secondLevel;
        return signals.bars(id);
    }

    StatusSignals.Pair strength(StatusSignals signals) {
        Dual d = dual;
        StatusSignals.Pair pair = d == null ? null : signals.pair(d.firstId, d.firstLevel, d.secondId, d.secondLevel);
        return pair != null ? pair : signals.pair();
    }
    int primary() { Dual d = dual; return d == null ? 0 : d.topResource; }
    int secondary() { Dual d = dual; return d == null ? 0 : d.bottomResource; }

    void install(XposedModule module, ClassLoader loader, Handler handler, Runnable changed) {
        String path = "com.android.systemui.statusbar.pipeline.";
        bindArrows(loader);
        for (String name : new String[]{"StackedMobileIconViewModelImpl", "StackedMobileIconViewModelKairos"})
            observe(module, loader, path + "mobile.ui.viewmodel." + name, "getDualSim", handler, changed);
        for (String prefix : new String[]{"com.oplus.systemui.statusbar.pipeline.", path})
            for (String getter : new String[]{"getNetworkTypeTextInfo", "getActivityIndicatorIconResId"})
                observe(module, loader, prefix + "ui.viewmodel.OplusStackedMobileIconViewModelImpl", getter, handler, changed);
        // Compiled Compose calls can inline the view-model getters. Also read the actual
        // arguments consumed by the OEM layout without changing its composer or state.
        String compose = path + "shared.ui.composable.";
        observeArgument(module, loader, compose + "OplusStackedMobileIconLayoutStrategyKt",
                "NetworkTypeText", 1, "OplusNetworkTypeTextModel", "getNetworkTypeTextInfo", handler, changed);
        observeArgument(module, loader, compose + "OplusStackedMobileIconLayoutStrategy$ComposeDefaultImpls",
                "SignalIcon", 0, "DualSim", "getDualSim", handler, changed);
    }

    private void observeArgument(XposedModule module, ClassLoader loader, String type, String name, int index,
                                 String expected, String getter, Handler handler, Runnable changed) {
        try {
            for (var method : Class.forName(type, false, loader).getDeclaredMethods()) {
                if (!method.getName().startsWith(name) || method.getParameterCount() <= index
                        || !method.getParameterTypes()[index].getSimpleName().equals(expected)) continue;
                module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    try {
                        if (chain.getArg(index) != null && accept(getter, chain.getArg(index)) && !handler.hasCallbacks(changed))
                            handler.post(changed);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
                    return chain.proceed();
                });
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
    }

    private void observe(XposedModule module, ClassLoader loader, String name, String getter, Handler handler, Runnable changed) {
        try {
            var method = Class.forName(name, false, loader).getDeclaredMethod(getter);
            module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    boolean updated = accept(getter, result);
                    if ("getActivityIndicatorIconResId".equals(getter)) {
                        int visible = visibleActivity((int) result);
                        if (updated && !hideActivity && !handler.hasCallbacks(changed)) handler.post(changed);
                        return visible;
                    }
                    if (updated && !handler.hasCallbacks(changed)) handler.post(changed);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Different firmware. */ }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* XML or older pipeline. */ }
    }

    boolean accept(String getter, Object result) throws ReflectiveOperationException {
        switch (getter) {
            case "getDualSim" -> {
                Dual next = null;
                if (result != null) {
                    Object first = IconReflection.call(result, "getPrimary");
                    Object second = IconReflection.call(result, "getSecondary");
                    next = new Dual((int) IconReflection.field(result, "primarySubId"), (int) IconReflection.call(first, "getLevel"),
                            (int) IconReflection.field(result, "secondarySubId"), (int) IconReflection.call(second, "getLevel"),
                            resource(first, true), resource(second, false));
                }
                if (Objects.equals(dual, next)) return false;
                if (next == null) type = null;
                dual = next;
            }
            case "getNetworkTypeTextInfo" -> {
                Object network = result == null ? null : IconReflection.call(result, "getNetworkTypeText");
                String next = displayedType(network);
                if (Objects.equals(next, type)) return false;
                type = next;
            }
            case "getActivityIndicatorIconResId" -> {
                if (activity == (int) result) return false;
                activity = (int) result;
            }
            default -> { return false; }
        }
        return true;
    }

    private static String displayedType(Object network) throws ReflectiveOperationException {
        if (network == null) return null;
        // NR5GPlus has the internal name 5G_PLUS but an empty visible suffix.
        // FiveGPlus displays '+', and FiveGA displays 'A'.
        try {
            Object prefix = IconReflection.call(network, "getPrefix");
            Object suffix = IconReflection.call(network, "getSuffix");
            if (prefix instanceof String first && suffix instanceof String last)
                return StatusSignals.label(first + last);
        } catch (NoSuchMethodException olderModel) { /* Older firmware only exposes the name. */ }
        String name = (String) IconReflection.call(network, "getName");
        // Preserve the distinction between the internal NR/LTE aliases and
        // actual FiveGPlus ("5G+") and FiveGE ("5GE") on name-only models.
        if ("5G_PLUS".equals(name) || "5Ge".equals(name)) return "5G";
        return StatusSignals.label(name);
    }

    private static int resource(Object model, boolean primary) {
        try {
            return (int) IconReflection.method(model.getClass(), "toStackedSignalDrawableState", boolean.class)
                    .invoke(model, primary);
        } catch (ReflectiveOperationException | RuntimeException ignored) { return 0; }
    }
}
