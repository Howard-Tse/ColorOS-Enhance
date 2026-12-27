package dev.howard.colorosenhance.controlcenter;

/** One opacity per symbol layer. A new sample replaces the target without queuing old readings. */
final class SignalTransition {
    private static final int FADE_MS = 170, STEP_MS = 36;
    private final long start;
    private final int previous, target;
    private final float[] from;
    private final int duration;

    SignalTransition(int bands, int previous, int target, SignalTransition running, long now) {
        this.start = now;
        this.previous = previous;
        this.target = target;
        from = new float[bands];
        int end = 0;
        for (int i = 0; i < bands; i++) {
            from[i] = running == null ? opacity(previous,i) : running.opacityAt(i,now);
            if (from[i] != opacity(target,i)) end = Math.max(end, delay(i) + FADE_MS);
        }
        duration = end;
    }

    static float opacity(int level, int band) { return band < level ? 1f : .28f; }

    private int delay(int i) {
        if (from[i] != opacity(previous,i)) return 0;
        int order = target > previous ? i - previous : previous - 1 - i;
        return STEP_MS * Math.max(0,order);
    }

    boolean running(long now) { return now - start < duration; }

    float opacityAt(int band, long now) {
        float end = opacity(target,band), initial = from[band];
        if (initial == end || !running(now)) return end;
        long elapsed = now - start - delay(band);
        if (elapsed <= 0) return initial;
        if (elapsed >= FADE_MS) return end;
        float p = elapsed / (float)FADE_MS;
        return initial + (end - initial) * p * p * (3f - 2f*p);
    }
}
