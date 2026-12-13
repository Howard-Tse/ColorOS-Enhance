package dev.howard.colorosenhance.icons;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Status bar display preferences, independent of the icon artwork preset and network route. */
public record MobileDisplay(int source, String panel, String lock, boolean keepPrompts) {
    public static final String SOURCE = "signal_source", PANEL = "carrier_panel", LOCK = "carrier_lock",
            PROMPTS = "carrier_keep_prompts";
    public static final List<String> SOURCES = List.of("跟随系统", "卡 1", "卡 2", "默认拨号卡", "默认上网卡");
    public static final List<String> KEYS = List.of(SOURCE, PANEL, LOCK, PROMPTS);
    static final MobileDisplay DEFAULT = new MobileDisplay(0, "", "", true);

    public static boolean valid(String key, Object value) {
        if (SOURCE.equals(key)) return value instanceof Integer n && n >= 0 && n < SOURCES.size();
        if (PROMPTS.equals(key)) return value instanceof Boolean;
        return (PANEL.equals(key) || LOCK.equals(key)) && value instanceof String text && text.length() <= 128
                && text.codePointCount(0, text.length()) <= 64 && text.chars().noneMatch(c ->
                Character.isISOControl(c) || c == 0x2028 || c == 0x2029);
    }

    public static MobileDisplay from(Map<String, ?> values) {
        return new MobileDisplay(valid(SOURCE, values.get(SOURCE)) ? (int) values.get(SOURCE) : 0,
                label(values, PANEL), label(values, LOCK), !Boolean.FALSE.equals(values.get(PROMPTS)));
    }

    private static String label(Map<String, ?> values, String key) {
        Object value = values.get(key);
        return valid(key, value) ? ((String) value).strip() : "";
    }

    static int selected(int source, Set<Integer> active, int slotOne, int slotTwo, int voice, int data) {
        if (source == 0 || active == null || active.size() < 2) return -1;
        int id = switch (source) {
            case 1 -> slotOne;
            case 2 -> slotTwo;
            case 3 -> voice;
            case 4 -> data;
            default -> -1;
        };
        return id >= 0 && active.contains(id) ? id : -1;
    }
}
