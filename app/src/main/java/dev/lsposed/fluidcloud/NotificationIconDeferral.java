package dev.lsposed.fluidcloud;

import android.app.Notification;
import android.service.notification.StatusBarNotification;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/** Mirror the shade's conversion hold and replacement state into the status-bar icon flow. */
final class NotificationIconDeferral {
    private static final long UNLOCK_TIMEOUT_MS = 850;
    private final NotificationCloudFeature feature;
    private final Predicate<String> replaced;
    private final Object filterState;
    private final Method setValue;
    private final Method iconKey;
    private Set<String> masked = Set.of();
    private final Set<String> restoring = new HashSet<>();
    private final Runnable endRestore = this::finishUnlock;

    NotificationIconDeferral(NotificationCloudFeature feature, ClassLoader loader, Predicate<String> replaced)
            throws ReflectiveOperationException {
        this.feature = feature;
        this.replaced = replaced;
        String iconsPackage = "com.android.systemui.statusbar.notification.icon.domain.interactor.";
        Class<?> source = Reflect.type(loader, iconsPackage + "StatusBarNotificationIconsInteractor");
        iconKey = iconKey(name -> Reflect.type(loader, name));
        Class<?> flow = Reflect.type(loader, "kotlinx.coroutines.flow.Flow");
        Class<?> mutable = Reflect.type(loader, "kotlinx.coroutines.flow.MutableStateFlow");
        Class<?> stateFlow = Reflect.type(loader, "kotlinx.coroutines.flow.StateFlowKt");
        Class<?> combineFlows = Reflect.type(loader, "kotlinx.coroutines.flow.FlowKt");
        Class<?> function = Reflect.type(loader, "kotlin.jvm.functions.Function3");
        Method combine = Reflect.method(combineFlows, "combine", flow, flow, flow, function);
        setValue = Reflect.method(mutable, "setValue", void.class, Object.class);
        filterState = Reflect.call(Reflect.method(stateFlow, "MutableStateFlow", mutable, Object.class), null, masked);
        Method getIcons = Reflect.method(source, "getStatusBarNotifs", flow);
        var flows = new WeakHashMap<Object, Object>();
        Object filter = flowTransform(function, (icons, mask) -> filterIcons(icons, mask, iconKey));
        feature.module.hook(getIcons).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object nativeFlow = chain.proceed();
            synchronized (flows) {
                return flows.computeIfAbsent(chain.getThisObject(),
                        ignored -> Reflect.call(combine, null, nativeFlow, filterState, filter));
            }
        });
        try {
            Method getHasIcons = Reflect.method(source, "getHasStatusBarNotifications", flow);
            var presenceFlows = new WeakHashMap<Object, Object>();
            Object hasIcons = flowTransform(function, (icons, ignored) -> icons instanceof Set<?> set && !set.isEmpty());
            feature.module.hook(getHasIcons).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object object = chain.getThisObject();
                synchronized (presenceFlows) {
                    return presenceFlows.computeIfAbsent(object,
                            ignored -> Reflect.call(combine, null, Reflect.call(getIcons, object), filterState, hasIcons));
                }
            });
        } catch (NoSuchMethodException absent) { /* ColorOS 16 exposes only the set. */ }
        catch (RuntimeException | LinkageError unavailable) {
            feature.failure("Status-bar icon presence unavailable", unavailable);
        }
    }

    private interface Transform { Object apply(Object values, Object mask); }

    private static Object flowTransform(Class<?> function, Transform transform) {
        return Proxy.newProxyInstance(function.getClassLoader(), new Class<?>[]{function}, (proxy, method, args) ->
                switch (method.getName()) {
                    case "invoke" -> transform.apply(args[0], args[1]);
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "Notification icon deferral";
                    default -> null;
                });
    }

    static Method iconKey(NativeCameraCard.Lookup lookup) throws ReflectiveOperationException {
        Class<?> model;
        try {
            model = lookup.load("com.android.systemui.statusbar.notification.icon.domain.interactor.ActiveNotificationIconModel");
        } catch (ClassNotFoundException legacy) {
            model = lookup.load("com.android.systemui.statusbar.notification.shared.ActiveNotificationModel");
        }
        try { return Reflect.method(model, "getNotifKey", String.class); }
        catch (NoSuchMethodException olderFirmware) { return Reflect.method(model, "getKey", String.class); }
    }

    static Object filterIcons(Object icons, Object mask, Method iconKey) {
        if (!(icons instanceof Set<?> set) || !(mask instanceof Set<?> hidden) || hidden.isEmpty()) return icons;
        LinkedHashSet<?> visible = null;
        for (Object icon : set) {
            if (!iconKey.getDeclaringClass().isInstance(icon) || !hidden.contains(Reflect.call(iconKey, icon))) continue;
            if (visible == null) visible = new LinkedHashSet<>(set);
            visible.remove(icon);
        }
        return visible == null ? icons : visible;
    }

    void reconcile() {
        reconcile(feature.liveNotifications());
    }

    void startUnlock() {
        // Prime the icon StateFlow before SystemUI announces that the shade is unlocked.
        // No private row or capsule is rendered until the normal unlock check succeeds.
        if (!restoring.isEmpty()) return;
        var live = feature.liveNotifications();
        for (var item : live) {
            Object entry = feature.liveEntry(item.getKey());
            if (entry != null && feature.canConvertForIcon(entry, item)) restoring.add(item.getKey());
        }
        if (restoring.isEmpty()) return;
        feature.main.postDelayed(endRestore, UNLOCK_TIMEOUT_MS);
        reconcile(live);
    }

    void finishUnlock() {
        feature.main.removeCallbacks(endRestore);
        if (restoring.isEmpty()) return;
        restoring.clear();
        reconcile();
    }

    void removed(String key) {
        restoring.remove(key);
    }

    void reconcile(List<StatusBarNotification> notifications) {
        Set<String> next = new HashSet<>(), live = new HashSet<>();
        Set<String> heldGroups = new HashSet<>(), ordinaryGroups = new HashSet<>();
        boolean enabled = feature.enabled() && (feature.unlocked() || feature.rules().retainOnLock())
                && feature.rules().hideOriginal();
        for (StatusBarNotification notification : notifications) {
            String key = notification.getKey();
            live.add(key);
            if (NotificationCloudPresentation.summary(notification)) {
                next.add(key);
                continue;
            }
            if (!enabled && restoring.isEmpty()) continue;
            boolean confirmed = enabled && replaced.test(key);
            if (confirmed) restoring.remove(key);
            boolean hidden = confirmed
                    || feature.enabled() && feature.rules().hideOriginal() && restoring.contains(key);
            if (hidden) next.add(key);
            if (notification.isGroup() && !isSummary(notification)) {
                (hidden ? heldGroups : ordinaryGroups).add(notification.getGroupKey());
            }
        }
        heldGroups.removeAll(ordinaryGroups);
        if (!heldGroups.isEmpty()) for (StatusBarNotification notification : notifications) {
            if (isSummary(notification) && heldGroups.contains(notification.getGroupKey())) next.add(notification.getKey());
        }
        restoring.retainAll(live);
        if (restoring.isEmpty()) feature.main.removeCallbacks(endRestore);
        if (next.equals(masked)) return;
        masked = Set.copyOf(next);
        Reflect.call(setValue, filterState, masked);
    }

    private static boolean isSummary(StatusBarNotification notification) {
        return (notification.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }
}
