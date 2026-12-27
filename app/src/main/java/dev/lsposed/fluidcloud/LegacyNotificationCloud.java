package dev.lsposed.fluidcloud;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import org.json.JSONException;
import org.json.JSONObject;

/** Feeds the older built-in notification templates through the two native entry listeners. */
final class LegacyNotificationCloud implements NotificationCloudRenderer {
    private record Projection(Object capsule, Object shade, NotificationCloudGrouping.RenderVersion version,
                              List<NotificationCloudStore.Entry<StatusBarNotification>> members) { }

    private final ClassLoader loader;
    private final Context host;
    private final NotificationCloudFeature feature;
    private final Object statusEntry, shadeEntry, statusListener, shadeListener;
    private final Models models;
    private final Method changed, closeCard;
    private final ArrayList<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private final Map<Notification, Icon> capsuleIcons = Collections.synchronizedMap(new WeakHashMap<>());
    private final NotificationCapsuleIcon icons = new NotificationCapsuleIcon();
    private volatile Map<String, Projection> projections = Map.of();
    private final Runnable poll = this::poll;
    private int remainingPolls;
    private NotificationCloudRules previousRules;
    private boolean lockedPlacement;
    private final Field cardOwner;
    private final Method viewItem;
    private final Field viewKey;
    private NativeNotificationCardTouch cardTouch;
    private boolean iconOverride;

