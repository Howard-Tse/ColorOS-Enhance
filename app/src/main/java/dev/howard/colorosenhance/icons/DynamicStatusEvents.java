package dev.howard.colorosenhance.icons;

import android.graphics.drawable.Drawable;
import android.view.View;
import java.util.*;

/** Only accepted system events are mapped. A rule is never a second physical status bar slot. */
public final class DynamicStatusEvents {
    public static final String GROUP = "dynamic_info";
    public static final String VOICE = "event.privacy_noise";
    static final String MANAGER = "com.coloros.phonemanager";
    private static final List<String> KEYS = List.of(VOICE);

    private DynamicStatusEvents() {}
    public static List<String> keys() { return KEYS; }

    static String identify(String owner, int type, String slot) {
        return MANAGER.equals(owner) && type == 2 && "privacy_noise".equals(slot) ? VOICE : null;
    }

    // The repository drops the event's slot. The mapper does pass the original drawable to
    // both the transient tip and the icon. Do not use the localized description or a last-event flag.
    private static final Map<Drawable,String> sources = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View,String> bindings = new WeakHashMap<>(); // main thread only

    static void remember(Drawable drawable, String key) {
        if (drawable == null) return;
        if (key == null) sources.remove(drawable);
        else sources.put(drawable,key);
    }

    static String resolve(Object model) {
        Object source = IconReflection.read(model, "getIconSource");
        Object drawable = IconReflection.read(source, "getIconDrawable");
        return drawable instanceof Drawable d ? sources.get(d) : null;
    }

    static String bind(View view, String slot, String event) {
        if (!GROUP.equals(slot) || event == null) {
            bindings.remove(view);
            return slot;
        }
        bindings.put(view, event);
        return event;
    }

    static boolean matches(View view, String slot, Set<String> rules) {
        if (!GROUP.equals(slot)) return false;
        String key = bindings.get(view);
        return key != null && rules.contains(key);
    }
    static String artwork(View view, String slot) {
        return GROUP.equals(slot) ? bindings.getOrDefault(view, slot) : slot;
    }
    static boolean isTip(View view) {
        var parent = view.getParent();
        return parent != null && parent.getClass().getName().equals(
                "com.oplus.systemui.statusbar.phone.dynamic.DynamicContentLayout");
    }

    static boolean suppressTip(StatusIconConfig cfg, String slot, String key) {
        return cfg.enabled() && slot != null && (cfg.display(slot) != 0
                || GROUP.equals(slot) && key != null && cfg.display(key) != 0);
    }
}
