package dev.lsposed.fluidcloud;

import java.util.Arrays;

/** A tiny immutable handoff; no PCM crosses to the UI thread. */
final class MediaWaveLevels {
    static final int COUNT = 6;
    static final MediaWaveLevels SILENT = new MediaWaveLevels(new float[COUNT]);
    private final float[] values;

    MediaWaveLevels(float... values) { this.values = values.clone(); }
    int size() { return values.length; }
    float at(int index) { return values[index]; }
    float a() { return at(0); }
    float b() { return at(1); }
    float c() { return at(2); }
    float d() { return at(3); }
    float e() { return at(4); }
    float f() { return at(5); }

    static MediaWaveLevels silent(int count) {
        return count == COUNT ? SILENT : new MediaWaveLevels(new float[count]);
    }

    boolean isSilent() {
        for (float value : values) if (value != 0f) return false;
        return true;
    }

    @Override public boolean equals(Object other) {
        return other instanceof MediaWaveLevels levels && Arrays.equals(values, levels.values);
    }

    @Override public int hashCode() { return Arrays.hashCode(values); }
    static float display(double amplitude,int sensitivity){
        // Gate before applying user gain, then retain the 1.21.3 soft display curve.
        int gain = Math.max(MediaWaveOptions.SENSITIVITY_MIN_PERCENT,
                Math.min(MediaWaveOptions.SENSITIVITY_MAX_PERCENT, sensitivity));
        double energy = Math.max(0, Math.min(1, (amplitude - .015) / .985 * gain / 100d));
        return (float)(energy/(.4+.6*energy));
    }
}
