package dev.lsposed.fluidcloud;

/** Per drawable. Compare with the actual paint, so skipped subpixel motions accumulate. */
final class MediaWaveRedraw {
    private static final float MIN_CHANGE_PX = .25f;
    private final float[] painted = new float[MediaWaveBands.MAX_COLUMNS];
    private int columns;
    private float travelPx;

    void record(int column, float level) { painted[column] = level; }

    void finish(int count, float heightRange, float widthRange) {
        columns = count;
        travelPx = Math.max(heightRange, widthRange);
    }

    boolean needed(MediaWaveEnvelope envelope, boolean settled) {
        if (columns != envelope.size()) return true;
        for (int i = 0; i < columns; i++) {
            float difference = Math.abs(envelope.at(i) - painted[i]);
            if (settled ? difference != 0 : difference * travelPx >= MIN_CHANGE_PX) return true;
        }
        return false;
    }
}
