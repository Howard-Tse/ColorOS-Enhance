package dev.lsposed.fluidcloud;

import android.view.View;

/** Distinct ColorOS 16 Seedling layouts. Never select by OTA or by the presence of a short class name. */
final class ColorOs16Plugin {
    static final String CARD_ROOT = "u4.d";
    static final String CARD_WINDOW = "x4.h";
    static final String CARD_OUTLINE = "t5.i";
    static final String CAPSULE_MODEL = "m4.q";
    static final String CAPSULE_STATE = "h4.e";

    // Both use x3.a entries and k3.b notification templates. The same plugin
    // version can ship either set of classes, including unrelated namesakes.
    enum Templates {
        STANDARD(new Slots("u", "v", "w"), "m4.", "h4.", "k4.", "a5.", "w4.j", "t4."),
        PAD(new Slots("v", "w", "x"), "i4.", "d4.", "g4.", "w4.", "s4.j", "p4.");

        record Slots(String key, String state, String owner) { }
        final Slots slots;
        final String vm, data, ui, repository, card, rows;

        Templates(Slots slots, String vm, String data, String ui, String repository, String card, String rows) {
            this.slots = slots;
            this.vm = vm;
            this.data = data;
            this.ui = ui;
            this.repository = repository;
            this.card = card;
            this.rows = rows;
        }
    }

    static Templates templates(Class<?> container) {
        if (capsule(container)) return Templates.STANDARD;
        Templates pad = Templates.PAD;
        try {
            var key = container.getDeclaredField(pad.slots.key());
            var state = container.getDeclaredField(pad.slots.state());
            var owner = container.getDeclaredField(pad.slots.owner());
            if (!Reflect.instance(key) || key.getType() != String.class
                    || !Reflect.instance(state) || !state.getType().isEnum()
                    || !state.getType().getName().equals(pad.data + "e")
                    || !Reflect.instance(owner) || !owner.getType().getName().equals(pad.vm + "q"))
                return null;
            Class<?> ui = Reflect.type(container.getClassLoader(), pad.ui + "f");
            var bind = container.getDeclaredMethod("i", ui, boolean.class);
            return bind.getReturnType() == void.class && !java.lang.reflect.Modifier.isStatic(bind.getModifiers())
                    && Reflect.instance(Reflect.field(ui, "c", state.getType())) ? pad : null;
        } catch (ReflectiveOperationException missing) { return null; }
    }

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
            var slots = Templates.STANDARD.slots;
            return CAPSULE_MODEL.equals(container.getDeclaredField(slots.owner()).getType().getName())
                    && CAPSULE_STATE.equals(container.getDeclaredField(slots.state()).getType().getName());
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
