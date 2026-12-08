package dev.lsposed.fluidcloud;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The OEM RecyclerView remains the renderer; only its four-card presentation cap is removed. */
final class NativeNotificationCards {
    private final Method filter, present, manual;
    private final Method showing, refresh, view, deliver, reapply;
    private final Field current, state, listener, blocked, key, service, creator, actions, lifecycle, reminder, shape, config, configShape;
    private final Constructor<?> item, ui, refreshAction;
    private final FlattenedPresentation flattened;

    NativeNotificationCards(NativeCameraCard.Lookup lookup, Class<?> owner, boolean flat) throws ReflectiveOperationException {
        String prefix = "com.oplus.systemui.plugins.seedling.card.";
        String r8 = CapsulePluginContract.FLATTENED;
        filter = Reflect.method(owner, flat ? "u" : "i", ArrayList.class, List.class);
        present = Reflect.method(owner, flat ? "D" : "r", int.class, List.class);
        manual = Reflect.method(owner, flat ? "z" : "n", boolean.class);
        showing = Reflect.method(owner, flat ? "y" : "m", boolean.class);
        refresh = Reflect.method(owner, flat ? "A" : "o", void.class, boolean.class);
        Class<?> uiType = lookup.load(flat ? r8 + "kw" : prefix + "ui.model.k");
        Class<?> callback = lookup.load(flat ? r8 + "wk1" : prefix + "ui.view.c");
        var fields = flat ? CardFields.flattened(owner, uiType, callback) : CardFields.resolve(owner, uiType, callback);
        current = fields.current(); state = fields.state(); listener = fields.listener(); blocked = fields.blocked();
        deliver = Reflect.method(callback, flat ? "K" : "a", void.class, uiType);
        Class<?> model = lookup.load(flat ? r8 + "wp" : prefix + "data.model.a");
        key = Reflect.field(model, "a", String.class); service = Reflect.field(model, "x", String.class);
        creator = Reflect.field(model, "i", Object.class); actions = Reflect.field(model, "j", Object.class);
        lifecycle = Reflect.field(model, "l", flat ? actions.getType() : Object.class);
        reminder = Reflect.field(model, "d", boolean.class);
        view = Reflect.method(creator.getType(), flat ? "b" : "e", View.class);
        Class<?> itemType = lookup.load(flat ? r8 + "os1" : prefix + "ui.model.o");
        Class<?> action = lookup.load(flat ? r8 + "b1" : "com.oplus.systemui.livealert.classic.origin.a");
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
            configShape = Reflect.field(config.getType(), "n", int.class);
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
            if (data.size() <= 4 || !contains(feature, data)) return chain.proceed();
            return present(chain.getThisObject(), data);
        }));
    }

    private boolean contains(NotificationCloudFeature feature, List<?> models) {
        if (!feature.enabled()) return false;
        for (Object model : models) if (feature.store.get((String) Reflect.get(key, model)) != null) return true;
        return false;
    }
    int present(Object owner, List<?> models) throws ReflectiveOperationException {
        var visible = new ArrayList<Object>(); var views = new ArrayList<Object>();
        for (Object model : models) {
            View content = (View) Reflect.call(view, Reflect.get(creator, model));
            if (content == null) continue;
            views.add(row(model, content));
            visible.add(model);
        }
        List<?> previous = Reflect.get(current, owner) instanceof List<?> old ? old : List.of();
        boolean changed = !Boolean.TRUE.equals(Reflect.call(showing, owner))
                || !keys(previous).equals(keys(visible));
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
        if (flattened == null) {
            Reflect.call(reapply, refreshAction.newInstance(7, owner));
            return;
        }
        Object action = refreshAction.newInstance((byte) 22);
        flattened.refreshOwner().set(action, owner);
        if (Looper.myLooper() == Looper.getMainLooper()) Reflect.call(reapply, action);
        else new Handler(Looper.getMainLooper()).post(() -> Reflect.call(reapply, action));
    }
    private List<String> keys(List<?> models) {
        return models.stream().map(model -> (String) Reflect.get(key, model)).toList();
    }
    private boolean hasReminder(List<?> models) {
        for (Object model : models) if (Boolean.TRUE.equals(Reflect.get(reminder, model))) return true;
        return false;
    }
}