    LegacyNotificationCloud(NotificationCloudFeature feature, ClassLoader loader, Context host,
                            ColorOs16Plugin.Templates layout)
            throws ReflectiveOperationException {
        this.feature = feature;
        this.loader = loader;
        this.host = host;
        Class<?> area = Reflect.type(loader, "x3.a");
        statusEntry = ColorOs16Plugin.state(area, "ENTRY_STATUS_BAR");
        shadeEntry = ColorOs16Plugin.state(area, "ENTRY_NOTIFICATION");
        boolean pad = layout == ColorOs16Plugin.Templates.PAD;
        Class<?> repository = Reflect.type(loader, layout.repository + "h");
        Field singleton = Reflect.field(repository, "n", repository);
        if (Reflect.instance(singleton)) throw new NoSuchFieldException("Legacy Seedling repository");
        Class<?> listener = Reflect.type(loader, layout.repository + "c");
        var listenerFactory = listener.getDeclaredConstructor(repository, area);
        changed = Reflect.method(listener, "b", void.class, List.class);
        Class<?> base = Reflect.type(loader, "x3.o");
        models = Models.resolve(layout, Reflect.type(loader, "k3.b").asSubclass(base), area,
                Reflect.type(loader, "k3.c"), Reflect.type(loader, "x3.r"));
        Class<?> card = Reflect.type(loader, layout.card);
        cardOwner = Reflect.uniqueField(card, field -> !Reflect.instance(field) && field.getType() == card);
        closeCard = Reflect.method(card, "l", boolean.class, String.class);
        Class<?> capsule = Reflect.type(loader, layout.vm + "q");
        Method click = Reflect.method(capsule, "p", void.class, String.class, boolean.class);
        Method open = Reflect.method(capsule, "v", void.class, String.class);
        Method expand = Reflect.method(capsule, "w", void.class, String.class);
        Class<?> wrapped = Reflect.type(loader, layout.repository + "i").asSubclass(base);
        Field wrappedSource = Reflect.field(wrapped, "a", base);
        Method key = Reflect.method(base, "getKey", String.class);
        Method launch = Reflect.method(Reflect.type(loader, pad ? "e5.f" : "i5.e"), "a", boolean.class,
                base, View.class, List.class, PendingIntent.class, Bundle.class);
        Method dismiss = Reflect.method(repository, "b", void.class, wrapped, boolean.class);
        Method duration = Reflect.method(wrapped, "I", long.class);
        Class<?> cardItem = Reflect.type(loader, layout.rows + "o");
        Field cardKey = Reflect.field(cardItem, "a", String.class);
        Method swipe = Reflect.method(card, "m", void.class, cardItem);
        Class<?> capsuleView = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleView");
        Class<?> capsuleItem = Reflect.type(loader, layout.ui + "g");
        viewItem = Reflect.method(capsuleView, "getViewItem", capsuleItem);
        viewKey = Reflect.field(capsuleItem, "a", String.class);
        Method measure = Reflect.method(capsuleView, "onMeasure", void.class, int.class, int.class);
        Method width = Reflect.method(capsuleView, "setCapsuleDrawableWidth", void.class, int.class);
        Object state = Reflect.get(singleton, null);
        if (state == null) throw new NoSuchFieldException("Legacy Seedling repository");
        statusListener = listenerFactory.newInstance(state, statusEntry);
        shadeListener = listenerFactory.newInstance(state, shadeEntry);
        try {
            hooks.add(feature.module.hook(click).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                String selected = (String) chain.getArg(0);
                if (!feature.enabled() || !feature.unlocked() || !feature.store.ready(selected)) return chain.proceed();
                boolean openDirectly = feature.rules().directOpen()
                        && feature.store.get(selected).value().getNotification().contentIntent != null;
                if (openDirectly) feature.armGroupOpen(selected);
                Reflect.call(openDirectly ? open : expand, chain.getThisObject(), selected);
                return null;
            }));
            hooks.add(feature.module.hook(launch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (feature.enabled() && feature.rules().shadeCards() && chain.getArg(3) instanceof PendingIntent target)
                    feature.armGroupOpen((String) Reflect.call(key, chain.getArg(0)), target);
                return chain.proceed();
            }));
            hooks.add(feature.module.hook(dismiss).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object item = chain.getArg(0);
                Object nativeModel = Reflect.get(wrappedSource, item);
                Projection owner = projections.get(Reflect.call(key, item));
                return owner != null && (owner.capsule() == nativeModel || owner.shade() == nativeModel) ? null : chain.proceed();
            }));
            hooks.add(feature.module.hook(duration).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (!Long.valueOf(3000L).equals(result)) return result;
                Object item = chain.getThisObject();
                Projection owner = projections.get(Reflect.call(key, item));
                return owner != null && owner.capsule() == Reflect.get(wrappedSource, item)
                        ? NativeNotificationReminders.durationMillis(feature.module.cloudValues().get("notification_popup_seconds"))
                        : result;
            }));
            hooks.add(feature.module.hook(swipe).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                String selected = (String) Reflect.get(cardKey, chain.getArg(0));
                if (cardTouch == null && projections.containsKey(selected)) feature.dismissCard(selected);
                return result;
            }));
            hooks.add(feature.module.hook(measure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                View view = (View) chain.getThisObject();
                var projection = projection(view);
                icons.update(view, projection != null, projection != null
                        && feature.cloneSerial(projection.members().getFirst().value()) >= 0);
                int limit = capsuleWidthLimit(view);
                if (limit == Integer.MAX_VALUE) return chain.proceed();
                int spec = (int) chain.getArg(0);
                if (View.MeasureSpec.getMode(spec) != View.MeasureSpec.UNSPECIFIED)
                    limit = Math.min(limit, View.MeasureSpec.getSize(spec));
                return chain.proceed(new Object[] {View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST),
                        chain.getArg(1)});
            }));
            hooks.add(feature.module.hook(width).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                int requested = (int) chain.getArg(0);
                View view = (View) chain.getThisObject();
                int bounded = feature.drawableWidth(view, requested, capsuleWidthLimit(view));
                return requested == bounded ? chain.proceed() : chain.proceed(new Object[] {bounded});
            }));
        } catch (RuntimeException | LinkageError failure) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            throw failure;
        }
        ColorOs16NotificationCapacity.install(feature, loader, capsule, card, hooks);
        try {
            var converter = Reflect.method(Reflect.type(loader, pad ? "v5.a" : "z5.a"), "a", Object.class, Object.class);
            var template = Reflect.type(loader, pad ? "w5.j" : "a6.j");
            hooks.add(feature.module.hook(converter).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                if (!(chain.getArg(0) instanceof StatusBarNotification sbn)) return chain.proceed();
                Icon icon = capsuleIcons.get(sbn.getNotification());
                if (icon == null) return chain.proceed();
                try {
                    Object result = chain.proceed(new Object[]{NativeNotificationCapsule.copyWithIcon(sbn, icon)});
                    if (template.isInstance(result)) return result;
                } catch (RuntimeException | LinkageError unavailable) {
                    // The same converter can still produce its original result.
                }
                return chain.proceed();
            }));
            iconOverride = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Legacy notification capsule icon adapter unavailable", unavailable);
        }
        try {
            Class<?> container = Reflect.type(loader, NativeCameraCard.VIEWS + "CardContainer");
            Class<?> cardView = Reflect.type(loader, NativeCameraCard.VIEWS + "CardView");
            Field item = Reflect.uniqueField(cardView, f -> Reflect.instance(f) && f.getType() == cardItem);
            cardTouch = new NativeNotificationCardTouch(feature, container, cardView, cardItem, item.getName());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Legacy notification swipe animation unavailable", unavailable);
        }
        try { installShadeDismissal(host.getClassLoader()); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Legacy grouped shade-card clearing unavailable; native row clearing retained", unavailable);
        }
    }

    private void installShadeDismissal(ClassLoader system) throws ReflectiveOperationException {
        String prefix = "com.oplus.systemui.statusbar.notification.customcard.";
        Class<?> row = Reflect.type(system, prefix + "OplusCustomRow");
        Class<?> entry = Reflect.type(system, "com.android.systemui.plugins.custom.CustomRowEntry");
        Method getEntry = Reflect.method(row, "getEntry", entry);
        Method getKey = Reflect.method(entry, "getKey", String.class);
        Method dismiss = Reflect.method(Reflect.type(system, prefix + "OplusCustomRowControllerManager"),
                "dissmissCustomRow", void.class, row, String.class);
        hooks.add(feature.module.hook(dismiss).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object current = Reflect.call(getEntry, chain.getArg(0));
            Projection projection = current == null ? null : projections.get(Reflect.call(getKey, current));
            Object result = chain.proceed();
            if (projection != null && projection.shade() != null && projection.members().size() > 1
                    && projection.members().stream().allMatch(item -> item.value().isClearable()))
                feature.main.post(() -> NativeShadeNotificationDismissal.dismissOtherMembers(feature, projection.members()));
            return result;
        }));
    }

    @Override public ClassLoader loader() { return loader; }
    @Override public boolean available() { return true; }
    @Override public int capsuleWidthLimit(View view) {
        int maximum = feature.capsuleMaxDp();
        if (maximum <= 0 || !isConvertedCapsule(view)) return Integer.MAX_VALUE;
        return Math.round(Math.max(48, maximum) * view.getResources().getDisplayMetrics().density);
    }
    @Override public boolean isConvertedCapsule(View view) { return projection(view) != null; }
    @Override public Function<View, String> returningCaption(String key, long revision) {
        var item = projections.get(key);
        if (item == null || item.capsule() == null || item.version().latest() != revision) return null;
        var version = item.version();
        var rendered = (StatusBarNotification) Reflect.get(models.source(), item.capsule());
        if (rendered == null || rendered.getNotification().extras == null) return null;
        String caption = rendered.getNotification().extras.getString(NativeNotificationCapsule.SHORT_CRITICAL_TEXT);
        return view -> {
            var current = projections.get(key);
            return (current == null || current.version().equals(version)) && key.equals(displayedKey(view))
                    ? caption : null;
        };
    }
    private List<String> statusKeys = List.of();
    @Override public boolean hasShadeCard(String key) {
        var projection = projections.get(key);
        return projection != null && models.rendered(projection.shade(), false);
    }

    private Projection projection(View view) {
        String key = displayedKey(view);
        return key == null ? null : projections.get(key);
    }
    private String displayedKey(View view) {
        if (!feature.enabled() || !viewItem.getDeclaringClass().isInstance(view)) return null;
        Object shown = Reflect.call(viewItem, view);
        return shown == null ? null : (String) Reflect.get(viewKey, shown);
    }
    @Override public boolean open(String key) { return NativeNotificationCloud.openWithActivityStarter(feature, host, key); }
    @Override public void closeCard(Runnable continuation) {
        Object owner = Reflect.get(cardOwner, null);
        if (owner != null && Boolean.TRUE.equals(Reflect.call(closeCard, owner, "EVENT_CARD_TOUCH_OUT")))
            feature.main.postDelayed(continuation, 320L);
        else continuation.run();
    }

    @Override public void update(List<NotificationCloudStore.Entry<StatusBarNotification>> notifications,
            NotificationCloudRules rules, Set<String> autoExpand) {
        var next = new LinkedHashMap<String, Projection>();
        var retired = new ArrayList<Object>();
        boolean lockCards = !feature.unlocked() && rules.retainOnLock() && rules.lockCards();
        boolean showShade = feature.unlocked() ? rules.shadeCards() : lockCards;
        boolean listChanged = lockCards != lockedPlacement, shadeChanged = listChanged;
        boolean lockRebound = false;
        for (var group : NotificationCloudGrouping.groups(notifications, rules.groupApps())) {
            String key = group.getFirst().key();
            Projection previous = projections.get(key);
            var version = NotificationCloudGrouping.renderVersion(group);
            var newest = NotificationCloudGrouping.latest(group);
            boolean popup = autoExpand.contains(newest.key());
            if (previous != null && lockedPlacement == lockCards && showShade == (previous.shade() != null)
                    && cardTouch != null && cardTouch.holds(key) && !popup) {
                next.put(key, previous);
                continue;
            }
            if (lockedPlacement == lockCards && previous != null && version.equals(previous.version()) && rules.equals(previousRules)
                    && showShade == (previous.shade() != null) && !popup) {
                next.put(key, new Projection(previous.capsule(), previous.shade(), version, group));
                continue;
            }
            try {
                StatusBarNotification render = feature.renderNotification(group);
                if (render.getNotification().getSmallIcon() == null) {
                    for (var original : group) feature.conversionFailed(original.key(), original.revision());
                    continue;
                }
                Object capsule = previous == null ? null : previous.capsule();
                Object shade = previous == null ? null : previous.shade();
                listChanged |= capsule == null || popup;
                shadeChanged |= showShade != (shade != null);
                boolean clearable = group.stream().allMatch(item -> item.value().isClearable());
                var latest = newest.value();
                capsule = updateModel(capsule, render, statusEntry, popup, clearable, rules, lockCards, latest);
                if (showShade) shade = updateModel(shade, render, shadeEntry, false, clearable, rules, lockCards, latest);
                else if (shade != null) { retired.add(shade); shade = null; }
                // An update can replace either template. Never carry readiness across a missing view.
                if (group.stream().anyMatch(NotificationCloudStore.Entry::ready)
                        && (!models.rendered(capsule, true) || showShade && !models.rendered(shade, false)))
                    for (var original : group) feature.store.failed(original.key());
                next.put(key, new Projection(capsule, shade, version, group));
                lockRebound |= lockCards;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                for (var original : group) feature.conversionFailed(original.key(), original.revision());
                feature.failure("Legacy notification template unavailable; original retained", failure);
            }
        }
        for (var entry : projections.entrySet()) if (!next.containsKey(entry.getKey())) {
            Projection obsolete = entry.getValue();
            retired.add(obsolete.capsule());
            if (obsolete.shade() != null) { retired.add(obsolete.shade()); shadeChanged = true; }
            listChanged = true;
        }
        var visibleKeys = next.keySet().stream().filter(key -> !feature.autoHide.hidden(key)).toList();
        listChanged |= !visibleKeys.equals(statusKeys);
        projections = next;
        previousRules = rules;
        lockedPlacement = lockCards;
        feature.lockCardsPublished(lockCards ? next.keySet() : Set.of(), lockRebound);
        if (listChanged) Reflect.call(changed, statusListener, visibleKeys.stream().map(next::get).map(Projection::capsule).toList());
        statusKeys = visibleKeys;
        if (shadeChanged || listChanged && showShade)
            Reflect.call(changed, shadeListener, next.values().stream().map(Projection::shade).filter(v -> v != null).toList());
        for (Object obsolete : retired) try { Reflect.call(models.destroy(), obsolete); }
        catch (RuntimeException | LinkageError failure) {
            feature.failure("Legacy notification template cleanup deferred to native renderer", failure);
        }
        feature.main.removeCallbacks(poll);
        if (!next.isEmpty()) {
            remainingPolls = 24;
            poll();
        }
    }

    private Object updateModel(Object existing, StatusBarNotification sourceNotification, Object entry, boolean popup,
            boolean clearable, NotificationCloudRules rules, boolean lockCards, StatusBarNotification latest)
            throws ReflectiveOperationException {
        StatusBarNotification render = sourceNotification.clone();
        var extras = render.getNotification().extras;
        extras.putString("oplusLiveAlertOptions", NotificationLockscreenCards.placement(metadata(popup, clearable), entry == shadeEntry, lockCards).toString());
        if (entry == statusEntry) {
            var look = feature.capsuleAppearance(latest, rules);
            String caption = NativeNotificationCapsule.captionText(render, host, look.text());
            if (caption.length() > 512) caption = caption.substring(0, caption.offsetByCodePoints(0, 256));
            extras.putString(NativeNotificationCapsule.SHORT_CRITICAL_TEXT, caption);
            Icon icon = iconOverride ? feature.capsuleIcon(latest, look.icon()) : null;
            if (icon != null) capsuleIcons.put(render.getNotification(), icon);
        }
        return models.update(existing, render, entry);
    }

    static JSONObject metadata(boolean popup, boolean clearable) {
        try {
            return new JSONObject().put("isMilestone", false).put("remindType", popup ? 11 : 0)
                    .put("extensibleActionMap", new JSONObject().put("isDismissible", clearable));
        } catch (JSONException error) { throw new IllegalStateException(error); }
    }

    record Models(Constructor<?> create, Field source, Method setter, Method prepare, Method destroy,
                  Method wrappers, Method ready, Method view, Method size, Object small, Object large) {
        static Models resolve(ColorOs16Plugin.Templates layout, Class<?> type, Class<?> area,
                              Class<?> wrapper, Class<?> sizes) throws ReflectiveOperationException {
            boolean pad = layout == ColorOs16Plugin.Templates.PAD;
            return new Models(type.getDeclaredConstructor(StatusBarNotification.class, area),
                    Reflect.field(type, "a", StatusBarNotification.class),
                    pad ? Reflect.method(type, "A", void.class, StatusBarNotification.class) : null,
                    Reflect.method(type, pad ? "B" : "A", void.class),
                    Reflect.method(type, "y", void.class), Reflect.method(type, "j", List.class),
                    Reflect.method(type, "m", boolean.class), Reflect.method(wrapper, "getView", View.class),
                    Reflect.method(wrapper, "e", sizes), ColorOs16Plugin.state(sizes, "VIEW_SIZE_SM"),
                    ColorOs16Plugin.state(sizes, "VIEW_SIZE_LG"));
        }

        Object update(Object existing, StatusBarNotification notification, Object entry)
                throws ReflectiveOperationException {
            Object value = existing == null ? create.newInstance(notification, entry) : existing;
            if (existing != null) {
                if (setter != null) Reflect.call(setter, value, notification);
                else source.set(value, notification);
            }
            Reflect.call(prepare, value);
            return value;
        }

        boolean rendered(Object model, boolean capsule) {
            // With no small icon the OEM may request zero views and report 0 >= 0 as ready.
            if (model == null || !Boolean.TRUE.equals(Reflect.call(ready, model))
                    || !(Reflect.call(wrappers, model) instanceof List<?> views)) return false;
            boolean hasSmall = false, hasLarge = false;
            for (Object wrapper : views) {
                if (!view.getDeclaringClass().isInstance(wrapper)
                        || !(Reflect.call(view, wrapper) instanceof ViewGroup row) || row.getChildCount() == 0) return false;
                Object kind = Reflect.call(size, wrapper);
                hasSmall |= kind == small;
                hasLarge |= kind == large;
            }
            return hasLarge && (!capsule || hasSmall);
        }
    }

    private void poll() {
        try {
            boolean pending = false, updated = false;
            for (Projection projection : projections.values()) {
                if (projection.members().stream().allMatch(item -> feature.store.ready(item.key()))) continue;
                if ((feature.autoHide.hidden(projection.members().getFirst().key()) || models.rendered(projection.capsule(), true))
                        && (projection.shade() == null || models.rendered(projection.shade(), false)))
                    for (var item : projection.members()) updated |= feature.ready(item.key(), item.revision());
                else pending = true;
            }
            if (updated) feature.readinessChanged();
            if (pending && --remainingPolls > 0) feature.main.postDelayed(poll, 50L);
        } catch (RuntimeException | LinkageError failure) {
            feature.failure("Legacy notification view readiness unavailable; original retained", failure);
        }
    }

    @Override public void close() {
        capsuleIcons.clear();
        try { update(List.of(), NotificationCloudRules.DEFAULT); }
        finally {
            if (cardTouch != null) cardTouch.close();
            icons.clear();
            hooks.forEach(XposedInterface.HookHandle::unhook);
            hooks.clear();
        }
    }
}
