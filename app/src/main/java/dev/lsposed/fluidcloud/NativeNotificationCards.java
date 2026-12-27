package dev.lsposed.fluidcloud;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/** Presents converted notification cards through the OEM RecyclerView. */
final class NativeNotificationCards {
    private final Method filter, present, manual;
    private final Method showing, refresh, view, deliver, reapply;
    private final Field current, state, listener, blocked, key, service, creator, actions, lifecycle, reminder, shape, config, configShape;
    private final Field stateRows, rowKey, rowView;
    private final Constructor<?> item, ui, refreshAction;
    private final FlattenedPresentation flattened;
    private final LegacyCards cards;

    // The reminder callback is a shared R8 lambda. Its constructor tag varies with the layout.
    private record LegacyCards(String ui, String callback, String model, String action, int tag, String diff) {
        static LegacyCards resolve(Class<?> owner) {
            return switch (owner.getName()) {
                case "k5.j" -> new LegacyCards("h5.", "i5.c", "c5.a", "t3.b", 6, "f5.d");
                case "w4.j" -> new LegacyCards("t4.", "u4.c", "o4.a", "q3.k", 5, "r4.c");
                case "s4.j" -> new LegacyCards("p4.", "q4.c", "k4.a", "q3.j", 4, "n4.d");
                default -> null;
            };
        }
    }

    NativeNotificationCards(NativeCameraCard.Lookup lookup, Class<?> owner, boolean flat) throws ReflectiveOperationException {
        String prefix = "com.oplus.systemui.plugins.seedling.card.";
        String r8 = CapsulePluginContract.FLATTENED;
        cards = LegacyCards.resolve(owner);
        boolean legacy = cards != null;
        filter = Reflect.method(owner, legacy ? "j" : flat ? "u" : "i", ArrayList.class, List.class);
        present = Reflect.method(owner, legacy ? "s" : flat ? "D" : "r", int.class, List.class);
        manual = Reflect.method(owner, legacy ? "p" : flat ? "z" : "n", boolean.class);
        showing = Reflect.method(owner, legacy ? "o" : flat ? "y" : "m", boolean.class);
        refresh = Reflect.method(owner, legacy ? "q" : flat ? "A" : "o", void.class, boolean.class);
        Class<?> uiType = lookup.load(legacy ? cards.ui() + "k" : flat ? r8 + "kw" : prefix + "ui.model.k");
        Class<?> callback = flat ? owner.getDeclaredField("m").getType()
                : lookup.load(legacy ? cards.callback() : prefix + "ui.view.c");
        var fields = legacy ? new CardFields(Reflect.field(owner, "e", List.class), Reflect.field(owner, "f", uiType),
                Reflect.field(owner, "l", callback), Reflect.field(owner, "h", boolean.class))
                : flat ? CardFields.flattened(owner, uiType, callback) : CardFields.resolve(owner, uiType, callback);
        current = fields.current(); state = fields.state(); listener = fields.listener(); blocked = fields.blocked();
        deliver = Reflect.method(callback, flat ? "K" : "a", void.class, uiType);
        Class<?> model = lookup.load(legacy ? cards.model() : flat ? r8 + "wp" : prefix + "data.model.a");
        key = Reflect.field(model, "a", String.class); service = Reflect.field(model, "x", String.class);
        creator = Reflect.field(model, "i", Object.class); actions = Reflect.field(model, "j", Object.class);
        lifecycle = Reflect.field(model, "l", flat ? actions.getType() : Object.class);
        reminder = Reflect.field(model, "d", boolean.class);
        view = Reflect.method(creator.getType(), flat ? "b" : "e", View.class);
        Class<?> itemType = flat ? FlattenedPlugin.row(lookup) : lookup.load(legacy ? cards.ui() + "o" : prefix + "ui.model.o");
        stateRows = Reflect.field(uiType, "a", flat ? List.class : Object.class);
        rowKey = Reflect.field(itemType, "a", String.class);
        rowView = Reflect.field(itemType, "c", View.class);
        Class<?> action = lookup.load(legacy ? cards.action() : flat ? r8 + "b1" : "com.oplus.systemui.livealert.classic.origin.a");
        reapply = Reflect.method(action, "invoke", Object.class);
        if (flat) {
            item = ui = null;
            refreshAction = action.getDeclaredConstructor(byte.class);
            flattened = FlattenedPresentation.bind(itemType, uiType, actions.getType(), action);
            shape = config = configShape = null;
        } else {
            item = itemType.getDeclaredConstructor(String.class, String.class, View.class, actions.getType(),
                    lifecycle.getType(), boolean.class);
            ui = uiType.getDeclaredConstructor(List.class, boolean.class);
            refreshAction = action.getDeclaredConstructor(int.class, Object.class);
            flattened = null;
            shape = Reflect.field(model, "C", int.class); config = Reflect.field(model, "s", Object.class);
            configShape = Reflect.field(config.getType(), legacy ? "m" : "n", int.class);
        }
    }

