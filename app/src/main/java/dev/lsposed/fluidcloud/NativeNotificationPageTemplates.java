package dev.lsposed.fluidcloud;

import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Builds adjacent pages with the same template factory, theme and action dispatcher as this native row. */
final class NativeNotificationPageTemplates {
    private record Recipe(Object factory, Object style, Bundle args) { }
    record Template(Object model, Object wrapper, Object template, View view) { }
    private final Map<Object, Recipe> recipes = Collections.synchronizedMap(new WeakHashMap<>());
    private final Method create, root, launch, configure, dispose, rebind;
    private final Field originalTemplate, size, callback, configuration;
    private final Constructor<?> wrapper;
    private final FlattenedWrapper flattened;
    private final XposedInterface.HookHandle capture;

    NativeNotificationPageTemplates(NotificationCloudFeature feature, ClassLoader loader, boolean flat)
            throws ReflectiveOperationException {
        String prefix = "com.oplus.systemui.plugins.";
        String r8 = CapsulePluginContract.FLATTENED;
        Class<?> data = Reflect.type(loader, flat ? r8 + "yi0" : prefix + "shared.api.d");
        Class<?> style = Reflect.type(loader, prefix + "shared.api.LiveAlertStyle");
        Class<?> template = Reflect.type(loader, prefix + (flat ? "shared.template.wrapper.impl.k"
                : "shared.template.wrapper.impl.u"));
        Class<?> factory = Reflect.type(loader, flat ? r8 + "f8" : "com.heytap.log.appender.a");
        create = Reflect.signature(factory, template, style, data, Bundle.class);
        root = Reflect.method(template, flat ? "m" : "k", FrameLayout.class);
        rebind = Reflect.method(template, flat ? "r" : "o", void.class, data);
        dispose = Reflect.method(template, flat ? "j" : "h", void.class);
        Class<?> type = Reflect.type(loader, flat ? r8 + "by0" : "com.oplus.systemui.livealert.notification.origin.e");
        Class<?> model = Reflect.type(loader, flat ? r8 + "ix0" : "com.oplus.systemui.livealert.notification.origin.d");
        Class<?> viewSize = Reflect.type(loader, prefix + "livealert.lib.ViewSize");
        Class<?> listener = Reflect.type(loader, flat ? r8 + "nc0" : prefix + "livealert.lib.i");
        wrapper = flat ? null : type.getDeclaredConstructor(model, template, viewSize);
        originalTemplate = Reflect.field(type, "c", template);
        size = Reflect.field(type, "d", viewSize);
        callback = Reflect.field(type, "e", listener);
        configuration = Reflect.field(type, "f", Bundle.class);
        launch = Reflect.method(type, flat ? "i" : "m", void.class, listener);
        configure = Reflect.method(type, flat ? "o" : "p", void.class, Bundle.class);
        flattened = flat ? FlattenedWrapper.bind(type, model, originalTemplate, size, callback, configuration, loader) : null;
        capture = feature.module.hook(create).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (result != null && feature.enabled() && switch (((Enum<?>) chain.getArg(0)).name()) {
                case "NOTIFICATION_CARD", "NORMAL_CARD", "NOTIFICATION_MINI_CARD" -> true;
                default -> false;
            })
                recipes.put(result, new Recipe(chain.getThisObject(), chain.getArg(0), new Bundle((Bundle) chain.getArg(2))));
            return result;
        });
    }
    private record FlattenedWrapper(NativePluginRecord allocate, Field scopes, Field source, Field template, Field size,
                                    Field configuration, Field attach, Constructor<?> observer, Field observerOwner) {
        static FlattenedWrapper bind(Class<?> type, Class<?> model, Field template, Field size, Field callback,
                                     Field config, ClassLoader loader) throws ReflectiveOperationException {
            Field scopes = Reflect.field(type, "a", LinkedHashSet.class);
            Field source = Reflect.field(type, "b", model);
            Class<?> observerType = Reflect.type(loader, CapsulePluginContract.FLATTENED + "j3");
            Field attach = Reflect.field(type, "j", observerType);
            NativePluginRecord allocate = NativePluginRecord.bind(type, scopes, source, template, size, callback, config,
                    Reflect.field(type, "g", boolean.class), Reflect.field(type, "h", boolean.class),
                    Reflect.field(type, "i", boolean.class), attach);
            return new FlattenedWrapper(allocate, scopes, source, template, size, config, attach,
                    observerType.getDeclaredConstructor(byte.class), Reflect.field(observerType, "d", Object.class));
        }
        Object create(Object model, Object nativeTemplate, Object nativeSize) throws ReflectiveOperationException {
            Object viewWrapper = allocate.create();
            scopes.set(viewWrapper, new LinkedHashSet<>());
            source.set(viewWrapper, model);
            template.set(viewWrapper, nativeTemplate);
            size.set(viewWrapper, nativeSize);
            configuration.set(viewWrapper, new Bundle());
            Object listener = observer.newInstance((byte) 6);
            observerOwner.set(listener, viewWrapper);
            attach.set(viewWrapper, listener);
            return viewWrapper;
        }
    }

    Object prototype(List<?> wrappers, View actual) {
        for (Object candidate : wrappers) {
            Object template = Reflect.get(originalTemplate, candidate);
            if (recipes.containsKey(template) && Reflect.call(root, template) == actual) return candidate;
        }
        return null;
    }
    Template inflate(Object prototype, Object model, Object data) throws ReflectiveOperationException {
        Recipe recipe = recipes.get(Reflect.get(originalTemplate, prototype));
        if (recipe == null) throw new IllegalStateException("Missing native page template");
        Object template = Reflect.call(create, recipe.factory(), recipe.style(), data, new Bundle(recipe.args()));
        if (template == null) throw new IllegalStateException("Empty native page template");
        try {
            Object nativeSize = Reflect.get(size, prototype);
            Object bound = flattened == null ? wrapper.newInstance(model, template, nativeSize)
                    : flattened.create(model, template, nativeSize);
            Reflect.call(launch, bound, Reflect.get(callback, prototype));
            Reflect.call(configure, bound, new Bundle((Bundle) Reflect.get(configuration, prototype)));
            return new Template(model, bound, template, (View) Reflect.call(root, template));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Reflect.call(dispose, template);
            throw failure;
        }
    }
    void update(Template page, Object data) { Reflect.call(rebind, page.template(), data); }
    void release(Template page) {
        Reflect.call(launch, page.wrapper(), new Object[]{null});
        Reflect.call(dispose, page.template());
    }
    void close() { capture.unhook(); recipes.clear(); }
}
