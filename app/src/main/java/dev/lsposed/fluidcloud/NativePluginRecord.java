package dev.lsposed.fluidcloud;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;

/** Allocates native data records whose initialization was inlined by R8. */
interface NativePluginRecord {
    Object create() throws ReflectiveOperationException;

    static NativePluginRecord bind(Class<?> type, Field... members) throws ReflectiveOperationException {
        if (!Modifier.isFinal(type.getModifiers())) throw new NoSuchFieldException(type.getName());
        Set<Field> expected = Set.of(members);
        Set<Field> actual = new HashSet<>();
        for (Class<?> owner = type; owner != Object.class; owner = owner.getSuperclass())
            for (Field field : owner.getDeclaredFields())
                if (Reflect.instance(field)) actual.add(field);
        if (!actual.equals(expected)) throw new NoSuchFieldException(type.getName());
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor::newInstance;
        } catch (NoSuchMethodException inlined) {
            // The call site initializes every field that differs from the JVM default.
            Class<?> allocator = Class.forName("sun.misc.Unsafe", false, null);
            Object instance = Reflect.field(allocator, "theUnsafe", allocator).get(null);
            Method allocate = Reflect.method(allocator, "allocateInstance", Object.class, Class.class);
            return () -> allocate.invoke(instance, type);
        }
    }
}
