package dev.howard.colorosenhance.navigation;

import androidx.core.graphics.ColorUtils;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Shared settings and layout math for the gesture handle. */
public record NavigationAppearance(boolean enabled, int lengthPercent, int thicknessPercent,
                                   int bottomOffsetTenths, int darkBackgroundTint, int lightBackgroundTint) {
    public static final String ENABLED = "appearance_enabled";
    public static final String SECTION = "小横条外观";
    public static final String LENGTH = "handle_length_percent";
    public static final String THICKNESS = "handle_thickness_percent";
    public static final String BOTTOM = "handle_bottom_offset_tenths_dp";
    public static final String DARK_BACKGROUND = "handle_color_on_dark";
    public static final String LIGHT_BACKGROUND = "handle_color_on_light";
    public static final int DEFAULT_PERCENT = 100;
    public static final int MIN_PERCENT = 50, LENGTH_MAX = 180, THICKNESS_MAX = 200, PERCENT_STEP = 5;
    public static final int MIN_BOTTOM = -40, MAX_BOTTOM = 80, BOTTOM_STEP = 5;
    public static final String COLOR_HELP = "输入十六进制颜色，例如 #FFFFFF。留空跟随系统明暗。";
    public record ColorOption(String key, String title) { }
    public static final List<ColorOption> COLORS = List.of(new ColorOption(DARK_BACKGROUND, "深色背景颜色"),
            new ColorOption(LIGHT_BACKGROUND, "浅色背景颜色"));
    private static final Pattern RGB = Pattern.compile("#?[0-9a-fA-F]{6}");

    public static NavigationAppearance from(Map<String, ?> values) {
        boolean enabled = Boolean.TRUE.equals(values.get(ENABLED));
        return new NavigationAppearance(enabled,
                number(values, LENGTH, DEFAULT_PERCENT, MIN_PERCENT, LENGTH_MAX, PERCENT_STEP),
                number(values, THICKNESS, DEFAULT_PERCENT, MIN_PERCENT, THICKNESS_MAX, PERCENT_STEP),
                number(values, BOTTOM, 0, MIN_BOTTOM, MAX_BOTTOM, BOTTOM_STEP),
                tint(storedColor(values, DARK_BACKGROUND)), tint(storedColor(values, LIGHT_BACKGROUND)));
    }

    private static int tint(String color) {
        return color.isEmpty() ? 0 : 0xff000000 | Integer.parseInt(color.substring(1), 16);
    }

    public static boolean isColor(String key) {
        return DARK_BACKGROUND.equals(key) || LIGHT_BACKGROUND.equals(key);
    }

    public static String normalizeColor(String value) {
        String text = value.trim();
        if (text.isEmpty()) return "";
        if (!RGB.matcher(text).matches()) return null;
        return (text.startsWith("#") ? text : "#" + text).toUpperCase(Locale.ROOT);
    }

    public static String storedColor(Map<String, ?> values, String key) {
        String color = values.get(key) instanceof String text ? normalizeColor(text) : null;
        return color == null ? "" : color;
    }

    public static String colorLabel(String color) { return color.isEmpty() ? "跟随系统" : color; }

    private static int number(Map<String, ?> values, String key, int fallback, int min, int max, int step) {
        return values.get(key) instanceof Integer value && value >= min && value <= max && (value - min) % step == 0
                ? value : fallback;
    }

    boolean changesDrawing() {
        return enabled && (thicknessPercent != DEFAULT_PERCENT || bottomOffsetTenths != 0 || hasTint());
    }

    boolean hasTint() { return darkBackgroundTint != 0 || lightBackgroundTint != 0; }

    record Shape(float top, float bottom, float radius) { }

    Shape shape(int width, int height, int nativeHeight, float pressedHeight, int nativeBottom, int nativeRadius,
                float density) {
        float bottom = Math.clamp(height - nativeBottom - bottomOffsetTenths * density / 10f, 1f, height);
        float thickness = Math.clamp(pressedHeight * thicknessPercent / 100f, 1f, bottom);
        float radius = Math.min(Math.min(width, thickness) / 2f, nativeRadius * thickness / nativeHeight);
        return new Shape(bottom - thickness, bottom, radius);
    }

    int color(int nativeColor, float darkIntensity) {
        if (!Float.isFinite(darkIntensity) || !hasTint()) return nativeColor;
        // SystemUI uses a light glyph on dark backgrounds, and reverses it as intensity rises.
        int nearDark = darkBackgroundTint == 0 ? nativeColor : darkBackgroundTint;
        int nearLight = lightBackgroundTint == 0 ? nativeColor : lightBackgroundTint;
        int rgb = ColorUtils.blendARGB(nearDark, nearLight, Math.clamp(darkIntensity, 0f, 1f));
        return (nativeColor & 0xff000000) | (rgb & 0x00ffffff);
    }

    static final class Width {
        private int stock, applied;

        int update(int width, boolean nativeLayout, NavigationAppearance style) {
            if (nativeLayout || width != applied) stock = width;
            applied = style.enabled ? Math.max(1, Math.round(stock * style.lengthPercent / 100f)) : stock;
            return applied;
        }
    }
}
