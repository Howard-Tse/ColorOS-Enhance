package dev.lsposed.fluidcloud;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Controls the native idle timer that restores the first capsule after a swipe. */
final class NativeCapsuleAutoReturn {
    final Method select;
    private final Method cancel;
    private final Field timers, selected, candidates, candidateKey, urgent, callStyle;

    NativeCapsuleAutoReturn(Class<?> container) throws ReflectiveOperationException {
        var templates = ColorOs16Plugin.templates(container);
        boolean legacy = templates != null;
        boolean original = ColorOs16Plugin.originalCapsule(container);
        boolean flattened = CapsulePluginContract.flattened(container);
        ClassLoader loader = container.getClassLoader();
        Class<?> vm = flattened || legacy ? CapsulePluginContract.resolve(container, legacy, name -> Reflect.type(loader, name))
                .owner().getType() : Reflect.field(container, original ? "y" : "n", Object.class).getType();
        boolean u = !legacy && vm.getSimpleName().equals("u");
        Class<?> candidate = Reflect.type(container.getClassLoader(),
                flattened ? CapsulePluginContract.FLATTENED + "el"
                        : original ? "v4.a" : legacy ? templates.data + "a" : "com.oplus.systemui.plugins.seedling.capsule.data.model.a");
        timers = Reflect.field(vm, u ? "s" : "r", Object.class);
        cancel = Reflect.method(timers.getType(), legacy || original ? "a" : u ? "i" : "f", void.class, String.class);
        select = flattened ? Reflect.signature(vm, void.class, String.class, String.class, boolean.class, boolean.class)
                : Reflect.method(vm, "G", void.class, String.class, String.class, boolean.class, boolean.class);
        selected = Reflect.field(vm, u ? "n" : "m", String.class);
        candidates = Reflect.field(vm, u ? "m" : "l", List.class);
        candidateKey = Reflect.field(candidate, "a", String.class);
        urgent = Reflect.field(candidate, "e", boolean.class);
        callStyle = Reflect.field(candidate, "E", boolean.class);
    }

    boolean alreadySelected(Object model, String key) {
        return key.equals(Reflect.get(selected, model));
    }

    boolean keep(Object model, String key) {
        if (!alreadySelected(model, key)) return false;
        List<?> available = (List<?>) Reflect.get(candidates, model);
        if (available.isEmpty()) return false;
        Object first = available.getFirst();
        if (key.equals(Reflect.get(candidateKey, first)) || Boolean.TRUE.equals(Reflect.get(urgent, first))
                || Boolean.TRUE.equals(Reflect.get(callStyle, first))) return false;
        for (Object candidate : available) {
            if (key.equals(Reflect.get(candidateKey, candidate))) {
                Reflect.call(cancel, Reflect.get(timers, model), "seizeCapsule");
                return true;
            }
        }
        return false;
    }
}
