package dev.lsposed.fluidcloud;

/** Per-band calibration and attack detection adapted from apple-like-waves SpectrumChain. */
final class MediaWaveDynamics {
    private static final double[] GAINS = {.706, .706, .433, .433, .339, .300};
    private static final double[] EXPONENTS = {1.15, .85, .75, .85, .70, .75};
    private static final double[] PUNCH = {3.45, 2.07, 3.45, 11.5, 1.38, 1.38};
    private static final double[] ANCHORS = new double[GAINS.length];
    static {
        var edges = MediaWaveBands.DEFAULTS;
        for (int i = 0; i < ANCHORS.length; i++)
            ANCHORS[i] = Math.log(Math.sqrt((double) edges.edgeHz(i) * edges.edgeHz(i + 1)));
    }

    private final double[] gain, exponent, punch, slow, previous, second, third;
    private final float[] heights;
    private int enhanced;

    MediaWaveDynamics(MediaWaveBandLayout layout) {
        int count = layout.parent.length;
        gain = new double[count];
        exponent = new double[count];
        punch = new double[count];
        slow = new double[count];
        previous = new double[count];
        second = new double[count];
        third = new double[count];
        heights = new float[count];
        for (int i = 0; i < count; i++) {
            double x = Math.log(layout.centre(i));
            gain[i] = interpolate(GAINS, x);
            exponent[i] = interpolate(EXPONENTS, x);
            punch[i] = interpolate(PUNCH, x);
        }
    }

    static double interpolate(double[] values, double logHz) {
        if (logHz <= ANCHORS[0]) return values[0];
        for (int i = 1; i < ANCHORS.length; i++) {
            if (logHz >= ANCHORS[i]) continue;
            double t = (logHz - ANCHORS[i-1]) / (ANCHORS[i] - ANCHORS[i-1]);
            return values[i-1] + (values[i] - values[i-1]) * t * t * (3 - 2 * t);
        }
        return values[values.length-1];
    }

    MediaWaveLevels step(double[] energy, double seconds, MediaWaveOptions options) {
        double alpha = -Math.expm1(-Math.clamp(seconds, .001, .2) / .8);
        double input = options.sensitivityPercent() / 100d;
        double strength = options.reactivityPercent() / 100d;
        enhanced = 0;
        for (int i = 0; i < heights.length; i++) {
            double value = Math.pow(Math.clamp(energy[i] * input * gain[i], 0, 1), exponent[i]);
            slow[i] += (value - slow[i]) * alpha;
            // Use the three *previous* unboosted measurements, never the animated heights.
            double reference = .50 * previous[i] + .30 * second[i] + .20 * third[i];
            double rise = Math.max(0, value - reference);
            double gate = Math.max(0, 1 - slow[i] / .35);
            double shape = Math.clamp((rise - .01) / .05, 0, 1);
            double boost = (punch[i] * gate + 1.05) * strength * rise * shape;
            heights[i] = (float) Math.min(1, value + boost);
            if (heights[i] > (float) value) enhanced++;
            third[i] = second[i];
            second[i] = previous[i];
            previous[i] = value;
        }
        return new MediaWaveLevels(heights);
    }

    int enhancedBands() { return enhanced; }
}
