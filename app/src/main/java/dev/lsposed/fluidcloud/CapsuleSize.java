package dev.lsposed.fluidcloud;

import java.util.Map;

/** Selects one sizing mode for the native capsule viewport. */
public record CapsuleSize(Mode mode, int width, int height) {
    public enum Mode { NATIVE, PROPORTIONAL, FIXED }
    public static final String ENABLED = "capsule_size_enabled";
    public static final String FIXED_ENABLED = "capsule_fixed_size_enabled";
    public static final String WIDTH_PERCENT = "capsule_width_percent";
    public static final String HEIGHT_PERCENT = "capsule_height_percent";
    public static final String WIDTH_DP = "capsule_fixed_width_dp";
    public static final String HEIGHT_DP = "capsule_fixed_height_dp";
    public static final int MIN_PERCENT = 50, MAX_PERCENT = 200;
    public static final int DEFAULT_WIDTH_DP = 144, MIN_WIDTH_DP = 48, MAX_WIDTH_DP = 320;
    public static final int DEFAULT_HEIGHT_DP = 28, MIN_HEIGHT_DP = 16, MAX_HEIGHT_DP = 48;
    static final CapsuleSize OEM = new CapsuleSize(Mode.NATIVE, 100, 100);

    public CapsuleSize(boolean enabled, int widthPercent, int heightPercent) {
        this(enabled ? Mode.PROPORTIONAL : Mode.NATIVE, widthPercent, heightPercent);
    }

    public CapsuleSize {
        width = mode == Mode.FIXED ? clamp(width, MIN_WIDTH_DP, MAX_WIDTH_DP) : clamp(width, MIN_PERCENT, MAX_PERCENT);
        height = mode == Mode.FIXED ? clamp(height, MIN_HEIGHT_DP, MAX_HEIGHT_DP) : clamp(height, MIN_PERCENT, MAX_PERCENT);
    }

    static CapsuleSize from(Map<String, ?> values) {
        if (fixedEnabled(values)) return new CapsuleSize(Mode.FIXED, number(values, WIDTH_DP, DEFAULT_WIDTH_DP),
                number(values, HEIGHT_DP, DEFAULT_HEIGHT_DP));
        if (proportionsEnabled(values)) return new CapsuleSize(Mode.PROPORTIONAL, number(values, WIDTH_PERCENT, 100),
                number(values, HEIGHT_PERCENT, 100));
        return OEM;
    }

    public static boolean fixedEnabled(Map<String, ?> values) {
        return Boolean.TRUE.equals(values.get(FIXED_ENABLED));
    }

    public static boolean proportionsEnabled(Map<String, ?> values) {
        return !fixedEnabled(values) && Boolean.TRUE.equals(values.get(ENABLED));
    }

    private static int number(Map<String, ?> values, String key, int fallback) {
        return values.get(key) instanceof Integer value ? value : fallback;
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    boolean original() {
        return mode == Mode.NATIVE || mode == Mode.PROPORTIONAL && width == 100 && height == 100;
    }

    static int boundedWidth(int width, int minimum, int limit) {
        // Native transitions use zero and negative values to dismiss or reset the capsule.
        return width <= 0 ? width : Math.min(limit, Math.max(minimum, width));
    }

    int widthPx(int nativeWidth, float density, int limit) {
        return resolve(nativeWidth, width, density, limit);
    }

    int heightPx(int nativeHeight, float density, int limit) {
        return resolve(nativeHeight, height, density, limit);
    }

    private int resolve(int nativeValue, int amount, float density, int limit) {
        if (nativeValue <= 0) return nativeValue;
        float pixels = mode == Mode.FIXED ? amount * density : nativeValue * amount / 100f;
        return Math.min(limit, Math.max(1, Math.round(pixels)));
    }
}
