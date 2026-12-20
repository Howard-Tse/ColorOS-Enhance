package dev.howard.colorosenhance.icons;

import java.util.Map;

public record StatusBarAppearance(int clockWeight, int clockSize, int clockX, int clockY, int clockGap,
                                  int iconGap, int notificationGap, int notificationSize) {
    public enum Setting {
        CLOCK_WEIGHT("clock_weight", 0, 0, 1000, 50, ""),
        CLOCK_SIZE("clock_size_percent", 100, 50, 150, 1, "%"),
        CLOCK_X("clock_offset_x_dp", 0, -32, 32, 1, "dp"),
        CLOCK_Y("clock_offset_y_dp", 0, -16, 16, 1, "dp"),
        CLOCK_GAP("clock_gap_dp", 0, -24, 24, 1, "dp"),
        ICON_GAP("status_icon_gap_dp", 0, -16, 16, 1, "dp"),
        NOTIFICATION_GAP("notification_area_gap_dp", 0, -24, 24, 1, "dp"),
        NOTIFICATION_SIZE("notification_icon_size_percent", 100, 50, 150, 1, "%");

        public final String key, unit;
        public final int stock, min, max, step;

        Setting(String key, int stock, int min, int max, int step, String unit) {
            this.key = key;
            this.stock = stock;
            this.min = min;
            this.max = max;
            this.step = step;
            this.unit = unit;
        }

        int read(Map<String, ?> preferences) {
            Object value = preferences.get(key);
            return accepts(value) ? (Integer) value : stock;
        }

        boolean accepts(Object value) {
            return value instanceof Integer number && number >= min && number <= max && (number - min) % step == 0;
        }
    }

    public static final StatusBarAppearance STOCK = from(Map.of());

    static StatusBarAppearance from(Map<String, ?> preferences) {
        return new StatusBarAppearance(Setting.CLOCK_WEIGHT.read(preferences), Setting.CLOCK_SIZE.read(preferences),
                Setting.CLOCK_X.read(preferences), Setting.CLOCK_Y.read(preferences), Setting.CLOCK_GAP.read(preferences),
                Setting.ICON_GAP.read(preferences), Setting.NOTIFICATION_GAP.read(preferences),
                Setting.NOTIFICATION_SIZE.read(preferences));
    }

    public static Setting setting(String key) {
        for (Setting setting : Setting.values()) if (setting.key.equals(key)) return setting;
        return null;
    }

    boolean adjustsLeftBoundaries() { return clockGap != 0 || notificationGap != 0 || clockX != 0; }
}
