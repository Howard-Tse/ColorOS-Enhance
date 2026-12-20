package dev.lsposed.fluidcloud;

import android.view.Display;
import java.util.List;
import java.util.Map;

/** Lock and ambient surfaces never inherit the unlocked window's input or pixels. */
public record LockCapsuleOptions(boolean lock, boolean aod, int mode, int intervalSeconds, int opacity) {
    public static final String LOCK = "capsule_keep_lock", AOD = "capsule_keep_aod",
            MODE = "capsule_aod_refresh", INTERVAL = "capsule_aod_interval", OPACITY = "capsule_aod_opacity";
    public static final List<String> MODES = List.of("暂停刷新", "智能刷新", "定时刷新");
    private static final List<Integer> SECONDS = List.of(5, 10, 15, 30, 60);
    public static final List<String> INTERVALS = SECONDS.stream().map(n -> n + " 秒").toList();
    static final int FREEZE = 0, SMART = 1, TIMED = 2;
    static final LockCapsuleOptions OFF = new LockCapsuleOptions(false, false, SMART, 10, 70);

    static LockCapsuleOptions from(Map<String, ?> values) {
        if (!Boolean.TRUE.equals(values.get("enabled")) || !Boolean.TRUE.equals(values.get("unbind_status_bar"))) return OFF;
        return new LockCapsuleOptions(Boolean.TRUE.equals(values.get(LOCK)), Boolean.TRUE.equals(values.get(AOD)),
                number(values, MODE, 0, MODES.size()-1, SMART),
                SECONDS.get(number(values, INTERVAL, 0, SECONDS.size()-1, 1)),
                number(values, OPACITY, 10, 100, 70));
    }

    private static int number(Map<String, ?> values, String key, int min, int max, int fallback) {
        return values.get(key) instanceof Integer n && n >= min && n <= max ? n : fallback;
    }

    boolean enabled() { return lock || aod; }

    boolean visible(boolean panoramic, boolean supported, int state, boolean interactive) {
        if (panoramic) return supported && aod && (state == Display.STATE_DOZE
                || state == Display.STATE_DOZE_SUSPEND || state == Display.STATE_ON);
        return lock && state == Display.STATE_ON && interactive;
    }

    // Negative means retain the current frame without scheduling anything. A removed
    // or newly restricted source is discarded before consulting this policy.
    long delay(boolean ambient, boolean sameSource, boolean changed, boolean important, long elapsed) {
        if (!sameSource) return 0;
        if (!changed || ambient && mode == FREEZE) return -1;
        if (!ambient || mode == SMART && important) return 0;
        return Math.max(0, intervalSeconds * 1000L - Math.max(0, elapsed));
    }
}
