package dev.lsposed.fluidcloud;

/** Report real samples independently of whether a previous presentation is still bound. */
final class MediaWaveDelivery {
    private int samples;

    void reset() { samples = 0; }

    String accept(MediaWaveCapture.Request request) {
        if (samples >= 3) return null;
        if (++samples == 1) return "capture delivering spectrum " + request.summary();
        if (samples == 3 && request.group() != null) return "capture consecutive spectra=3 " + request.summary();
        return null;
    }
}
