package dev.lsposed.fluidcloud;

import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Notification-owned input/candidate policy. Existing OEM candidates keep their native ordering and views. */
final class NativeNotificationControls {
    private final NotificationCloudFeature feature;
    private final ArrayList<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private final Method timeout;
    private final Method cardShowing;
    private final Field cardSingleton;
    private final Method autoCardClose, autoCardTransition;
    private final Field cardState;
    private final NativeNotificationCardTouch cardTouch;
    private int menuGeneration;

    @SuppressWarnings("unchecked")
    NativeNotificationControls(NotificationCloudFeature feature, NativeNotificationCloud cloud, View root,
            NotificationPluginRepository binding) throws ReflectiveOperationException {
        this.feature = feature; ClassLoader loader = root.getClass().getClassLoader();
        Class<?> container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        if (ColorOs16Plugin.originalCapsule(container)) {
            Class<?> owner = container.getDeclaredField("y").getType();
            Class<?> cardContainer = Reflect.type(loader, NativeCameraCard.VIEWS + "CardContainer");
            Class<?> card = Reflect.field(cardContainer, "m", Reflect.type(loader, "k5.j")).getType();
            Class<?> cardItem = Reflect.type(loader, "h5.o");
            cardSingleton = Reflect.uniqueField(card, f -> !Reflect.instance(f) && f.getType() == card);
            timeout = Reflect.method(card, "l", boolean.class, String.class);
            cardShowing = Reflect.method(card, "o", boolean.class);
            cardState = Reflect.field(card, "g", String.class);
            Class<?> transition = Reflect.type(loader, "k5.d");
            autoCardTransition = Reflect.method(card, "k", transition, card, boolean.class, cardItem, int.class);
            if (!java.lang.reflect.Modifier.isStatic(autoCardTransition.getModifiers()))
                throw new NoSuchMethodException("Native card transition");
            autoCardClose = Reflect.method(card, "f", boolean.class, String.class, transition);
            Method click = Reflect.method(owner, "p", void.class, String.class, boolean.class);
            Method expand = Reflect.method(owner, "w", void.class, String.class);
            Method normal = Reflect.method(owner, "v", void.class, String.class);
            installCapsuleControls(cloud, binding, click, expand, normal);
            ColorOs16NotificationCapacity.install(feature, loader, owner, card, hooks);
            try { installCardClick(cloud, loader, card, false); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                feature.failure("Native notification card click unavailable", unavailable);
            }
            cardTouch = installCardTouch(loader, cardContainer, cardItem);
            return;
        }
        if (CapsulePluginContract.flattened(container)) {
            String r8 = CapsulePluginContract.FLATTENED;
            Class<?> owner = CapsulePluginContract.resolve(container, false, name -> Reflect.type(loader, name))
                    .owner().getType();
            Class<?> cardContainer = Reflect.type(loader, "com.oplus.systemui.plugins.seedling.card.ui.view.CardContainer");
            Class<?> card = Reflect.field(cardContainer, "c", Reflect.type(loader, r8 + "vo")).getType();
            cardSingleton = Reflect.uniqueField(card, field -> !Reflect.instance(field) && field.getType() == card);
            timeout = Reflect.method(card, "w", boolean.class, String.class);
            cardShowing = Reflect.method(card, "y", boolean.class);
            Class<?> cardItem = FlattenedPlugin.row(name -> Reflect.type(loader, name));
            Method close = null, transition = null;
            Field currentState = null;
            try {
                Class<?> stateType = Reflect.type(loader, r8 + "so");
                currentState = Reflect.field(card, "h", String.class);
                transition = Reflect.method(card, "v", stateType, card, boolean.class, cardItem, int.class);
                if (!java.lang.reflect.Modifier.isStatic(transition.getModifiers()))
                    throw new NoSuchMethodException("card transition");
                close = Reflect.method(card, "q", boolean.class, String.class, stateType);
            } catch (ReflectiveOperationException unavailable) { /* Keep the native automatic expiry. */ }
            autoCardClose = close;
            autoCardTransition = transition;
            cardState = currentState;
            Method click = Reflect.method(owner, "C", void.class, String.class, boolean.class);
            Method expand = Reflect.method(owner, "J", void.class, String.class);
            Method normal = Reflect.method(owner, "I", void.class, owner, String.class);
            installCapsuleControls(cloud, binding, click, expand, normal);
            int start = hooks.size();
            try {
                new NativeNotificationCards(name -> Reflect.type(loader, name), card, true).install(feature, hooks);
                feature.module.info("Native notification card capacity installed");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                while (hooks.size() > start) hooks.removeLast().unhook();
                feature.module.error("Native notification card capacity unavailable", unavailable);
            }
            try { installCurrentCapsuleCapacity(loader, owner, binding.wrapped()); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                feature.failure("Native notification capsule capacity unavailable", unavailable);
            }
            try { installCardClick(cloud, loader, card, true); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                feature.failure("Native notification card click unavailable", unavailable);
            }
            cardTouch = installCardTouch(loader, cardContainer, cardItem);
            return;
        }
        Class<?> owner = Reflect.field(container, "n", Object.class).getType();
        Class<?> capsule = Reflect.type(loader, "com.oplus.systemui.plugins.seedling.capsule.data.model.a");
        Method update = Reflect.method(owner, "a", void.class, ArrayList.class);
        Method accepts = Reflect.method(owner, "H", boolean.class, capsule);
        Method state = Reflect.method(owner, "n", int.class, ArrayList.class);
        Method apply = Reflect.method(owner, "g", void.class, int.class, boolean.class);
        Method click = Reflect.method(owner, "p", void.class, String.class, boolean.class);
        Method expand = Reflect.method(owner, "w", void.class, String.class);
        Method normal = Reflect.method(owner, "v", void.class, owner, String.class);
        var fields = CapsuleFields.resolve(owner, Reflect.type(loader, "com.oplus.systemui.plugins.seedling.base.a"));
        Field candidateKey = Reflect.field(capsule, "a", String.class);
        Field controller = Reflect.field(capsule, "n", Reflect.type(loader, "com.oplus.systemui.plugins.seedling.capsule.data.model.d"));
        Class<?> repo = Reflect.type(loader, "com.oplus.systemui.plugins.seedling.capsule.data.repo.e");
        Class<?> wrapped = binding.wrapped();
        Field wrappedModel = Reflect.field(repo, "a", wrapped);
        Field repoOwner = Reflect.field(repo, "b", Reflect.type(loader, "com.oplus.systemui.plugins.seedling.capsule.data.repo.h"));
        Class<?> size = Reflect.type(loader, "com.oplus.systemui.plugins.livealert.lib.ViewSize");
        Object small = enumValue(size, "VIEW_SIZE_SM");
        Class<?> wrapper = Reflect.type(loader, "com.oplus.systemui.plugins.livealert.lib.h");
        Method view = Reflect.method(wrapped, "E", wrapper, size);
        Method callback = Reflect.method(wrapper, "m", void.class, Reflect.type(loader, "com.oplus.systemui.plugins.livealert.lib.i"));
        Constructor<?> handler = Reflect.type(loader, "com.heytap.log.appender.a").getDeclaredConstructor(Object.class, Object.class, Object.class, int.class);
        Object priority = Reflect.type(loader, "com.oplus.systemui.plugins.seedling.aod.a").getDeclaredConstructor(int.class).newInstance(1);
        Constructor<?> tie = Reflect.type(loader, "com.heytap.log.uploader.b").getDeclaredConstructor(int.class, Object.class);
        Comparator<Object> comparator = (Comparator<Object>) tie.newInstance(4, tie.newInstance(3, priority));
        Class<?> cardContainer = Reflect.type(loader, "com.oplus.systemui.plugins.seedling.card.ui.view.CardContainer");
        Class<?> card = Reflect.field(cardContainer, "b", Object.class).getType();
        NativeNotificationCards capacity = new NativeNotificationCards(name -> Reflect.type(loader, name), card, false);
        cardSingleton = Reflect.uniqueField(card, field -> java.lang.reflect.Modifier.isStatic(field.getModifiers()) && field.getType() == card);
        timeout = Reflect.method(card, "k", boolean.class, String.class);
        cardShowing = Reflect.method(card, "m", boolean.class);
        Method close = null, transition = null;
        Field currentState = null;
        try {
            String cardPackage = "com.oplus.systemui.plugins.seedling.card.";
            Class<?> cardItem = Reflect.type(loader, cardPackage + "ui.model.o");
            currentState = Reflect.uniqueField(card, f -> Reflect.instance(f) && f.getType() == String.class);
            transition = card.getDeclaredMethod("j", card, boolean.class, cardItem, int.class);
            if (!java.lang.reflect.Modifier.isStatic(transition.getModifiers())) throw new NoSuchMethodException("card transition");
            transition.setAccessible(true);
            close = Reflect.method(card, "e", boolean.class, String.class, transition.getReturnType());
        } catch (ReflectiveOperationException unavailable) { /* The automatic card still expires in ColorOS. */ }
        autoCardClose = close;
        autoCardTransition = transition;
        cardState = currentState;
        try {
            capacity.install(feature, hooks);
            hooks.add(feature.module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object instance = chain.getThisObject();
                List<?> input = (List<?>) chain.getArg(0);
                if (!feature.enabled() || feature.store.entries().isEmpty() || input.size() <= 4) return chain.proceed();
                boolean converted = false;
                for (Object item : input) if (feature.store.get((String) Reflect.get(candidateKey, item)) != null) { converted = true; break; }
                if (!converted) return chain.proceed();
                ArrayList<Object> next = new ArrayList<>();
                for (Object item : input) if (Boolean.TRUE.equals(Reflect.call(accepts, instance, item))) next.add(item);
                next.sort(comparator); // Same comparator as OEM, without the four-item truncation.
                for (Object item : next) {
                    Object control = Reflect.get(controller, item);
                    if (!repo.isInstance(control)) throw new IllegalStateException("Unexpected native capsule view controller");
                    Object base = Reflect.get(wrappedModel, control), nativeView = Reflect.call(view, base, small);
                    Object nativeAction = Reflect.get(fields.action(), instance);
                    if (nativeView != null) Reflect.call(callback, nativeView, nativeAction == null ? null
                            : handler.newInstance(Reflect.get(repoOwner, control), base, nativeAction, 2));
                }
                fields.list().set(instance, next);
                Reflect.call(apply, instance, Reflect.call(state, instance, next), fields.force().getBoolean(instance) && !fields.blocked().getBoolean(instance));
                fields.force().setBoolean(instance, false); return null;
            }));
            installCapsuleControls(cloud, binding, click, expand, normal);
            installCardClick(cloud, loader, card, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { close(); throw failure; }
        cardTouch = installCardTouch(loader, cardContainer, null);
    }