    private record FlattenedPresentation(Field key, Field service, Field view, Field actions, Field lifecycle,
                                         Field rows, Field reminder, Field refreshOwner,
                                         NativePluginRecord newRow, NativePluginRecord newState) {
        static FlattenedPresentation bind(Class<?> row, Class<?> state, Class<?> callback, Class<?> refresh)
                throws ReflectiveOperationException {
            Field key = Reflect.field(row, "a", String.class), service = Reflect.field(row, "b", String.class);
            Field view = Reflect.field(row, "c", View.class), actions = Reflect.field(row, "d", callback);
            Field lifecycle = Reflect.field(row, "e", callback);
            Field rows = Reflect.field(state, "a", List.class), reminder = Reflect.field(state, "b", boolean.class);
            return new FlattenedPresentation(key, service, view, actions, lifecycle, rows, reminder,
                    Reflect.field(refresh, "d", Object.class), NativePluginRecord.bind(row, key, service, view, actions, lifecycle),
                    NativePluginRecord.bind(state, rows, reminder));
        }
    }

    record CardFields(Field current, Field state, Field listener, Field blocked) {
        static CardFields resolve(Class<?> owner, Class<?> state, Class<?> listener) throws NoSuchFieldException {
            try { return bind(owner, state, listener, "f", "g", "m", "i"); }
            catch (NoSuchFieldException oldLayoutAbsent) { return bind(owner, state, listener, "e", "f", "l", "h"); }
        }

        static CardFields flattened(Class<?> owner, Class<?> uiType, Class<?> callback) throws NoSuchFieldException {
            return new CardFields(Reflect.field(owner, "f", List.class), Reflect.field(owner, "g", uiType),
                    Reflect.field(owner, "m", callback), Reflect.field(owner, "i", boolean.class));
        }

        private static CardFields bind(Class<?> owner, Class<?> uiType, Class<?> callback, String list,
                                       String state, String listener, String blocked) throws NoSuchFieldException {
            Field current = Reflect.field(owner, list, Object.class);
            if (current.getType() != Object.class) throw new NoSuchFieldException(list);
            return new CardFields(current, Reflect.field(owner, state, uiType), Reflect.field(owner, listener, callback),
                    Reflect.field(owner, blocked, boolean.class));
        }
    }

