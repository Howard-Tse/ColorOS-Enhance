package dev.lsposed.fluidcloud;

import android.graphics.Rect;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import java.lang.reflect.Field;

/** The full-screen card host is also referenced by its native card list. */
record CardPluginContract(Class<?> root, Class<?> window, Field windowRoot, Field capsuleRect,
                          Class<?> outline, boolean legacy, boolean flattened) {
    static CardPluginContract resolve(Class<?> list, Class<?> card, NativeCapsuleAppearance.Lookup lookup)
            throws ReflectiveOperationException {
        String views = NativeCameraCard.VIEWS;
        boolean alternate = ColorOs16Plugin.cards(card);
        Class<?> root;
        boolean legacy = alternate;
        boolean flattened = false;
        if (alternate) {
            root = lookup.load(ColorOs16Plugin.CARD_ROOT);
        } else {
            try {
                root = lookup.load(views + "e");
            } catch (ClassNotFoundException missing) {
                try {
                    root = lookup.load("i5.d");
                    legacy = true;
                } catch (ClassNotFoundException alsoMissing) {
                    Class<?> instant = lookup.load(views + "InstantContainer");
                    root = Reflect.uniqueField(list, field -> Reflect.instance(field)
                            && isCardRoot(field.getType(), list, instant)).getType();
                    flattened = root.getName().startsWith(CapsulePluginContract.FLATTENED);
                    if (!flattened) throw new NoSuchFieldException("Native card window family unavailable");
                }
            }
        }
        if (!FrameLayout.class.isAssignableFrom(root)) throw new NoSuchMethodException("Native card root type");
        Class<?> window = lookup.load(flattened ? CapsulePluginContract.FLATTENED + "ha1"
                : alternate ? ColorOs16Plugin.CARD_WINDOW : legacy ? "l5.h"
                : "com.oplus.systemui.plugins.seedling.card.window.i");
        Field windowRoot = flattened ? CapsulePluginContract.instanceField(window, root)
                : Reflect.field(window, legacy ? "f" : "g", root);
        Field anchor = flattened ? CapsulePluginContract.instanceField(root, Rect.class)
                : Reflect.field(root, alternate ? "r" : legacy ? "s" : "h", Rect.class);
        Class<?> outline = null;
        String outlineName = flattened ? CapsulePluginContract.FLATTENED + "ag1"
                : alternate ? ColorOs16Plugin.CARD_OUTLINE : legacy ? "j6.h" : "com.oplus.systemui.plugins.common.util.j";
        try {
            Class<?> candidate = lookup.load(outlineName);
            if (ViewOutlineProvider.class.isAssignableFrom(candidate)) outline = candidate;
        } catch (ClassNotFoundException missing) { /* Try the typed outline contract. */ }
        if (outline == null) outline = PluginClasses.outline(card);
        return new CardPluginContract(root, window, windowRoot, anchor, outline, legacy, flattened);
    }

    private static boolean isCardRoot(Class<?> type, Class<?> list, Class<?> instant) {
        if (!FrameLayout.class.isAssignableFrom(type)) return false;
        try {
            Reflect.method(type, "getCardContainer", list);
            Reflect.method(type, "getInstantContainer", instant);
            return true;
        } catch (NoSuchMethodException missing) {
            return false;
        }
    }
}
