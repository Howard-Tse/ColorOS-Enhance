package dev.lsposed.fluidcloud;

/** Compatibility for platform effects which only expose a packed FFT. */
final class MediaWaveSpectrum {
    static final int SIZE = 2048;
    static final int COMPAT_SIZE = 1024;
    private final int size;
    private final int[] boundaries;
    private final double[] amplitudeScale;
    private final MediaWaveDynamics dynamics;
    private final double[] energy;

    MediaWaveSpectrum(int samplingRateMilliHz) {
        this(samplingRateMilliHz, MediaWaveBands.DEFAULTS);
    }

    MediaWaveSpectrum(int samplingRateMilliHz, MediaWaveBands bands) {
        this(samplingRateMilliHz, bands, SIZE);
    }

    MediaWaveSpectrum(int samplingRateMilliHz, MediaWaveBands bands, int size) {
        if (samplingRateMilliHz <= 0 || samplingRateMilliHz > 192_000_000)
            throw new IllegalArgumentException("Unknown sampling rate");
        if (size != SIZE && size != COMPAT_SIZE) throw new IllegalArgumentException("Unknown FFT size");
        double lastBinHz = samplingRateMilliHz / (1000d * size) * (size / 2 - 1);
        if (lastBinHz < MediaWaveBands.DEFAULTS.edgeHz(MediaWaveBands.MIN_COLUMNS - 1))
            throw new IllegalArgumentException("Insufficient spectral resolution");
        this.size = size;
        var layout = MediaWaveBandLayout.forCapture(bands, samplingRateMilliHz, size);
        boundaries = layout.bins;
        amplitudeScale = layout.amplitudeScale;
        dynamics = new MediaWaveDynamics(layout);
        energy = new double[bands.count()];
    }

    String binSummary() {
        return java.util.Arrays.toString(boundaries);
    }
    MediaWaveLevels read(byte[] fft,int sensitivity){
        if(fft.length!=size)throw new IllegalArgumentException("FFT size changed");
        float[] values = new float[boundaries.length - 1];
        for (int band = 0; band < values.length; band++)
            values[band] = MediaWaveLevels.display(amplitude(fft, band), sensitivity);
        return new MediaWaveLevels(values);
    }
    MediaWaveLevels read(byte[] fft, MediaWaveOptions options, double seconds) {
        if (fft.length != size) throw new IllegalArgumentException("FFT size changed");
        for (int band = 0; band < energy.length; band++) energy[band] = amplitude(fft, band);
        return dynamics.step(energy, seconds, options);
    }
    private double amplitude(byte[] fft,int band){
        double power=0;
        // FFT bytes are signed complex values, unlike unsigned waveform PCM. Index 0
        // is DC and index 1 is Nyquist; neither is an ordinary spectral bin.
        for(int k=boundaries[band];k<boundaries[band+1];k++){
            int real=fft[2*k],imaginary=fft[2*k+1];int binPower=real*real+imaginary*imaginary;
            if(binPower>2)power+=binPower; // Ignore one-bit quantization in empty bins.
        }
        return Math.sqrt(power) * amplitudeScale[band] / 128d;
    }
}
