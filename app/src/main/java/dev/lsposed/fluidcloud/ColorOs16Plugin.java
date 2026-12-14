package dev.lsposed.fluidcloud;

import android.view.View;

/** Distinct ColorOS 16 Seedling layouts. Never select by OTA or by the presence of a short class name. */
final class ColorOs16Plugin {
    static final String CARD_ROOT = "u4.d";
    static final String CARD_WINDOW = "x4.h";
    static final String CARD_OUTLINE = "t5.i";
    static final String CAPSULE_MODEL = "m4.q";
    static final String CAPSULE_STATE = "h4.e";

    // The original container has a String in w. Its a5.h is a swipe helper, not the
    // second layout's live-alert repository. Keep capsule() specific to m4.q.
    static boolean originalCapsule(Class<?> container) {
        try {
            var key = container.getDeclaredField("w");
            var state = container.getDeclaredField("x");
            var owner = container.getDeclaredField("y");
            return Reflect.instance(key) && key.getType() == String.class
                    && Reflect.instance(state) && state.getType().isEnum() && state.getType().getName().equals("v4.e")
                    && Reflect.instance(owner) && owner.getType().getName().equals("a5.q");
        } catch (NoSuchFieldException missing) { return false; }
    }

    static Class<?> originalEntry(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> entry = Reflect.type(loader, "p4.a");
        Class<?> model = Reflect.type(loader, "p4.o");
        if (!model.isInterface() || !entry.isEnum()) throw new NoSuchFieldException("Native entry model");
        Reflect.method(model, "k", entry);
        Reflect.method(model, "getSourceType", Reflect.type(loader, "p4.q"));
        Reflect.method(model, "getKey", String.class);
        return entry;
    }

    static boolean capsule(Class<?> container) {
        try {
            return "m4.q".equals(container.getDeclaredField("w").getType().getName())
                    && CAPSULE_STATE.equals(container.getDeclaredField("v").getType().getName());
        } catch (NoSuchFieldException missing) { return false; }
    }

    static boolean cards(Class<?> card) {
        try {
            return card.getDeclaredField("r").getType() == View.class
                    && PluginClasses.has(card, void.class, Reflect.type(card.getClassLoader(), "t4.o"));
        } catch (ReflectiveOperationException missing) { return false; }
    }

    static Object state(Class<?> type, String name) throws NoSuchFieldException {
        if (!type.isEnum()) throw new NoSuchFieldException(type.getName() + " is not an enum");
        for (Object value : type.getEnumConstants())
            if (((Enum<?>) value).name().equals(name)) return value;
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    private ColorOs16Plugin() { }
}
