package dev.lsposed.fluidcloud;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewOutlineProvider;
import java.lang.reflect.Modifier;

/** Different R8 builds reuse the same class names for unrelated roles. Resolve each role separately. */
final class FlattenedPlugin {
    @FunctionalInterface interface Check {
        boolean matches(Class<?> type) throws ReflectiveOperationException;
    }

    static Class<?> find(ClassLoader loader, String first, String second, Check check)
            throws ReflectiveOperationException {
        return find(name -> Reflect.type(loader, name), first, second, check);
    }

    static Class<?> find(NativeCameraCard.Lookup lookup, String first, String second, Check check)
            throws ReflectiveOperationException {
        Class<?> found = null;
        for (String name : new String[]{first, second}) {
            Class<?> candidate;
            try {
                candidate = lookup.load(CapsulePluginContract.FLATTENED + name);
                if (!check.matches(candidate)) continue;
            } catch (ClassNotFoundException | NoSuchFieldException | NoSuchMethodException absent) {
                continue;
            }
            if (found != null && found != candidate)
                throw new NoSuchFieldException("Ambiguous plugin types " + first + "/" + second);
            found = candidate;
        }
        if (found == null) throw new NoSuchFieldException("Unsupported plugin types " + first + "/" + second);
        return found;
    }

    static Class<?> state(NativeCameraCard.Lookup lookup) throws ReflectiveOperationException {
        return find(lookup, "hk1", "ik1", type -> {
            var singleton = type.getDeclaredField("j");
            var cache = type.getDeclaredField("c");
            var blocked = cache.getType().getDeclaredField("c");
            return Modifier.isStatic(singleton.getModifiers()) && singleton.getType() == type
                    && Reflect.instance(cache) && Reflect.instance(blocked) && blocked.getType() == boolean.class;
        });
    }

    static Class<?> window(NativeCameraCard.Lookup lookup, Class<?> root) throws ReflectiveOperationException {
        return find(lookup, "ha1", "ia1", type -> {
            CapsulePluginContract.instanceField(type, root);
            return !Modifier.isStatic(Reflect.method(type, "a", void.class, boolean.class).getModifiers())
                    && !Modifier.isStatic(Reflect.method(type, "e", void.class).getModifiers());
        });
    }

    static Class<?> outline(NativeCameraCard.Lookup lookup) throws ReflectiveOperationException {
        return find(lookup, "ag1", "bg1", type -> ViewOutlineProvider.class.isAssignableFrom(type)
                && type.getDeclaredField("a").getType() == Rect.class
                && Reflect.instance(type.getDeclaredField("a")));
    }

    static Class<?> row(NativeCameraCard.Lookup lookup) throws ReflectiveOperationException {
        return find(lookup, "os1", "ps1", type -> type.getDeclaredField("a").getType() == String.class
                && type.getDeclaredField("b").getType() == String.class
                && type.getDeclaredField("c").getType() == View.class
                && type.getDeclaredField("d").getType() == type.getDeclaredField("e").getType());
    }

    private FlattenedPlugin() { }
}
