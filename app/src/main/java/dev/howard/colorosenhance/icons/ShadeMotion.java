package dev.howard.colorosenhance.icons;

/** Reversible curves driven entirely by the panel's current expansion. */
final class ShadeMotion {
    private ShadeMotion() {}

    static float ease(float start, float end, float value) {
        float t = Math.clamp((value - start) / (end - start), 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    // Keep the central part close to linear. A fling may deliver just three
    // different positions while the header is replacing the status bar.
    private static final float CLEAR = .12f;
    static float exit(float progress) { return ease(0, CLEAR, progress); }
    static float notifications(float progress) { return 1 - ease(.01f, CLEAR, progress); }
    static float horizontal(float progress) {
        float t = Math.clamp((progress - CLEAR) / (.68f - CLEAR), 0f, 1f);
        return t + .65f * t * (1 - t) * (2 * t - 1);
    }

    // On wide headers the mirror slides by D*p and the panel row by D*(p-1).
    // Their difference gives the full distance even during a reversed fling.
    static float wideTravel(float raw, float mirrorX, float rowX) {
        float span = mirrorX - rowX;
        if (!Float.isFinite(span) || Math.abs(span) < 1 || mirrorX * rowX > 0) return raw;
        return Math.clamp(mirrorX / span, 0f, 1f);
    }

    // Complete the move back to the clock before the app icons fade in.
    // The native spring spends many frames in the last few percent of travel.
    private static final float WIDE_CLEAR = .04f;
    private static final float WIDE_ALIGNED = .54f;
    static float wideNotifications(float progress) { return 1 - ease(0, WIDE_CLEAR, progress); }
    static float wideHorizontal(float progress) {
        float remaining = Math.clamp((WIDE_ALIGNED - progress) / (WIDE_ALIGNED - WIDE_CLEAR), 0f, 1f);
        return 1 - remaining * remaining * remaining;
    }

    // The reported fraction and the native row can finish at different times.
    // Use the measured vertical travel of the moving row when available. The
    // nominal distance covers a header whose resting layout is itself translated.
    static float travel(float raw, float dropDp, float heightDp) {
        if (!Float.isFinite(dropDp) || dropDp <= 0 || raw >= 1) return raw;
        float height = heightDp >= 48 && heightDp <= 136 ? heightDp : 84;
        return Math.clamp(dropDp / height, 0f, 1f);
    }

    static float carrier(float remaining, float gap) {
        if (remaining <= 0) return 1;
        return gap <= 0 ? 0 : 1 - ease(0, gap, remaining);
    }
}
