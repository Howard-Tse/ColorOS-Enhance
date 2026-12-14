package dev.lsposed.fluidcloud;

import java.util.Arrays;

/** Worker-local signal analysis. Rebuild on a source, sample rate or frequency layout change. */
final class MediaWavePcmAnalyzer {
    private static final MediaWaveBands BASE = MediaWaveBands.DEFAULTS;
    private static final double NORMALIZATION = 2 * Math.sqrt(8d / 3);
    private static final double[] CALIBRATION = {1.828, 1.765, 1.324, 1.351, 1.369, 1.424};
    private final MediaWavePcmFft fft;
    private final MediaWaveBandLayout layout;
    private final MediaWaveDynamics dynamics;
    private final double[] coarse = new double[CALIBRATION.length];
    private final double[] energy, scale;
    private final boolean[] whole;
    private final double binHz;
    private final boolean automatic;
    private final float[] waveform;
    private long previousTime = -1;

    MediaWavePcmAnalyzer(int rateMilliHz, int size, MediaWaveBands bands) {
        if (rateMilliHz <= 0 || rateMilliHz > 192_000_000) throw new IllegalArgumentException("Unknown sampling rate");
        binHz = rateMilliHz / (1000d * size);
        if (binHz * (size / 2 - 1) < BASE.edgeHz(BASE.count() - 1))
            throw new IllegalArgumentException("Insufficient spectral resolution");
        fft = new MediaWavePcmFft(size);
        waveform = new float[size];
        layout = MediaWaveBandLayout.forCapture(bands, rateMilliHz, size);
        dynamics = new MediaWaveDynamics(layout);
        automatic = bands.equals(BASE.expandedTo(bands.count()));
        energy = new double[bands.count()];
        scale = new double[bands.count()];
        whole = new boolean[bands.count()];
        for (int i = 0; i < bands.count(); i++) {
            int p = layout.parent[i];
            whole[i] = automatic && layout.edges[i] == BASE.edgeHz(p) && layout.edges[i+1] == BASE.edgeHz(p+1);
            // The floating spectrum sums magnitudes. Only the legacy packed FFT sums power.
            double calibration = automatic ? CALIBRATION[p]
                    : MediaWaveDynamics.interpolate(CALIBRATION, Math.log(layout.centre(i)));
            scale[i] = NORMALIZATION / calibration;
            if (automatic && !whole[i]) scale[i] *= layout.density[i] * MediaWaveBandLayout.SUB_BAND_TRIM;
        }
    }

    MediaWaveLevels read(byte[] pcm, long now, MediaWaveOptions options) {
        if (pcm.length != waveform.length) throw new IllegalArgumentException("Capture size changed");
        boolean constant = true;
        for (int i = 0; i < pcm.length; i++) {
            constant &= pcm[i] == pcm[0];
            waveform[i] = ((pcm[i] & 255) - 128) / 128f;
        }
        // A disabled Visualizer can return all 0x00 instead of the unsigned midpoint.
        if (constant) Arrays.fill(waveform, 0);
        return analyze(waveform, 0, elapsed(now, options), options, true);
    }

    double elapsed(long now, MediaWaveOptions options) {
        long millis = previousTime < 0 ? options.intervalMs() : now - previousTime;
        previousTime = now;
        return millis / 1000d;
    }

    MediaWaveLevels analyze(float[] pcm, int oldest, double seconds, MediaWaveOptions options, boolean eightBit) {
        float[] magnitudes = fft.magnitudes(pcm, oldest);
        if (eightBit) {
            // Suppress the quantization floor of the normalized Visualizer waveform.
            for (int k = 0; k < magnitudes.length; k++) if (magnitudes[k] < 1f / 1024) magnitudes[k] = 0;
        }
        if (automatic) accumulateBase(magnitudes);
        for (int i = 0; i < energy.length; i++) {
            double sum = 0;
            if (whole[i]) sum = coarse[layout.parent[i]];
            else for (int k = layout.bins[i]; k < layout.bins[i+1]; k++) sum += magnitudes[k];
            energy[i] = sum * scale[i];
        }
        return dynamics.step(energy, seconds, options);
    }

    private void accumulateBase(float[] magnitudes) {
        // The six reference gains were measured with the original boundary-bin weighting.
        // Custom intervals and subdivisions use strict, half-open bin ranges instead.
        Arrays.fill(coarse, 0);
        int band = 0;
        for (int k = 0; k < magnitudes.length; k++) {
            double hz = k * binHz;
            int lo = BASE.edgeHz(band), hi = BASE.edgeHz(band + 1);
            if (hz < lo || hz > hi) {
                while (band + 1 < coarse.length && hz >= BASE.edgeHz(band + 1)) band++;
                coarse[band] += magnitudes[k] / (double) (hi - lo);
            } else coarse[band] += magnitudes[k];
        }
    }

    int enhancedBands() { return dynamics.enhancedBands(); }
}
