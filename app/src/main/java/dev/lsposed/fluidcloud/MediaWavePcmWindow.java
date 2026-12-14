package dev.lsposed.fluidcloud;

/** The latest contiguous 48 kHz window from the stereo analysis input. */
final class MediaWavePcmWindow {
    static final int RATE = 48000;
    private static final int SIZE = MediaWaveSpectrum.SIZE;
    private final float[] mono = new float[SIZE];
    private int next, frames, added;
    private MediaWaveBands bands;
    private MediaWavePcmAnalyzer analyzer;
    private MediaWaveLevels last;
    private MediaWaveOptions previous;

    void append(short[] interleaved, int samples) {
        if (samples < 0 || samples > interleaved.length || samples % 2 != 0)
            throw new IllegalArgumentException("Incomplete stereo PCM");
        for (int i = 0; i < samples; i += 2) {
            mono[next] = (interleaved[i] + interleaved[i + 1]) / 65536f;
            next = (next + 1) % SIZE;
        }
        frames = Math.min(SIZE, frames + samples / 2);
        added = Math.min(RATE, added + samples / 2);
    }

    boolean ready() { return frames == SIZE; }

    MediaWaveLevels levels(MediaWaveOptions options) {
        int count = options.appearance().count();
        if (!ready()) return MediaWaveLevels.silent(count);
        if (added == 0 && options.equals(previous)) return last;
        if (analyzer == null || !options.bands().equals(bands)) {
            bands = options.bands();
            analyzer = new MediaWavePcmAnalyzer(RATE * 1000, SIZE, bands);
        }
        // Elapsed audio time follows the actual read cadence, including partial drains.
        last = analyzer.analyze(mono, next, added / (double) RATE, options, false);
        added = 0;
        previous = options;
        return last;
    }

    int enhancedBands() { return analyzer == null ? 0 : analyzer.enhancedBands(); }
}
