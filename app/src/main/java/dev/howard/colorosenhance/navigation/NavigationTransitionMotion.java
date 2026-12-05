package dev.howard.colorosenhance.navigation;

import java.util.Map;

/** Width-relative curves shared by the Shell and Launcher renderers. */
public record NavigationTransitionMotion(int openStart, int openEnd, int closeStart, int closeEnd) {
    public static final String OPEN_START = "handle_open_width_start";
    public static final String OPEN_END = "handle_open_width_end";
    public static final String CLOSE_START = "handle_close_width_start";
    public static final String CLOSE_END = "handle_close_width_end";
    public static final NavigationTransitionMotion DEFAULT = new NavigationTransitionMotion(45, 90, 90, 35);

    enum Kind { OPEN_HOME, CLOSE_HOME, OPEN_RECENTS, ENTER_RECENTS, QUICK_SWITCH }

    public static boolean enabled(Map<String, ?> values) {
        return Boolean.TRUE.equals(values.get("enabled"))
                && Boolean.TRUE.equals(values.get(NavigationFollowModule.TRANSITION_OPTIMIZATIONS));
    }

    public static boolean isThreshold(String key) {
        return OPEN_START.equals(key) || OPEN_END.equals(key) || CLOSE_START.equals(key) || CLOSE_END.equals(key);
    }

    public static NavigationTransitionMotion from(Map<String, ?> values) {
        int openStart = percent(values.get(OPEN_START), DEFAULT.openStart);
        int openEnd = percent(values.get(OPEN_END), DEFAULT.openEnd);
        int closeStart = percent(values.get(CLOSE_START), DEFAULT.closeStart);
        int closeEnd = percent(values.get(CLOSE_END), DEFAULT.closeEnd);
        return new NavigationTransitionMotion(openStart < openEnd ? openStart : DEFAULT.openStart,
                openStart < openEnd ? openEnd : DEFAULT.openEnd,
                closeEnd < closeStart ? closeStart : DEFAULT.closeStart,
                closeEnd < closeStart ? closeEnd : DEFAULT.closeEnd);
    }

    public static boolean validEdit(String key, int value, Map<String, ?> current) {
        var limits = from(current);
        return switch (key) {
            case OPEN_START -> value < limits.openEnd;
            case OPEN_END -> value > limits.openStart;
            case CLOSE_START -> value > limits.closeEnd;
            case CLOSE_END -> value < limits.closeStart;
            default -> true;
        };
    }

    private static int percent(Object value, int fallback) {
        return value instanceof Integer percent && percent >= 0 && percent <= 100 ? percent : fallback;
    }

    static float visibleWidth(float localCrop, float parentScale) {
        return Math.clamp(localCrop * parentScale, 0f, 1f);
    }

    static float localHandleScale(float localCrop, float parentScale) {
        return parentScale > 0f ? visibleWidth(localCrop, parentScale) / parentScale : 0f;
    }

    static boolean isCardWidth(float width) {
        return width > 0f && width < 1f;
    }

    Curve curve(Kind kind, float overviewWidth) {
        return switch (kind) {
            case OPEN_HOME -> new Curve(openStart / 100f, openEnd / 100f);
            case CLOSE_HOME -> new Curve(closeEnd / 100f, closeStart / 100f);
            case OPEN_RECENTS -> isCardWidth(overviewWidth)
                    ? new Curve(over(overviewWidth, .10f), over(overviewWidth, .65f))
                    : curve(Kind.OPEN_HOME, 0f);
            case ENTER_RECENTS -> isCardWidth(overviewWidth)
                    ? new Curve(overviewWidth, over(overviewWidth, .45f))
                    : curve(Kind.CLOSE_HOME, 0f);
            case QUICK_SWITCH -> new Curve(0f, 0f);
        };
    }

    private static float over(float cardWidth, float progress) {
        return cardWidth + (1f - cardWidth) * progress;
    }

    record Curve(float low, float high) {
        float alpha(float width) {
            return low == high ? 1f : NavigationHandleVisibility.ease(width, low, high);
        }
    }

    record Frame(float width, float alpha) {
        float continueIntoOverview(Curve curve, float nextWidth) {
            // Some launchers settle the overview card by growing back from an undershoot.
            float settledWidth = curve.low();
            if (width < settledWidth && nextWidth >= width) {
                return nextWidth <= settledWidth
                        ? alpha * (1f - NavigationHandleVisibility.ease(nextWidth, width, settledWidth))
                        : 0f;
            }
            return continueWith(curve, nextWidth);
        }

        float continueWith(Curve curve, float nextWidth) {
            if (nextWidth == width) return alpha;
            float atSwitch = curve.alpha(width);
            float next = curve.alpha(nextWidth);
            if (nextWidth < width) {
                return atSwitch > 0f ? alpha * next / atSwitch
                        : alpha * NavigationHandleVisibility.ease(nextWidth, 0f, width);
            }
            return atSwitch < 1f ? alpha + (1f - alpha) * (next - atSwitch) / (1f - atSwitch)
                    : alpha + (1f - alpha) * NavigationHandleVisibility.ease(nextWidth, width, 1f);
        }
    }
}
