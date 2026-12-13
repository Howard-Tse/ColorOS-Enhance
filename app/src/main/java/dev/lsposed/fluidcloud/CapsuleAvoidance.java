package dev.lsposed.fluidcloud;

import java.util.List;
import java.util.Map;

/** Gaps use quarter-dp integers in preferences and dp in the layout snapshot. */
public record CapsuleAvoidance(int mode, Gaps portrait, Gaps landscape, boolean protect, CloudCorners.Style corners) {
    public static final int STOCK = 0, SMART = 1, IGNORE = 2;
    public static final String PREFIX = "capsule_avoid_", MODE = PREFIX + "mode",
            PROTECT = PREFIX + "protect", FOLLOW = PREFIX + "follow", LAND = PREFIX + "landscape_";
    public static final List<String> LABELS = List.of("跟随原有规则", "智能避让", "不避让");
    public record Gaps(float left, float right, float vertical) {}
    private static final Gaps NORMAL = new Gaps(4, 4, 0);
    public static final CapsuleAvoidance DEFAULT =
            new CapsuleAvoidance(STOCK, NORMAL, NORMAL, false, CloudCorners.Style.OEM);

    public static CapsuleAvoidance from(Map<String, ?> values) {
        if (!Boolean.TRUE.equals(values.get("enabled")) || !(values.get(MODE) instanceof Integer mode)
                || mode != SMART && mode != IGNORE) return DEFAULT;
        if (mode == IGNORE) return new CapsuleAvoidance(IGNORE, NORMAL, NORMAL, false, CloudCorners.Style.OEM);
        Gaps portrait = read(values, PREFIX);
        return new CapsuleAvoidance(SMART, portrait, on(values, FOLLOW) ? portrait : read(values, LAND),
                on(values, PROTECT), CloudCorners.from(values).capsule());
    }

    public static boolean visible(String key, Map<String, ?> values) {
        if (MODE.equals(key)) return true;
        if (!Integer.valueOf(SMART).equals(values.get(MODE))) return false;
        boolean landscape = key.startsWith(LAND);
        if (landscape && on(values, FOLLOW)) return false;
        return !key.endsWith("_right") || !on(values, (landscape ? LAND : PREFIX) + "sync");
    }

    private static boolean on(Map<String, ?> values, String key) {
        return !Boolean.FALSE.equals(values.get(key));
    }

    private static Gaps read(Map<String, ?> values, String prefix) {
        float left = dp(values.get(prefix + "left"), 16, 80);
        return new Gaps(left, on(values, prefix + "sync") ? left : dp(values.get(prefix + "right"), 16, 80),
                dp(values.get(prefix + "vertical"), 0, 40));
    }

    private static float dp(Object raw, int fallback, int max) {
        return Math.clamp(raw instanceof Integer n ? n : fallback, 0, max) / 4f;
    }

    /** Horizontal inset of the widest part intersecting the expanded icon band. NaN means disjoint. */
    public float inset(float width, float top, float bottom, float rowTop, float rowBottom,
                       float verticalPx, float density) {
        float depth = Math.min(rowBottom + verticalPx - top, bottom - rowTop + verticalPx);
        if (!(depth > 0 && width > 0 && bottom > top && rowBottom > rowTop)) return Float.NaN;
        float radius = corners.enabled() ? corners.requested(density) : Math.min(width, bottom - top) / 2f;
        float ry = Math.min(radius, (bottom - top) / 2f);
        if (depth >= ry) return 0;
        float rx = Math.min(radius, width / 2f);
        float y = depth / ry;
        if (!corners.continuous()) return rx * (1f - (float) Math.sqrt(y * (2f - y)));
        // Invert the two symmetric cubics in CloudCorners.path, only in the corner band.
        if (y <= .19f) return rx * curve((float) Math.cbrt(y / .19f));
        float lo = 0, hi = 1;
        for (int i = 0; i < 12; i++) {
            float mid = (lo + hi) / 2;
            if (curve(mid) > y) lo = mid;
            else hi = mid;
        }
        return rx * .19f * lo * lo * lo;
    }

    private static float curve(float t) {
        float u = 1 - t;
        return u * u * u + 2.1f * u * u * t + 1.14f * u * t * t + .19f * t * t * t;
    }
}
