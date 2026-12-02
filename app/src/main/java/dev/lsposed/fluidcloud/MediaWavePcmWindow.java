package dev.lsposed.fluidcloud;

/** The latest contiguous 48 kHz window from the stereo analysis input. */
final class MediaWavePcmWindow {
    static final int RATE = 48000;
    private static final int SIZE = MediaWaveSpectrum.SIZE;
    private final short[] mono = new short[SIZE];
    private final byte[] pcm = new byte[SIZE];
    private final byte[] fft = new byte[SIZE];
    private final MediaWavePcmFft transform = new MediaWavePcmFft();
    private int next, frames;
    private MediaWaveBands bands;
    private MediaWaveSpectrum spectrum;

    void append(short[] interleaved, int samples) {
        if (samples < 0 || samples > interleaved.length || samples % 2 != 0)
            throw new IllegalArgumentException("Incomplete stereo PCM");
        for (int i = 0; i < samples; i += 2) {
            mono[next] = (short) ((interleaved[i] + interleaved[i + 1]) / 2);
            next = (next + 1) % SIZE;
        }
        frames = Math.min(SIZE, frames + samples / 2);
    }

    boolean ready() { return frames == SIZE; }

    MediaWaveLevels levels(MediaWaveOptions options) {
        int count = options.appearance().count();
        if (!ready()) return MediaWaveLevels.silent(count);
        int peak = 0;
        for (short sample : mono) peak = Math.max(peak, Math.abs((int) sample));
        if (peak < 32) return MediaWaveLevels.silent(count);

        for (int i = 0; i < SIZE; i++)
            pcm[i] = (byte) (128 + 127 * mono[(next + i) % SIZE] / peak);
        if (spectrum == null || !options.bands().equals(bands)) {
            bands = options.bands();
            spectrum = new MediaWaveSpectrum(RATE * 1000, bands);
        }
        transform.transform(pcm, fft);
        return spectrum.read(fft, options.sensitivityPercent());
    }
}
