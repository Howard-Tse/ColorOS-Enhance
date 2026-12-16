package dev.howard.colorosenhance.icons;

import java.util.List;

/** Import targets are independent of the states shown in the preview grid. */
public final class IconParts {
    private IconParts() {}
    private static final List<String> BODY = List.of("shell", "fill");
    private static final List<String> CHARGING = List.of("shell", "fill", "bolt");
    private static final List<String> MAIN = List.of("main");
    private static final List<String> LINK = List.of("main", "arrows");
    private static final List<String> POWER = List.of("main", "shell", "fill", "arrows");
    private static final List<String> BT_SHARED = List.of("main", "headset", "arrows", "shell", "fill");

    public static boolean layered(String slot) {
        return "battery".equals(slot) || "bluetooth".equals(slot);
    }

    public static List<String> parts(String slot, String state) {
        if ("battery".equals(slot)) return switch (state) {
            case "charging", "full", "paused" -> CHARGING;
            default -> BODY;
        };
        if (!"bluetooth".equals(slot)) return List.of();
        return switch (state) {
            case "idle" -> MAIN;
            case "device_power", "headphones_power" -> POWER;
            default -> LINK;
        };
    }

    public static boolean accepts(String slot, String key) {
        if (SpeedStyle.slot(slot) || "dynamic_info".equals(slot)) return false;
        if (!layered(slot)) return IconStyles.states(slot).contains(key);
        int dot = key.indexOf('.');
        if (dot < 0) return ("battery".equals(slot) ? CHARGING : BT_SHARED).contains(key);
        String state = key.substring(0, dot);
        String part = key.substring(dot + 1);
        return IconStyles.states(slot).contains(state) && parts(slot, state).contains(part) && !part.equals("bolt");
    }

    static boolean obsolete(String slot, String key) {
        return switch (slot) {
            case "bluetooth" -> key.equals("default") || IconStyles.states(slot).contains(key);
            case "battery" -> IconStyles.states(slot).contains(key);
            case "dynamic_info", "network_speed", "networkspeed" -> key.equals("default");
            default -> false;
        };
    }

    public static boolean headset(IconStyles styles, String state) {
        return styles.bluetooth().headphones() && (state.equals("headphones") || state.equals("headphones_power"));
    }

    public static String sharedKey(IconStyles styles, String slot, String state, String part) {
        return slot.equals("bluetooth") && part.equals("main") && headset(styles, state) ? "headset" : part;
    }

    public static IconStyles.Image resolve(IconStyles styles, String slot, String state, String part) {
        if (styles.images().isEmpty()) return null;
        if (!part.equals("bolt")) {
            var exact = styles.image(slot, state + "." + part);
            if (exact != null) return exact;
            if ("battery".equals(slot) && "full".equals(state)) {
                var charging = styles.image(slot, "charging." + part);
                if (charging != null) return charging;
            }
        }
        return styles.image(slot, sharedKey(styles, slot, state, part));
    }

    // An arrow has no place beside an accessory gauge. A hidden part should
    // neither promote a stock state to a custom icon nor start a pulse timer.
    public static boolean visible(IconStyles styles, String slot, String state, String part) {
        if (!slot.equals("bluetooth") || part.equals("main")) return true;
        boolean gauge = state.endsWith("_power") && styles.bluetooth().battery();
        return part.equals("arrows") ? !gauge && !headset(styles, state) && styles.bluetooth().arrows() : gauge;
    }

    public static boolean custom(IconStyles styles, String slot, String state) {
        if (styles.images().isEmpty()) return false;
        for (String part : parts(slot, state)) {
            if (visible(styles, slot, state, part) && resolve(styles, slot, state, part) != null) return true;
        }
        return false;
    }

    public static boolean compose(IconStyles styles, String slot, String state) {
        return styles.style(slot).ios() || custom(styles, slot, state);
    }

    public static boolean pulse(IconStyles styles) {
        return styles.bluetooth().arrows() && styles.bluetooth().animate() && compose(styles, "bluetooth", "transfer");
    }
}
