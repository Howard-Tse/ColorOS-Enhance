package dev.lsposed.fluidcloud;

import android.service.notification.StatusBarNotification;
import android.view.View;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import io.github.libxposed.api.XposedInterface;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Let the notification stack own swipe thresholds, menus and the outgoing row animation. */
final class NativeShadeNotificationDismissal {
    private final NotificationCloudFeature feature;
    private final List<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private record PublishedRows(Map<Object, List<NotificationCloudStore.Entry<StatusBarNotification>>> models,
                                 Map<String, List<NotificationCloudStore.Entry<StatusBarNotification>>> keys) { }
    private static final PublishedRows EMPTY = new PublishedRows(Map.of(), Map.of());
    private final java.lang.reflect.Method nativeKey;
    private volatile PublishedRows rows = EMPTY;

    NativeShadeNotificationDismissal(NotificationCloudFeature feature, ClassLoader plugin, ClassLoader host, Class<?> model)
            throws ReflectiveOperationException {
        this.feature = feature;
        String r8 = CapsulePluginContract.FLATTENED;
        boolean flat = model.getName().startsWith(r8);
        boolean original = model.getName().equals("o5.j");
        Class<?> entry = Reflect.type(plugin, original ? "x5.d" : flat ? r8 + "dy0" : "com.oplus.systemui.plugins.seedling.notification.data.model.c");
        Class<?> core = Reflect.type(plugin, original ? "p4.o" : flat ? r8 + "rl0" : "com.oplus.systemui.plugins.livealert.lib.m");
        var wrapped = Reflect.field(model, "a", core);
        var entryModel = Reflect.uniqueField(entry, field -> Reflect.instance(field) && field.getType() == model);
        nativeKey = flat ? Reflect.method(core, "getKey", String.class) : null;
        var create = flat ? RowConstructor.inlined(entry.getSuperclass()) : RowConstructor.resolve(entry, model);
        String customCard = "com.oplus.systemui.statusbar.notification.customcard.";
        Class<?> hostRow = Reflect.type(host, customCard + "OplusCustomRow");
        var getEntry = Reflect.method(hostRow, "getEntry", entry.getSuperclass());
        Class<?> manager = Reflect.type(host, customCard + "OplusCustomRowControllerManager");
        var dismiss = Reflect.method(manager, "dissmissCustomRow", void.class, hostRow, String.class);
        if (flat) {
            Class<?> publisher = Reflect.type(plugin, r8 + "ww0");
            feature.module.deoptimize(Reflect.method(publisher, "f", void.class, String.class, List.class, boolean.class));
        }
        try {
            hooks.add(feature.module.hook(create.constructor()).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                var currentRows = rows;
                if (currentRows.models().isEmpty() || flat && !entry.isInstance(chain.getThisObject())) return chain.proceed();
                var group = flat ? currentRows.keys().get(chain.getArg(0))
                        : currentRows.models().get(Reflect.get(wrapped, chain.getArg(create.model())));
                if (group == null) return chain.proceed();
                boolean clearable = clearable(group);
                if (clearable == (boolean) chain.getArg(create.deleteMenu())) return chain.proceed();
                Object[] args = chain.getArgs().toArray();
                args[create.deleteMenu()] = clearable; // CustomRowEntry.isShowDeleteMenu is also the native swipe eligibility.
                return chain.proceed(args);
            }));
            hooks.add(feature.module.hook(dismiss).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                var currentRows = rows;
                if (currentRows.models().isEmpty()) return chain.proceed();
                Object row = Reflect.call(getEntry, chain.getArg(0));
                var group = entry.isInstance(row)
                        ? currentRows.models().get(Reflect.get(wrapped, Reflect.get(entryModel, row))) : null;
                Object result = chain.proceed();
                // The stock callback clears the representative. A converted grouped row also
                // covers the remaining members, which would otherwise immediately rebuild it.
                if (group != null && group.size() > 1 && clearable(group))
                    feature.main.post(() -> dismissOtherMembers(feature, group));
                return result;
            }));
        } catch (RuntimeException | LinkageError failure) {
            close();
            throw failure;
        }
    }

    record RowConstructor(java.lang.reflect.Constructor<?> constructor, int model, int deleteMenu) {
        static RowConstructor inlined(Class<?> base) throws NoSuchMethodException {
            return new RowConstructor(base.getDeclaredConstructor(String.class, View.class, List.class, int.class,
                    String.class, String.class, boolean.class, boolean.class, String.class, boolean.class), -1, 6);
        }
        static RowConstructor resolve(Class<?> entry, Class<?> model) throws NoSuchMethodException {
            try {
                return new RowConstructor(entry.getDeclaredConstructor(String.class, View.class, int.class,
                        String.class, String.class, boolean.class, boolean.class, String.class, model,
                        int.class, String.class), 8, 6);
            } catch (NoSuchMethodException olderSignatureAbsent) {
                return new RowConstructor(entry.getDeclaredConstructor(String.class, View.class, ArrayList.class,
                        int.class, String.class, String.class, boolean.class, boolean.class, String.class, model), 9, 7);
            }
        }
    }

    private static boolean clearable(List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        return group.stream().allMatch(member -> member.value().isClearable());
    }

    void publish(Map<String, Object> models, Map<String, List<NotificationCloudStore.Entry<StatusBarNotification>>> coverage) {
        var next = new IdentityHashMap<Object, List<NotificationCloudStore.Entry<StatusBarNotification>>>();
        var keys = new HashMap<String, List<NotificationCloudStore.Entry<StatusBarNotification>>>();
        models.forEach((key, model) -> {
            var group = coverage.get(key);
            if (group == null || group.isEmpty()) return;
            next.put(model, group);
            if (nativeKey != null && Reflect.call(nativeKey, model) instanceof String rowKey) keys.put(rowKey, group);
        });
        rows = new PublishedRows(next, keys);
    }

    static void dismissOtherMembers(NotificationCloudFeature feature,
            List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        if (!feature.enabled() || !feature.unlocked() || !feature.rules().shadeCards()) return;
        for (int i = 1; i < group.size(); i++) {
            var source = group.get(i);
            Object current = feature.liveEntry(source.key());
            if (current != null && feature.notification(current) == source.value()) feature.dismissOriginal(source.key());
        }
    }

    void close() {
        rows = EMPTY;
        hooks.forEach(XposedInterface.HookHandle::unhook);
        hooks.clear();
    }
}
