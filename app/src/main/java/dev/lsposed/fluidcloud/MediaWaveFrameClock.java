package dev.lsposed.fluidcloud;

/** One outstanding display callback. Keep the animation cadence independent of display Hz. */
final class MediaWaveFrameClock {
    private static final long SPRING_NS = 1_000_000_000L / 60;
    private static final long SMOOTH_NS = 1_000_000_000L / 30;
    // Allow for small variations in the display timestamps, e.g. 120 Hz rounding.
    private static final long TOLERANCE_NS = 500_000;
    private long last, due;
    private boolean running;

    boolean running() { return running; }

    void start(long now) {
        running = true;
        last = due = now;
    }

    void stop() { running = false; }

    float advance(long vsync, boolean spring) {
        if (!running || vsync <= last || vsync + TOLERANCE_NS < due) return 0;
        float elapsed = (vsync - last) / 1_000_000f;
        long period = spring ? SPRING_NS : SMOOTH_NS;
        // Keep the fractional phase on 90/144 Hz panels. Rebase after a stall
        // instead of producing a burst of frames to catch up.
        if (due == last || vsync - due >= period) due = vsync;
        due += period;
        last = vsync;
        return elapsed;
    }
}