    private NativeNotificationCardTouch installCardTouch(ClassLoader loader, Class<?> container, Class<?> flatItem) {
        try {
            if (flatItem == null) return new NativeNotificationCardTouch(feature, loader);
            Class<?> cardView = Reflect.type(loader, NativeCameraCard.VIEWS + "CardView");
            Field item = Reflect.uniqueField(cardView, f -> Reflect.instance(f) && f.getType() == flatItem);
            return new NativeNotificationCardTouch(feature, container, cardView, flatItem, item.getName());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            feature.failure("Native notification card swipe callbacks unavailable", failure);
            return null;
        }
    }

    private void installCardClick(NativeNotificationCloud cloud, ClassLoader loader, Class<?> card, boolean flat)
            throws ReflectiveOperationException {
        String r8 = CapsulePluginContract.FLATTENED;
        boolean original = card.getName().equals("k5.j");
        Class<?> clickEvent = Reflect.type(loader, original ? "h5.c" : flat ? r8 + "jr" : "com.oplus.systemui.plugins.seedling.card.ui.model.c");
        Class<?> actionEvent = flat ? clickEvent.getSuperclass()
                : Reflect.type(loader, original ? "com.heytap.log.strategy.e" : "com.heytap.log.strategy.f");
        if (flat && (actionEvent == null || !actionEvent.getName().startsWith(r8)))
            throw new NoSuchMethodException("Native card event family");
        Class<?> cardItem = flat ? FlattenedPlugin.row(name -> Reflect.type(loader, name))
                : Reflect.type(loader, original ? "h5.o" : "com.oplus.systemui.plugins.seedling.card.ui.model.o");
        Field clickedItem = Reflect.uniqueField(clickEvent, f -> Reflect.instance(f) && f.getType() == cardItem);
        Field cardKey = Reflect.field(cardItem, "a", String.class);
        Method dispatch = Reflect.method(card, original ? "i" : flat ? "t" : "h", void.class, actionEvent);
        hooks.add(feature.module.hook(dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object event = chain.getArg(0);
            if (!feature.enabled() || !feature.unlocked() || !clickEvent.isInstance(event)) return chain.proceed();
            Object item = Reflect.get(clickedItem, event);
            String selected = (String) Reflect.get(cardKey, item);
            if (!feature.store.ready(selected)) return chain.proceed();
            var page = feature.expandedPage(selected);
            if (page != null) {
                if (page.historical() || !feature.canRenderExpandedPage(page)) return null;
                var member = page.member();
                var target = member.value().getNotification().contentIntent;
                if (target == null) return null;
                feature.armOpen(member.key(), target);
                return cloud.openFromNativeCard(selected, target, chain);
            }
            feature.armGroupOpen(selected);
            return chain.proceed();
        }));
    }

    @SuppressWarnings("unchecked")
    private void installCurrentCapsuleCapacity(ClassLoader loader, Class<?> owner, Class<?> wrapped)
            throws ReflectiveOperationException {
        String r8 = CapsulePluginContract.FLATTENED;
        Class<?> candidate = Reflect.type(loader, r8 + "el");
        Class<?> controller = Reflect.type(loader, r8 + "an");
        Class<?> handler = Reflect.type(loader, r8 + "cw0");
        Class<?> viewType = Reflect.type(loader, r8 + "rb0");
        Class<?> callbackType = Reflect.type(loader, r8 + "nc0");
        Class<?> viewSize = Reflect.type(loader, "com.oplus.systemui.plugins.livealert.lib.ViewSize");
        Class<?> callback = Reflect.type(loader, r8 + "f8");
        if (!callbackType.isAssignableFrom(callback)) throw new NoSuchMethodException("Capsule action");
        var fields = CapsuleFields.resolve(owner, handler);
        Method update = Reflect.method(owner, "O", void.class, ArrayList.class);
        Method accepts = Reflect.method(owner, "V", boolean.class, candidate);
        Method state = Reflect.method(owner, "A", int.class, ArrayList.class);
        Method apply = Reflect.method(owner, "q", void.class, int.class, boolean.class);
        Field key = Reflect.field(candidate, "a", String.class);
        Field candidateOwner = Reflect.field(candidate, "n", controller);
        Field source = Reflect.field(controller, "a", wrapped);
        Field repository = Reflect.field(controller, "b", Reflect.type(loader, r8 + "dn"));
        Method view = Reflect.method(wrapped, "C", viewType, viewSize);
        Method setCallback = Reflect.method(viewType, "i", void.class, callbackType);
        Object small = enumValue(viewSize, "VIEW_SIZE_SM");
        Constructor<?> callbackConstructor = callback.getDeclaredConstructor(byte.class);
        Field callbackHandler = Reflect.field(callback, "d", Object.class);
        Field callbackRepository = Reflect.field(callback, "e", Object.class);
        Field callbackSource = Reflect.field(callback, "f", Object.class);

        Class<?> tie = Reflect.type(loader, r8 + "h5");
        Constructor<?> comparatorConstructor = tie.getDeclaredConstructor(byte.class);
        Field lowerPriority = Reflect.field(tie, "b", Object.class);
        Object primary = Reflect.type(loader, r8 + "f4").getDeclaredConstructor(byte.class).newInstance((byte) 3);
        Object priority = comparatorConstructor.newInstance((byte) 3);
        Object order = comparatorConstructor.newInstance((byte) 4);
        lowerPriority.set(priority, primary);
        lowerPriority.set(order, priority);
        Comparator<Object> comparator = (Comparator<Object>) order;

        hooks.add(feature.module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            List<?> input = (List<?>) chain.getArg(0);
            if (!feature.enabled() || input.size() <= 4 || input.stream()
                    .noneMatch(item -> feature.store.get((String) Reflect.get(key, item)) != null)) return chain.proceed();
            Object instance = chain.getThisObject();
            var next = new ArrayList<>();
            for (Object item : input) if (Boolean.TRUE.equals(Reflect.call(accepts, instance, item))) next.add(item);
            next.sort(comparator);
            Object nativeAction = Reflect.get(fields.action(), instance);
            for (Object item : next) {
                Object itemController = Reflect.get(candidateOwner, item);
                Object model = Reflect.get(source, itemController);
                Object nativeView = Reflect.call(view, model, small);
                if (nativeView == null) continue;
                Object action = nativeAction == null ? null : callbackConstructor.newInstance((byte) 6);
                if (action != null) {
                    callbackHandler.set(action, nativeAction);
                    callbackRepository.set(action, Reflect.get(repository, itemController));
                    callbackSource.set(action, model);
                }
                Reflect.call(setCallback, nativeView, action);
            }
            fields.list().set(instance, next);
            Reflect.call(apply, instance, Reflect.call(state, instance, next),
                    fields.force().getBoolean(instance) && !fields.blocked().getBoolean(instance));
            fields.force().setBoolean(instance, false);
            return null;
        }));
    }

    private void installCapsuleControls(NativeNotificationCloud cloud, NotificationPluginRepository binding,
                                        Method click, Method expand, Method normal)
            throws ReflectiveOperationException {
        Class<?> interactor = binding.singleton().getType();
        Method dismiss = Reflect.method(interactor, "b", void.class, binding.wrapped(), boolean.class);
        Method key = Reflect.method(binding.wrapped(), "getKey", String.class);
        boolean directInstance = binding.wrapped().getName().equals("o5.j");
        if (directInstance && java.lang.reflect.Modifier.isStatic(normal.getModifiers()))
            throw new NoSuchMethodException("Native capsule click receiver");
        Field source = directInstance ? Reflect.field(binding.wrapped(), "a",
                Reflect.type(binding.wrapped().getClassLoader(), "p4.o")) : null;
        int start = hooks.size();
        try {
            hooks.add(feature.module.hook(click).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                String selected = (String) chain.getArg(0);
                if (!feature.enabled() || !feature.unlocked() || feature.store.get(selected) == null
                        || directInstance && (!feature.store.ready(selected) || Boolean.TRUE.equals(chain.getArg(1))))
                    return chain.proceed();
                if (feature.rules().directOpen() && feature.store.get(selected).value().getNotification().contentIntent != null) {
                    feature.armGroupOpen(selected);
                    if (directInstance) Reflect.call(normal, chain.getThisObject(), selected);
                    else Reflect.call(normal, null, chain.getThisObject(), selected);
                } else Reflect.call(expand, chain.getThisObject(), selected);
                return null;
            }));
            hooks.add(feature.module.hook(dismiss).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                String selected = (String) Reflect.call(key, chain.getArg(0));
                if (!feature.enabled() || feature.store.get(selected) == null) return chain.proceed();
                if (source != null && !cloud.owns(selected, Reflect.get(source, chain.getArg(0))))
                    return chain.proceed();
                // The synthetic model is owned by the active Android notification, not the OEM timeout.
                return null;
            }));
        } catch (RuntimeException | LinkageError error) {
            while (hooks.size() > start) hooks.removeLast().unhook();
            throw error;
        }
    }

    record CapsuleFields(Field list, Field force, Field blocked, Field action) {
        static CapsuleFields resolve(Class<?> owner, Class<?> handler) throws NoSuchFieldException {
            try { return bind(owner, handler, "g", "y", "j", "E"); }
            catch (NoSuchFieldException oldLayoutAbsent) { return bind(owner, handler, "h", "z", "k", "F"); }
        }

        private static CapsuleFields bind(Class<?> owner, Class<?> handler, String list, String force,
                                          String blocked, String action) throws NoSuchFieldException {
            return new CapsuleFields(Reflect.field(owner, list, ArrayList.class), Reflect.field(owner, force, boolean.class),
                    Reflect.field(owner, blocked, boolean.class), Reflect.field(owner, action, handler));
        }
    }

    boolean holds(String selected) { return cardTouch != null && cardTouch.holds(selected); }
    @SuppressWarnings({"unchecked", "rawtypes"}) private static Object enumValue(Class<?> type, String name) { return Enum.valueOf((Class) type, name); }
    void closeCard(Runnable continuation) {
        int generation = ++menuGeneration;
        Object card = Reflect.get(cardSingleton, null);
        if (card != null && Boolean.TRUE.equals(Reflect.call(cardShowing, card))) {
            boolean closed = Boolean.TRUE.equals(Reflect.call(timeout, card, "EVENT_CARD_TOUCH_OUT"));
            if (!closed && autoCardClose != null && "CARD_STATE_AUTO".equals(Reflect.get(cardState, card))) {
                // An explicit menu action may leave the automatic card before its native timer ends.
                Object transition = Reflect.call(autoCardTransition, null, card, false, null, 15);
                Reflect.call(autoCardClose, card, "EVENT_CARD_TOUCH_OUT", transition);
            }
        }
        afterCardClosed(generation, continuation, 0);
    }
    private void afterCardClosed(int generation, Runnable continuation, int attempt) {
        if (generation != menuGeneration || !feature.enabled() || !feature.unlocked()) return;
        Object card = Reflect.get(cardSingleton, null);
        if (card == null || !Boolean.TRUE.equals(Reflect.call(cardShowing, card))) { continuation.run(); return; }
        if (attempt < 40) feature.main.postDelayed(() -> afterCardClosed(generation, continuation, attempt + 1), 20);
    }
    void close() {
        menuGeneration++;
        if (cardTouch != null) cardTouch.close();
        for (var hook : hooks) hook.unhook();
        hooks.clear();
    }
}
