package dev.lsposed.fluidcloud;

/** Periodic Hann window and radix-2 FFT. Input is normalized to PCM full scale. */
final class MediaWavePcmFft {
    private final int size;
    private final float[] real, imaginary, cosine, sine, window, magnitudes;
    private final int[] reversed;

    MediaWavePcmFft() {
        this(MediaWaveSpectrum.SIZE);
    }

    MediaWavePcmFft(int size) {
        if (size != MediaWaveSpectrum.SIZE && size != MediaWaveSpectrum.COMPAT_SIZE)
            throw new IllegalArgumentException("Unsupported PCM size");
        this.size = size;
        real = new float[size];
        imaginary = new float[size];
        cosine = new float[size / 2];
        sine = new float[size / 2];
        window = new float[size];
        magnitudes = new float[size / 2];
        reversed = new int[size];
        int bits = Integer.numberOfTrailingZeros(size);
        for (int i = 0; i < size; i++) {
            reversed[i] = Integer.reverse(i) >>> (32 - bits);
            window[i] = (float) (.5 - .5 * Math.cos(2 * Math.PI * i / size));
        }
        for (int i = 0; i < size / 2; i++) {
            cosine[i] = (float) Math.cos(-2 * Math.PI * i / size);
            sine[i] = (float) Math.sin(-2 * Math.PI * i / size);
        }
    }

    /** Returns reusable storage in the same magnitude convention as apple-like-waves. */
    float[] magnitudes(float[] pcm, int oldest) {
        if (pcm.length != size || oldest < 0 || oldest >= size) throw new IllegalArgumentException("Invalid PCM window");
        for (int i = 0; i < size; i++) {
            real[reversed[i]] = pcm[(oldest + i) & (size - 1)] * window[i];
            imaginary[i] = 0;
        }
        for (int width = 2; width <= size; width *= 2) {
            int half = width / 2, stride = size / width;
            for (int start = 0; start < size; start += width) {
                for (int k = 0; k < half; k++) {
                    int a = start + k, b = a + half, phase = k * stride;
                    float r = real[b] * cosine[phase] - imaginary[b] * sine[phase];
                    float im = real[b] * sine[phase] + imaginary[b] * cosine[phase];
                    real[b] = real[a] - r; imaginary[b] = imaginary[a] - im;
                    real[a] += r; imaginary[a] += im;
                }
            }
        }
        // vDSP real FFT packs DC and Nyquist together. Its forward transform has gain 2.
        float scale = 4f / size;
        imaginary[0] = real[size / 2];
        for (int k = 0; k < magnitudes.length; k++)
            magnitudes[k] = scale * (float) Math.sqrt(real[k] * real[k] + imaginary[k] * imaginary[k]);
        return magnitudes;
    }
}
