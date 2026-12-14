package dev.lsposed.fluidcloud;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/** Consecutive columns share a boundary so no frequency is counted twice. */
public record MediaWaveBands(List<Integer> edges) {
    public static final String KEY = "wave_band_edges";
    private static final String COUNT_KEY_PREFIX = KEY + "_";
    public static final int MIN_COLUMNS = 6;
    public static final int MAX_COLUMNS = 36;
    public static final int EDGE_COUNT = MIN_COLUMNS + 1;
    public static final int MIN_HZ = 20;
    public static final int MAX_HZ = 24000;
    public static final MediaWaveBands DEFAULTS = new MediaWaveBands(List.of(20, 81, 170, 527, 1500, 4500, 10000));

    public MediaWaveBands {
        edges = List.copyOf(edges);
        if (edges.size() < EDGE_COUNT || edges.size() > MAX_COLUMNS + 1)
            throw new IllegalArgumentException("Invalid number of frequency boundaries");
        int previous = MIN_HZ - 1;
        for (int edge : edges) {
            if (edge <= previous || edge > MAX_HZ) throw new IllegalArgumentException("Invalid frequency boundary");
            previous = edge;
        }
    }

    public int edgeHz(int index) {
        return edges.get(index);
    }

    public int count() { return edges.size() - 1; }

    public static String keyFor(int count) { return count == MIN_COLUMNS ? KEY : COUNT_KEY_PREFIX + count; }

    public static int countForKey(String key) {
        if (KEY.equals(key)) return MIN_COLUMNS;
        if (key == null || !key.startsWith(COUNT_KEY_PREFIX) || key.length() > COUNT_KEY_PREFIX.length() + 2)
            return 0;
        String suffix = key.substring(COUNT_KEY_PREFIX.length());
        int count;
        try { count = Integer.parseInt(suffix); }
        catch (NumberFormatException invalid) { return 0; }
        return count > MIN_COLUMNS && count <= MAX_COLUMNS && keyFor(count).equals(key) ? count : 0;
    }

    public String encode() {
        StringJoiner encoded = new StringJoiner(",");
        for (int edge : edges) encoded.add(Integer.toString(edge));
        return encoded.toString();
    }

    public static MediaWaveBands parse(String encoded) {
        if (encoded == null) return null;
        String[] fields = encoded.split(",", MAX_COLUMNS + 2);
        if (fields.length < EDGE_COUNT || fields.length > MAX_COLUMNS + 1) return null;
        var edges = new ArrayList<Integer>(fields.length);
        for (String field : fields) {
            String value = field.strip();
            if (!value.matches("[0-9]{1,5}")) return null;
            edges.add(Integer.parseInt(value));
        }
        try {
            return new MediaWaveBands(edges);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static MediaWaveBands from(Map<String, ?> values) {
        return from(values, MediaWaveOptions.Appearance.from(values).count());
    }

    static MediaWaveBands from(Map<String, ?> values, int count) {
        MediaWaveBands custom = read(values, count);
        if (custom != null) return custom;
        MediaWaveBands six = count == MIN_COLUMNS ? null : read(values, MIN_COLUMNS);
        return (six == null ? DEFAULTS : six).expandedTo(count);
    }

    private static MediaWaveBands read(Map<String, ?> values, int count) {
        Object encoded = values.get(keyFor(count));
        MediaWaveBands bands = encoded instanceof String text ? parse(text) : null;
        return bands != null && bands.count() == count ? bands : null;
    }

    public MediaWaveBands expandedTo(int count) {
        if (count < MIN_COLUMNS || count > MAX_COLUMNS) throw new IllegalArgumentException("Invalid column count");
        if (count == count()) return this;
        if (count < count() || edgeHz(count()) - edgeHz(0) < count) return DEFAULTS.expandedTo(count);
        if (equals(DEFAULTS)) return MediaWaveBandLayout.preview(count);
        // A saved six-column preset owns all its anchors, including the bass floor.
        // Preserve the original subdivision for users who tuned those ranges.
        double binWidth = MediaWavePcmWindow.RATE / (double) MediaWaveSpectrum.COMPAT_SIZE;
        int[] parts = new int[count()];
        java.util.Arrays.fill(parts, 1);
        for (int allocated = parts.length; allocated < count; allocated++) {
            int best = -1;
            double bestWeight = -1;
            for (int i = 0; i < parts.length; i++) {
                int start = edgeHz(i), end = edgeHz(i + 1);
                if (end - start <= parts[i]) continue;
                double weight = Math.log((double) end / start) / parts[i];
                if (Math.ceil(end / binWidth) - Math.ceil(start / binWidth) <= parts[i]) weight *= .001;
                if (weight > bestWeight) { best = i; bestWeight = weight; }
            }
            parts[best]++;
        }
        var result = new ArrayList<Integer>(count + 1);
        result.add(edgeHz(0));
        for (int i = 0; i < parts.length; i++) {
            int start = edgeHz(i), end = edgeHz(i + 1);
            int endBin = (int) Math.ceil(end / binWidth);
            double ratio = (double) end / start;
            for (int part = 1; part < parts[i]; part++) {
                int previous = result.getLast();
                int low = previous + 1, high = end - (parts[i] - part);
                int previousBin = (int) Math.ceil(previous / binWidth);
                if (endBin - previousBin > parts[i] - part) {
                    low = Math.max(low, (int) Math.floor(previousBin * binWidth) + 1);
                    high = Math.min(high, (int) Math.floor((endBin - parts[i] + part) * binWidth));
                }
                int desired = (int) Math.round(start * Math.pow(ratio, (double) part / parts[i]));
                result.add(Math.clamp(desired, low, high));
            }
            result.add(end);
        }
        return new MediaWaveBands(result);
    }
}
