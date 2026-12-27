package dev.lsposed.fluidcloud;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Members shared by capsule appearance, input and selection in the native plugin. */
record CapsulePluginContract(Field state, Field key, Field owner, Method bind) {
    static final String CONTENT_STATE = "com.oplus.systemui.plugins.seedling.capsule.data.model.ContentState";
    static final String FLATTENED = "com.oplus.systemui.plugins.r8.";
    private static final String ACTIONS = "com.oplus.systemui.plugins.seedling.capsule.ui.model.";

    static boolean flattened(Class<?> container) {
        try {
            return container.getDeclaredMethod("getController").getReturnType().getName().startsWith(FLATTENED)
                    && layoutState(container).getType().isEnum();
        } catch (NoSuchMethodException | NoSuchFieldException missing) {
            return false;
        }
    }

    static CapsulePluginContract resolve(Class<?> container, boolean legacy,
                                         NativeCapsuleAppearance.Lookup lookup) throws ReflectiveOperationException {
        var templates = ColorOs16Plugin.templates(container);
        boolean flattened = flattened(container);
        Field owner = flattened ? instanceField(container, dispatch(lookup.load(FLATTENED + "wj"), container).getDeclaringClass())
                : templates != null ? Reflect.field(container, templates.slots.owner(), lookup.load(templates.vm + "q"))
                : Reflect.field(container, legacy ? "y" : "n", Object.class);
        return new CapsulePluginContract(state(container, legacy), key(container, legacy), owner,
                bind(container, legacy, lookup));
    }

    static Field state(Class<?> container, boolean legacy) throws NoSuchFieldException {
        if (flattened(container)) return layoutState(container);
        var templates = ColorOs16Plugin.templates(container);
        return Reflect.field(container, templates != null ? templates.slots.state() : legacy ? "x" : "m", Enum.class);
    }

    static Field key(Class<?> container, boolean legacy) throws NoSuchFieldException {
        if (flattened(container)) return instanceField(container, String.class);
        var templates = ColorOs16Plugin.templates(container);
        return Reflect.field(container, templates != null ? templates.slots.key() : legacy ? "w" : "l", String.class);
    }

    private static Field layoutState(Class<?> container) throws NoSuchFieldException {
        return Reflect.uniqueField(container, field -> Reflect.instance(field)
                && field.getType().getName().equals(CONTENT_STATE));
    }

    static Method bind(Class<?> container, boolean legacy, NativeCapsuleAppearance.Lookup lookup)
            throws ReflectiveOperationException {
        if (flattened(container)) {
            Class<?> state = state(container, legacy).getType();
            return Reflect.uniqueMethod(container, method -> method.getReturnType() == void.class
                    && !java.lang.reflect.Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 2
                    && method.getParameterTypes()[1] == boolean.class
                    && hasState(method.getParameterTypes()[0], state));
        }
        var templates = ColorOs16Plugin.templates(container);
        Class<?> ui = lookup.load(templates != null ? templates.ui + "f" : legacy ? "y4.f" : ACTIONS + "f");
        return Reflect.method(container, templates != null || legacy ? "i" : "h", void.class, ui, boolean.class);
    }

    static Method dispatch(Class<?> tap, Class<?> container) throws NoSuchFieldException, NoSuchMethodException {
        Class<?> event = tap.getSuperclass();
        Field owner = Reflect.uniqueField(container, field -> Reflect.instance(field)
                && PluginClasses.has(field.getType(), void.class, event));
        return Reflect.signature(owner.getType(), void.class, event);
    }

    static Field instanceField(Class<?> owner, Class<?> type) throws NoSuchFieldException {
        // Fields in flattened plugin classes belong to the concrete owner. A framework
        // superclass can independently declare the same type (for example View's Rect).
        Field match = null;
        for (Field field : owner.getDeclaredFields()) {
            if (field.isSynthetic() || !Reflect.instance(field) || field.getType() != type) continue;
            if (match != null) throw new NoSuchFieldException("Ambiguous declared field in " + owner.getName());
            match = field;
        }
        if (match == null) throw new NoSuchFieldException("No matching declared field in " + owner.getName());
        match.setAccessible(true);
        return match;
    }

    private static boolean hasState(Class<?> type, Class<?> state) {
        try {
            instanceField(type, state);
            return true;
        } catch (NoSuchFieldException missing) {
            return false;
        }
    }
}
