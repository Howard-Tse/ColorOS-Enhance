package dev.lsposed.fluidcloud;

import java.util.ArrayList;
import java.util.Arrays;

/** Octave allocation based on apple-like-waves v1.3.0, adapted for Android's packed power spectrum. */
final class MediaWaveBandLayout {
    private static final MediaWaveBands BASE = MediaWaveBands.DEFAULTS;
    private static final int GROUPS = MediaWaveBands.MIN_COLUMNS;
    static final double SUB_BAND_TRIM = .85;

    final int[] bins;
    final double[] edges;
    final int[] parent;
    final double[] density;
    final double[] amplitudeScale;

    private MediaWaveBandLayout(int count) {
        bins = new int[count + 1];
        edges = new double[count + 1];
        parent = new int[count];
        density = new double[count];
        Arrays.fill(density, 1);
        amplitudeScale = new double[count];
        Arrays.fill(amplitudeScale, 1);
    }

    static MediaWaveBands preview(int count) {
        var edges = new ArrayList<Integer>(count + 1);
        automatic(count, MediaWavePcmWindow.RATE / (double) MediaWaveSpectrum.SIZE,
                MediaWaveSpectrum.SIZE / 2, edges);
        return new MediaWaveBands(edges);
    }

    static MediaWaveBandLayout forCapture(MediaWaveBands bands, int rateMilliHz, int size) {
        double step = rateMilliHz / (1000d * size);
        int count = bands.count();
        if (count > GROUPS && bands.equals(BASE.expandedTo(count))) {
            return automatic(count, step, size / 2, null);
        }
        // Manual boundaries are absolute Hz, even if a narrow interval contains no bins.
        var result = new MediaWaveBandLayout(count);
        for (int i = 0; i <= count; i++) {
            result.edges[i] = bands.edgeHz(i);
            result.bins[i] = firstBin(bands.edgeHz(i), step, size / 2);
        }
        for (int i = 0; i < count; i++) {
            double centre = result.centre(i);
            while (result.parent[i] < GROUPS - 1 && centre >= BASE.edgeHz(result.parent[i] + 1))
                result.parent[i]++;
        }
        return result;
    }

    double centre(int i) { return Math.sqrt(edges[i] * edges[i + 1]); }

    private static int firstBin(double hz, double step, int limit) {
        return Math.clamp((int) Math.ceil(hz / step - 1e-9), 1, limit);
    }

    private static MediaWaveBandLayout automatic(int count, double step, int limit, ArrayList<Integer> preview) {
        double low = lowEdge(count);
        int[] base = new int[GROUPS + 1];
        for (int i = 1; i <= GROUPS; i++) base[i] = firstBin(BASE.edgeHz(i), step, limit);
        // A short Visualizer window may have just one bin below 81 Hz. Keep it if present.
        base[0] = Math.min(firstBin(low, step, limit), Math.max(1, base[1] - 1));
        int[] parts = allocate(count, low, base);
        var result = new MediaWaveBandLayout(count);
        result.bins[0] = base[0];
        result.edges[0] = low;
        if (preview != null) preview.add((int) Math.round(low));
        int column = 0;
        for (int p = 0; p < GROUPS; p++) {
            double lo = p == 0 ? low : BASE.edgeHz(p);
            int hi = BASE.edgeHz(p + 1);
            int width = base[p + 1] - base[p];
            for (int j = 1; j <= parts[p]; j++) {
                int end = base[p + 1];
                int edge = hi;
                if (j < parts[p]) {
                    double hz = lo * Math.pow(hi / lo, (double) j / parts[p]);
                    end = Math.clamp(firstBin(hz, step, limit), result.bins[column] + 1,
                            base[p + 1] - (parts[p] - j));
                    // The integer-Hz editor uses ceil(hz / step) to recover this same bin.
                    edge = (int) Math.floor(end * step);
                }
                if (preview != null) preview.add(edge);
                result.edges[column + 1] = j == parts[p] ? hi : end * step;
                result.parent[column] = p;
                if (parts[p] > 1) {
                    int child = end - result.bins[column];
                    result.density[column] = (double) width / child;
                    // This pipeline sums squared magnitudes. Match power density before sqrt.
                    result.amplitudeScale[column] = SUB_BAND_TRIM * Math.sqrt(result.density[column]);
                }
                result.bins[++column] = end;
            }
        }
        return result;
    }

    private static double lowEdge(int count) {
        // Match the first interval's octave span to the average of the other columns.
        double anchor = BASE.edgeHz(1);
        return Math.clamp(anchor * Math.pow(anchor / BASE.edgeHz(GROUPS), 1d / (count - 1)), 40, 60);
    }

    private static int[] allocate(int count, double low, int[] base) {
        int[] parts = new int[GROUPS];
        double[] remainder = new double[GROUPS];
        double span = Math.log(BASE.edgeHz(GROUPS) / low);
        int left = count;
        for (int p = 0; p < GROUPS; p++) {
            double lo = p == 0 ? low : BASE.edgeHz(p);
            double quota = count * Math.log(BASE.edgeHz(p + 1) / lo) / span;
            if (Math.abs(quota - 1) < 1e-9) quota = 1;
            int capacity = base[p + 1] - base[p];
            parts[p] = Math.max(1, Math.min((int) quota, capacity));
            remainder[p] = quota - Math.floor(quota);
            left -= parts[p];
        }
        while (left > 0) {
            int best = -1;
            for (int p = 0; p < GROUPS; p++) {
                if (parts[p] >= base[p + 1] - base[p]) continue;
                if (best < 0 || remainder[p] > remainder[best]) best = p;
            }
            if (best < 0) throw new IllegalArgumentException("Insufficient spectral resolution");
            parts[best]++;
            remainder[best]--;
            left--;
        }
        return parts;
    }
}