    void install(NotificationCloudFeature feature, ArrayList<XposedInterface.HookHandle> hooks)
            throws ReflectiveOperationException {
        if (flattened != null) {
            Method update = Reflect.method(filter.getDeclaringClass(), "B", void.class, int.class, boolean.class);
            if (!feature.module.deoptimize(update)) throw new IllegalStateException("Native card capacity is inlined");
        }
        boolean canRebind = installContentRebind(feature, hooks);
        hooks.add(feature.module.hook(filter).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            List<?> data = (List<?>) chain.getArg(0);
            if (data.size() <= 4 || !contains(feature, data)
                    || !Boolean.TRUE.equals(Reflect.call(manual, chain.getThisObject()))) return chain.proceed();
            // Preserve native manual-card eligibility and the input order.
            var selected = new ArrayList<Object>();
            for (int start = 0; start < data.size(); start += 4)
                selected.addAll((List<?>) chain.proceed(new Object[]{data.subList(start, Math.min(start + 4, data.size()))}));
            return selected;
        }));
        hooks.add(feature.module.hook(present).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            List<?> data = (List<?>) chain.getArg(0);
            if ((!canRebind && data.size() <= 4) || !contains(feature, data)) return chain.proceed();
            return present(chain.getThisObject(), data);
        }));
    }

    private boolean installContentRebind(NotificationCloudFeature feature, ArrayList<XposedInterface.HookHandle> hooks) {
        try {
            String name = cards != null ? cards.diff() : flattened != null ? CapsulePluginContract.FLATTENED + "sp"
                    : "com.oplus.systemui.plugins.seedling.card.ui.adapter.c";
            Class<?> callback = Reflect.type(present.getDeclaringClass().getClassLoader(), name);
            Method same = Reflect.method(callback, "areContentsTheSame", boolean.class, int.class, int.class);
            Field adapter = Reflect.field(callback, "a", Object.class);
            Field previous = Reflect.field(adapter.getType(), "b", List.class);
            Field incoming = Reflect.field(callback, "b", Object.class);
            hooks.add(feature.module.hook(same).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (!Boolean.TRUE.equals(result) || !feature.enabled()) return result;
                Object diff = chain.getThisObject();
                if (!(Reflect.get(previous, Reflect.get(adapter, diff)) instanceof List<?> oldRows)
                        || !(Reflect.get(incoming, diff) instanceof List<?> newRows)) return result;
                Object oldRow = oldRows.get((int) chain.getArg(0)), newRow = newRows.get((int) chain.getArg(1));
                String selected = (String) Reflect.get(rowKey, newRow);
                // The native comparison sees only the key, so it can keep a detached view.
                return feature.store.get(selected) == null || sameRow(oldRow, newRow);
            }));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Native notification card content comparison unavailable", unavailable);
            return false;
        }
    }

    private boolean contains(NotificationCloudFeature feature, List<?> models) {
        if (!feature.enabled()) return false;
        for (Object model : models) if (feature.store.get((String) Reflect.get(key, model)) != null) return true;
        return false;
    }
    int present(Object owner, List<?> models) throws ReflectiveOperationException {
        var visible = new ArrayList<Object>(); var views = new ArrayList<Object>();
        var keys = new HashSet<String>();
        var contentViews = Collections.newSetFromMap(new IdentityHashMap<View, Boolean>());
        for (Object model : models) {
            String cardKey = (String) Reflect.get(key, model);
            if (cardKey == null || NativePersistentCapsule.KEY.equals(cardKey) || keys.contains(cardKey)) continue;
            View content = (View) Reflect.call(view, Reflect.get(creator, model));
            // A native content View can be attached to only one card holder at a time.
            if (content == null || !contentViews.add(content)) continue;
            keys.add(cardKey);
            views.add(row(model, content));
            visible.add(model);
        }
        List<?> previous = Reflect.get(current, owner) instanceof List<?> old ? old : List.of();
        Object oldState = Reflect.get(state, owner);
        boolean changed = !Boolean.TRUE.equals(Reflect.call(showing, owner))
                || oldState == null || !sameRows(Reflect.get(stateRows, oldState), views);
        boolean nextReminder = hasReminder(visible), reminderChanged = hasReminder(previous) != nextReminder;
        Object next = changed || reminderChanged ? uiState(views, nextReminder) : null;
        current.set(owner, visible);
        if (next == null) return 3;
        state.set(owner, next);
        if (changed) Reflect.call(refresh, owner, blocked.getBoolean(owner));
        Object callback = Reflect.get(listener, owner);
        if (callback != null) Reflect.call(deliver, callback, next);
        if (changed) return 4;
        if (Boolean.TRUE.equals(Reflect.call(showing, owner))) refreshReminder(owner);
        return 5;
    }

    private Object row(Object model, View content) throws ReflectiveOperationException {
        Object cardKey = Reflect.get(key, model), serviceId = Reflect.get(service, model);
        Object action = Reflect.get(actions, model), disposal = Reflect.get(lifecycle, model);
        if (flattened == null) {
            Object appearance = Reflect.get(config, model);
            boolean expanded = shape.getInt(model) == 3 || appearance != null && configShape.getInt(appearance) != 0;
            return item.newInstance(cardKey, serviceId, content, action, disposal, expanded);
        }
        Object row = flattened.newRow().create();
        flattened.key().set(row, Objects.requireNonNull(cardKey));
        flattened.service().set(row, Objects.requireNonNull(serviceId));
        flattened.view().set(row, content);
        flattened.actions().set(row, action);
        flattened.lifecycle().set(row, disposal);
        return row;
    }

    private Object uiState(List<?> rows, boolean hasReminder) throws ReflectiveOperationException {
        if (flattened == null) return ui.newInstance(rows, hasReminder);
        Object next = flattened.newState().create();
        flattened.rows().set(next, rows);
        flattened.reminder().setBoolean(next, hasReminder);
        return next;
    }

    private void refreshReminder(Object owner) throws ReflectiveOperationException {
        if (flattened == null && cards == null) {
            Reflect.call(reapply, refreshAction.newInstance(7, owner));
            return;
        }
        Object action = cards != null ? refreshAction.newInstance(cards.tag(), owner) : refreshAction.newInstance((byte) 22);
        if (cards == null) flattened.refreshOwner().set(action, owner);
        if (Looper.myLooper() == Looper.getMainLooper()) Reflect.call(reapply, action);
        else new Handler(Looper.getMainLooper()).post(() -> Reflect.call(reapply, action));
    }
    private boolean sameRows(Object previous, List<?> next) {
        if (!(previous instanceof List<?> old) || old.size() != next.size()) return false;
        for (int i = 0; i < old.size(); i++) if (!sameRow(old.get(i), next.get(i))) return false;
        return true;
    }
    private boolean sameRow(Object previous, Object next) {
        return Objects.equals(Reflect.get(rowKey, previous), Reflect.get(rowKey, next))
                && Reflect.get(rowView, previous) == Reflect.get(rowView, next);
    }
    private boolean hasReminder(List<?> models) {
        for (Object model : models) if (Boolean.TRUE.equals(Reflect.get(reminder, model))) return true;
        return false;
    }
}
