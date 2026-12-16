package dev.howard.colorosenhance.icons;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Locale;
import java.util.WeakHashMap;

/** ColorOS passes one shared info object to the two panels, the lock screen and data usage. */
final class CarrierNames {
    private record Last(Method method, Object info, boolean lock) {}
    private final WeakHashMap<Object, Last> callbacks = new WeakHashMap<>();
    private MobileDisplay options = MobileDisplay.DEFAULT;

    void install(XposedModule module, ClassLoader loader, boolean lock) throws ReflectiveOperationException {
        String pkg = "com.oplus.systemui.";
        Class<?> info = Class.forName(pkg + "qs.OplusQSCarrierTextController$OplusCarrierTextCallbackInfo", false, loader);
        Class<?> target;
        Method update;
        if (lock) {
            target = Class.forName(pkg + "statusbar.widget.OplusStatCarrierTextController", false, loader);
            update = IconReflection.method(target, "updateCarrierInfo", info);
        } else {
            update = panelCallback(loader, pkg + "qs.widget.OplusSecondCarrierText", info);
            target = update.getDeclaringClass();
        }
        Constructor<?> copy = info.getDeclaredConstructor(String.class, CharSequence.class, boolean.class, boolean.class);
        copy.setAccessible(true);
        module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object raw = chain.getArg(0);
            if (raw == null) return chain.proceed();
            callbacks.put(chain.getThisObject(), new Last(update, raw, lock));
            String label = lock ? options.lock() : options.panel();
            Object shown = label.isEmpty() ? raw : substitute(copy, raw, label, options.keepPrompts());
            if (shown != raw) (lock ? dev.howard.colorosenhance.diagnostics.DiagnosticPoint.ICON_LOCK_NAME
                    : dev.howard.colorosenhance.diagnostics.DiagnosticPoint.ICON_PANEL_NAME).observed();
            return shown == raw ? chain.proceed() : chain.proceed(new Object[]{shown});
        });
        Method visible = IconReflection.optional(target, "setVisible", boolean.class);
        if (visible != null) module.hook(visible).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (Boolean.FALSE.equals(chain.getArg(0))) callbacks.remove(chain.getThisObject());
            return chain.proceed();
        });
    }

    static Method panelCallback(ClassLoader loader, String panel, Class<?> info) throws NoSuchMethodException {
        for (String suffix : new String[]{"$2", "$1"}) {
            try {
                Class<?> callback = Class.forName(panel + suffix, false, loader);
                Method update = callback.getDeclaredMethod("updateCarrierInfo", info);
                if (update.getReturnType() != void.class || Modifier.isStatic(update.getModifiers())
                        || Modifier.isAbstract(update.getModifiers())) continue;
                update.setAccessible(true);
                return update;
            } catch (ClassNotFoundException | NoSuchMethodException missing) {
                // Anonymous callback numbering differs between SystemUI builds.
            }
        }
        throw new NoSuchMethodException(panel + ".updateCarrierInfo");
    }

    static Object substitute(Constructor<?> copy, Object raw, String label, boolean keep) throws ReflectiveOperationException {
        Object original = IconReflection.read(raw, "carrierText");
        if (label.isEmpty() || !(original instanceof CharSequence name) || name.toString().isBlank()) return raw;
        if (!(IconReflection.read(raw, "airplaneMode") instanceof Boolean airplane)
                || !(IconReflection.read(raw, "anySimReady") instanceof Boolean ready)) return raw;
        if (keep && (airplane || !ready || prompt(name.toString()))) return raw;
        return copy.newInstance(IconReflection.read(raw, "dataUsage"), label, ready, airplane);
    }

    private static boolean prompt(String text) {
        // Emergency service and SIM lock can be reported with anySimReady=true.
        String value = text.toLowerCase(Locale.ROOT).replace(" ", "");
        return value.contains("紧急") || value.contains("緊急") || value.contains("无服务") || value.contains("無服務")
                || value.contains("无网络") || value.contains("無網路") || value.contains("正在搜索") || value.contains("飞行模式")
                || value.contains("无sim") || value.contains("無sim") || value.contains("无卡") || value.contains("無卡")
                || value.contains("未插入") || value.contains("sim卡已") || value.contains("sim卡错误") || value.contains("飛航模式")
                || value.contains("emergency") || value.contains("noservice") || value.contains("searching")
                || value.contains("nosim") || value.contains("simlocked") || value.contains("airplanemode")
                || value.contains("simpin") || value.contains("simpuk") || value.equals("sos");
    }

    void configure(MobileDisplay next) {
        MobileDisplay before = options;
        options = next;
        if (before.equals(next)) return;
        // Re-enter just the affected native callback with the last unmodified system data.
        for (Object target : new ArrayList<>(callbacks.keySet())) {
            Last last = callbacks.get(target);
            if (last == null) continue;
            String old = last.lock ? before.lock() : before.panel();
            String label = last.lock ? next.lock() : next.panel();
            if (old.equals(label) && (label.isEmpty() || before.keepPrompts() == next.keepPrompts())) continue;
            try { last.method.invoke(target, last.info); }
            catch (ReflectiveOperationException | RuntimeException unavailable) { callbacks.remove(target); }
        }
    }
}
