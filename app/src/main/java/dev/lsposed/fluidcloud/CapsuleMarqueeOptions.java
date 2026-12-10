package dev.lsposed.fluidcloud;

import java.util.List;
import java.util.Map;

public record CapsuleMarqueeOptions(boolean enabled, int speed, int pause, int repeats,
                                    boolean reverse, boolean stopAtEnd, Mode mode) {
    public static final String ENABLED = "capsule_marquee_enabled";
    public static final String SPEED = "capsule_marquee_speed";
    public static final String PAUSE = "capsule_marquee_pause";
    public static final String REPEATS = "capsule_marquee_repeats";
    public static final String REVERSE = "capsule_marquee_reverse";
    public static final String STOP_AT_END = "capsule_marquee_stop_at_end";
    public static final String MODE = "capsule_marquee_mode";
    public static final int MIN_SPEED = 10, MAX_SPEED = 100;
    public static final int MAX_PAUSE = 3000, MAX_REPEATS = 10;
    public static final CapsuleMarqueeOptions DEFAULTS =
            new CapsuleMarqueeOptions(false, 35, 800, 2, false, false, Mode.TEXT_AREA);

    public enum Mode {
        TEXT_AREA, FIXED_ICON, SCROLL_ICON;

        public static final List<String> LABELS = List.of("原文字区域", "图标固定在左侧", "图标随文字一起滚动");
        private static final Mode[] SAVED = values();

        private static Mode from(int index) {
            return index >= 0 && index < SAVED.length ? SAVED[index] : TEXT_AREA;
        }
    }

    public CapsuleMarqueeOptions {
        speed = clamp(speed, MIN_SPEED, MAX_SPEED);
        pause = clamp(pause, 0, MAX_PAUSE);
        repeats = clamp(repeats, 0, MAX_REPEATS);
    }

    static CapsuleMarqueeOptions from(Map<String, ?> values) {
        return new CapsuleMarqueeOptions(Boolean.TRUE.equals(values.get(ENABLED)),
                number(values, SPEED, DEFAULTS.speed), number(values, PAUSE, DEFAULTS.pause),
                number(values, REPEATS, DEFAULTS.repeats),
                Boolean.TRUE.equals(values.get(REVERSE)), Boolean.TRUE.equals(values.get(STOP_AT_END)),
                Mode.from(number(values, MODE, DEFAULTS.mode.ordinal())));
    }

    boolean fullWidth() { return mode != Mode.TEXT_AREA; }

    private static int number(Map<String, ?> values, String key, int fallback) {
        return values.get(key) instanceof Integer value ? value : fallback;
    }

    private static int clamp(int value, int min, int max) {
        return Math.min(max, Math.max(min, value));
    }

    record Frame(float offset, long delay) { }

    Frame frame(float distance, float period, float density, long elapsed) {
        if (distance <= 0 || period <= distance || density <= 0) return new Frame(0, -1);
        double pixelsPerMs = speed * density / 1000.0;
        long travel = (long) Math.ceil(distance / pixelsPerMs);
        long wrap = (long) Math.ceil((period - distance) / pixelsPerMs);
        long cycle = travel + wrap + 2L * pause;
        // Offsets are measured from the rebuilt line's leading edge. Native
        // TextView scroll/gravity may start from an entirely different origin.
        float head = 0;
        float tail = distance;
        float initial = reverse ? tail : head;
        float opposite = reverse ? head : tail;
        float resting = stopAtEnd ? tail : head;
        long round = elapsed / cycle;
        if (repeats > 0 && round >= repeats) return new Frame(resting, -1);
        long phase = elapsed % cycle;
        if (phase < pause) return new Frame(initial, pause - phase);
        phase -= pause;
        if (phase < travel) {
            return new Frame(initial + (opposite - initial) * phase / travel, Math.min(16, travel - phase));
        }
        if (repeats > 0 && round == repeats - 1 && opposite == resting) return new Frame(resting, -1);
        phase -= travel;
        if (phase < pause) return new Frame(opposite, pause - phase);
        phase -= pause;
        // The repeated copy wraps back to the starting edge in either direction.
        float move = (period - distance) * phase / wrap;
        float offset = reverse && move > 0 ? period - move : opposite + move;
        return new Frame(offset, Math.min(16, wrap - phase));
    }
}
