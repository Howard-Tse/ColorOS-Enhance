package dev.howard.colorosenhance.navigation;

import java.util.List;
import java.util.Map;

/** Stable preference values shared by the module, embedded Settings and SystemUI. */
public final class NavigationLongPress {
    public static final String ACTION = "ocr_handle_action";
    public static final String GOOGLE_SCREEN = "ocr_handle_google_screen";
    public static final int STOCK = 0, SEARCH = 1, ASSIST = 2, GOOGLE_SEARCH = 3;
    public static final List<String> LABELS = List.of("跟随系统（小布识屏）", "即圈即搜", "默认数字助理", "Google 即圈即搜（独立）");
    public static final String SETTINGS_TITLE = "设置默认数字助理";

    private NavigationLongPress() {}

    public static int action(Map<String, ?> values) {
        Object value = values.get(ACTION);
        return value instanceof Integer index && index >= STOCK && index < LABELS.size() ? index : STOCK;
    }

    public static boolean googleAuthorized(Map<String, ?> values) {
        return action(values) == GOOGLE_SEARCH && Boolean.TRUE.equals(values.get(GOOGLE_SCREEN));
    }

    public static String help(int action) {
        return switch (action) {
            case SEARCH -> "优先使用 Android 上下文搜索。使用 Google 即圈即搜需设备支持，并将 Google 设为默认助理。";
            case ASSIST -> "长按时唤起当前助理。未设置时，由系统选择可用的助理应用。";
            default -> null;
        };
    }
}
