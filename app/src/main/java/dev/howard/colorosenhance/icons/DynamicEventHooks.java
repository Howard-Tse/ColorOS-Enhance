package dev.howard.colorosenhance.icons;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;
import io.github.libxposed.api.XposedModule;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import static dev.howard.colorosenhance.icons.IconReflection.*;
import static io.github.libxposed.api.XposedInterface.ExceptionMode.PROTECTIVE;

/** Optional ColorOS pipeline. No interception of the provider or writes to its event flow. */
final class DynamicEventHooks {
    private static final String BASE = "com.oplus.systemui.statusbar.phone.dynamic.";
    private DynamicEventHooks() {}

    static void install(XposedModule module, ClassLoader loader, Supplier<StatusIconConfig> prefs,
                        BiConsumer<View,String> onBound) {
        try {
            Class<?> repository = Class.forName(BASE + "pipeline.data.dynamicevent.DynamicEventRepository", false, loader);
            var create = method(repository,"access$createDynamicEvent",repository,String.class,int.class,Bundle.class);
            module.hook(create).setExceptionMode(PROTECTIVE).intercept(chain -> {
                Object event = chain.proceed();
                if (event != null && read(event,"getDrawable") instanceof Drawable drawable
                        && chain.getArg(3) instanceof Bundle extras) {
                    String kind = DynamicStatusEvents.identify((String)chain.getArg(1),
                            (int)chain.getArg(2),extras.getString("slot"));
                    DynamicStatusEvents.remember(drawable, kind);
                    if (DynamicStatusEvents.VOICE.equals(kind)) DiagnosticPoint.ICON_EVENT.observed();
                }
                return event;
            });
            DiagnosticReporter.report(DiagnosticPoint.ICON_EVENT, DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            DiagnosticReporter.report(DiagnosticPoint.ICON_EVENT, DiagnosticPoint.State.UNSUPPORTED);
            // Older versions may expose only the common dynamic_info slot.
        }
        try {
            Class<?> icon = Class.forName(BASE + "DynamicIcon",false,loader);
            Class<?> view = Class.forName(BASE + "icon.OplusStatusBarIconView",false,loader);
            module.hook(method(view,"applyDynamicIcon",icon,boolean.class)).setExceptionMode(PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof View host && read(host,"getSlot") instanceof String slot
                        && StatusIconConfig.validSlot(slot)) {
                    String key = DynamicStatusEvents.bind(host, slot, DynamicStatusEvents.resolve(chain.getArg(0)));
                    onBound.accept(host, key);
                    DiagnosticPoint.ICON_EVENT_BIND.observed(DynamicStatusEvents.VOICE.equals(key) ? "voice" : "generic");
                }
                return result;
            });
            DiagnosticReporter.report(DiagnosticPoint.ICON_EVENT_BIND, DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            DiagnosticReporter.report(DiagnosticPoint.ICON_EVENT_BIND, DiagnosticPoint.State.UNSUPPORTED);
            // No view adapter on this version. Normal IconManager registration remains active.
        }
        try {
            Class<?> controller = Class.forName(BASE + "DynamicIconAnimationController",false,loader);
            Class<?> tip = Class.forName(BASE + "pipeline.ui.model.TipModel",false,loader);
            var show = method(controller,"show",tip,boolean.class);
            var hide = method(controller,"hide",boolean.class);
            Set<Object> skipped = Collections.newSetFromMap(new WeakHashMap<>());
            // Hiding an unshown tip with animation would fade the entire normal icon row from zero.
            module.hook(hide).setExceptionMode(PROTECTIVE).intercept(chain ->
                    skipped.remove(chain.getThisObject()) ? chain.proceed(new Object[]{false}) : chain.proceed());
            module.hook(show).setExceptionMode(PROTECTIVE).intercept(chain -> {
                Object model = chain.getArg(0), owner = chain.getThisObject();
                if (read(model,"getSlot") instanceof String slot
                        && DynamicStatusEvents.suppressTip(prefs.get(), slot, DynamicStatusEvents.resolve(model))) {
                    hide.invoke(owner,false);
                    skipped.add(owner);
                    DiagnosticPoint.ICON_EVENT_TIP.observed();
                    return null;
                }
                skipped.remove(owner);
                return chain.proceed();
            });
            DiagnosticReporter.report(DiagnosticPoint.ICON_EVENT_TIP, DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            DiagnosticReporter.report(DiagnosticPoint.ICON_EVENT_TIP, DiagnosticPoint.State.NATIVE);
            // Some ROMs do not use a transient text controller.
        }
    }
}
