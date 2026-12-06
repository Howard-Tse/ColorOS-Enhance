package dev.lsposed.fluidcloud;

import java.util.Map;

/** Appearance of the empty slot in the native capsule carousel. */
public record PersistentCapsuleOptions(boolean enabled, int widthDp, boolean landscape) {
    public static final String ENABLED = "persistent_empty_capsule";
    public static final String WIDTH = "persistent_capsule_width_dp";
    public static final String LANDSCAPE = "persistent_capsule_landscape";
    public static final int MIN_WIDTH = 48;
    public static final int MAX_WIDTH = 240;
    public static final int DEFAULT_WIDTH = 72;
    static final PersistentCapsuleOptions OFF = new PersistentCapsuleOptions(false, DEFAULT_WIDTH, false);

    public PersistentCapsuleOptions {
        widthDp = Math.clamp(widthDp, MIN_WIDTH, MAX_WIDTH);
    }

    static PersistentCapsuleOptions from(Map<String, ?> values) {
        return new PersistentCapsuleOptions(Boolean.TRUE.equals(values.get(ENABLED)),
                values.get(WIDTH) instanceof Integer width ? width : DEFAULT_WIDTH,
                Boolean.TRUE.equals(values.get(LANDSCAPE)));
    }

    boolean showsIn(boolean isLandscape) {
        return enabled && (!isLandscape || landscape);
    }

    int widthPx(float density, int cameraWidth, int availableWidth) {
        return Math.min(availableWidth, Math.max(cameraWidth, Math.round(widthDp * density)));
    }
}
