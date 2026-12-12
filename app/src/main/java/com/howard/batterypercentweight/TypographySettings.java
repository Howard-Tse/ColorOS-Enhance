package com.howard.batterypercentweight;

import java.util.Map;
import static com.howard.batterypercentweight.PreferenceKeys.*;

public record TypographySettings(
        boolean enabled,
        boolean weightEnabled,
        int weight,
        boolean textSizeEnabled,
        int textSizeTenthsDp,
        boolean horizontalOffsetEnabled,
        int horizontalOffsetTenthsDp,
        boolean verticalOffsetEnabled,
        int verticalOffsetTenthsDp,
        boolean hideInsideText) {

    public TypographySettings {
        weight = WeightConfig.normalize(weight);
        textSizeTenthsDp = TextAdjustmentConfig.normalizeTextSize(textSizeTenthsDp);
        horizontalOffsetTenthsDp =
                TextAdjustmentConfig.normalizeOffset(horizontalOffsetTenthsDp);
        verticalOffsetTenthsDp =
                TextAdjustmentConfig.normalizeOffset(verticalOffsetTenthsDp);
    }

    public TypographySettings(
            boolean enabled, boolean weightEnabled, int weight,
            boolean textSizeEnabled, int textSizeTenthsDp,
            boolean horizontalOffsetEnabled, int horizontalOffsetTenthsDp,
            boolean verticalOffsetEnabled, int verticalOffsetTenthsDp) {
        this(enabled, weightEnabled, weight, textSizeEnabled, textSizeTenthsDp,
                horizontalOffsetEnabled, horizontalOffsetTenthsDp,
                verticalOffsetEnabled, verticalOffsetTenthsDp, false);
    }

    public static TypographySettings defaults() {
        return new TypographySettings(
                false, false, WeightConfig.DEFAULT,
                false, TextAdjustmentConfig.TEXT_SIZE_DEFAULT,
                false, TextAdjustmentConfig.OFFSET_DEFAULT,
                false, TextAdjustmentConfig.OFFSET_DEFAULT);
    }

    public static TypographySettings from(Map<String, ?> values) {
        return new TypographySettings(Boolean.TRUE.equals(values.get(ENABLED)),
                Boolean.TRUE.equals(values.get(WEIGHT_ENABLED)), number(values, WEIGHT, WeightConfig.DEFAULT),
                Boolean.TRUE.equals(values.get(TEXT_SIZE_ENABLED)),
                number(values, TEXT_SIZE_TENTHS_DP, TextAdjustmentConfig.TEXT_SIZE_DEFAULT),
                Boolean.TRUE.equals(values.get(HORIZONTAL_OFFSET_ENABLED)), number(values, HORIZONTAL_OFFSET_TENTHS_DP, 0),
                Boolean.TRUE.equals(values.get(VERTICAL_OFFSET_ENABLED)), number(values, VERTICAL_OFFSET_TENTHS_DP, 0),
                Boolean.TRUE.equals(values.get(HIDE_INSIDE_TEXT)));
    }

    private static int number(Map<String, ?> values, String key, int fallback) {
        return values.get(key) instanceof Integer n ? n : fallback;
    }

    public boolean appliesWeight() {
        return enabled && weightEnabled;
    }

    public boolean hidesInsideText() {
        return enabled && hideInsideText;
    }

    public boolean appliesTextSize() {
        return enabled && textSizeEnabled;
    }

    public boolean appliesHorizontalOffset() {
        return enabled && horizontalOffsetEnabled;
    }

    public boolean appliesVerticalOffset() {
        return enabled && verticalOffsetEnabled;
    }
}
