package dev.lsposed.fluidcloud;

import android.graphics.drawable.Drawable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** Native ULE material caches its shader size independently of Drawable bounds. */
final class NativeCardMaterial {
    private static final List<String> GLASS_RENDERERS = List.of("t7.f0", "s7.f0", "a8.f0");
    private static final Set<String> REMOTE_RENDERERS = Set.of("p6.c", "x6.c");
    private static final Set<String> SIZE_PAIRS = Set.of("z9.l", "y9.l", "ga.l");
    record Size(float width, float height) { }
    record Contract(Field size, Method width, Method height, Method resize) {
        Size read(Drawable drawable) {
            Object pair = Reflect.get(size, drawable);
            return new Size(((Number) Reflect.call(width, pair)).floatValue(),
                    ((Number) Reflect.call(height, pair)).floatValue());
        }
        void write(Drawable drawable, Size value) {
            Reflect.call(resize, drawable, value.width(), value.height(), 0f, 0f);
        }
    }
    private record Owned(Contract contract, Size nativeSize, Size appliedSize) { }
    private final WeakHashMap<Drawable, Owned> sizes = new WeakHashMap<>();
    private final java.util.function.Function<Class<?>, Contract> lookup;
    private static final ClassValue<Contract> CONTRACTS = new ClassValue<>() {
        @Override protected Contract computeValue(Class<?> type) {
            if (!Drawable.class.isAssignableFrom(type)) return null;
            try {
                String name = type.getName();
                if (GLASS_RENDERERS.contains(name) || REMOTE_RENDERERS.contains(name)) {
                    // RemoteViews can keep its drawable name while changing the size pair.
                    Class<?> pair = Reflect.field(type, "c", Object.class).getType();
                    if (SIZE_PAIRS.contains(pair.getName())) return resolve(type, pair);
                }
                return discover(type);
            }
            catch (ReflectiveOperationException | TypeNotPresentException | LinkageError unavailable) { return null; }
        }
    };
    NativeCardMaterial() { this(CONTRACTS::get); }
    NativeCardMaterial(java.util.function.Function<Class<?>, Contract> lookup) { this.lookup = lookup; }
    static Class<?> sdkLightType(ClassLoader sdk) throws NoSuchMethodException {
        for (String name : GLASS_RENDERERS) {
            try {
                Class<?> type = Reflect.type(sdk, name);
                if (CONTRACTS.get(type) != null) return type;
            } catch (ClassNotFoundException | LinkageError ignored) { }
        }
        throw new NoSuchMethodException("Seedling light drawable");
    }
    static Contract resolve(Class<?> drawableType, Class<?> pairType) throws ReflectiveOperationException {
        if (!Drawable.class.isAssignableFrom(drawableType)) throw new NoSuchMethodException("Native material type");
        return new Contract(Reflect.field(drawableType, "c", pairType),
                Reflect.method(pairType, "a", Object.class), Reflect.method(pairType, "b", Object.class),
                Reflect.method(drawableType, "d", void.class, float.class, float.class, float.class, float.class));
    }

    static Contract discover(Class<?> drawableType) throws ReflectiveOperationException {
        // Some Seedling updates reroute through a renamed drawable or pair.
        // Require the full shader contract before modifying a decoration.
        Reflect.method(drawableType, "draw", void.class, android.graphics.Canvas.class);
        Reflect.method(drawableType, "f", void.class, int.class, Float.class, Float.class);
        Field shader = Reflect.field(drawableType, "b", Object.class);
        Reflect.method(drawableType, "b", shader.getType());
        Reflect.uniqueField(shader.getType(), field -> Reflect.instance(field)
                && field.getType() == android.graphics.RuntimeShader.class);
        Field size = Reflect.field(drawableType, "c", Object.class);
        if (!(size.getGenericType() instanceof ParameterizedType pair)
                || !java.util.Arrays.equals(pair.getActualTypeArguments(), new Type[]{Float.class, Float.class}))
            throw new NoSuchFieldException("Seedling shader size pair");
        return resolve(drawableType, size.getType());
    }
    void resize(Drawable drawable, int width, int height) {
        if (drawable == null || width <= 0 || height <= 0) return;
        Contract contract = lookup.apply(drawable.getClass());
        if (contract == null) return;
        Size current = contract.read(drawable), target = new Size(width, height);
        if (current.equals(target)) return; // never invalidate a settled native card
        Owned previous = sizes.get(drawable);
        Size nativeSize = previous != null && current.equals(previous.appliedSize()) ? previous.nativeSize() : current;
        contract.write(drawable, target);
        sizes.put(drawable, new Owned(contract, nativeSize, target));
    }
    void restore(Drawable drawable) {
        Owned owned = sizes.remove(drawable);
        if (owned != null && owned.contract().read(drawable).equals(owned.appliedSize()))
            owned.contract().write(drawable, owned.nativeSize());
    }
    void restore() { for (Drawable drawable : new ArrayList<>(sizes.keySet())) if (drawable != null) restore(drawable); }
}
