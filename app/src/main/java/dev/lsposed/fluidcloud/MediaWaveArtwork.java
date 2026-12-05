package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Prepares a soft cover texture once per distinct artwork image. */
final class MediaWaveArtwork {
    private static final int SIZE = 96;
    private static final int RADIUS = 12;
    private static final int CHANNEL_FLOOR = 20;

    static Bitmap prepare(Bitmap source) {
        if (source == null || source.isRecycled()) return null;
        Bitmap crop = source, scaled = null, readable = null;
        try {
            int side = Math.min(source.getWidth(), source.getHeight());
            int left = (source.getWidth() - side) / 2, top = (source.getHeight() - side) / 2;
            if (source.getWidth() != source.getHeight()) crop = Bitmap.createBitmap(source, left, top, side, side);
            // Resample the cropped image so bilinear filtering cannot pull colors
            // back in from the part of a wide or tall cover that was discarded.
            scaled = Bitmap.createScaledBitmap(crop, SIZE, SIZE, true);
            readable = scaled.getConfig() == Bitmap.Config.HARDWARE
                    ? scaled.copy(Bitmap.Config.ARGB_8888, false) : scaled;
            if (readable == null) return null;
            int[] pixels = new int[SIZE * SIZE];
            readable.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
            int[] scratch = new int[pixels.length];
            for (int pass = 0; pass < 3; pass++) {
                blur(pixels, scratch, 1);
                blur(scratch, pixels, SIZE);
            }
            boolean visible = false;
            for (int i = 0; i < pixels.length; i++) {
                int color = pixels[i];
                visible |= Color.alpha(color) != 0;
                pixels[i] = Color.argb(Color.alpha(color), Math.max(CHANNEL_FLOOR, Color.red(color)),
                        Math.max(CHANNEL_FLOOR, Color.green(color)), Math.max(CHANNEL_FLOOR, Color.blue(color)));
            }
            return visible ? Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888) : null;
        } catch (RuntimeException unavailable) {
            // Optional artwork can be invalidated while SystemUI is replacing a cover.
            return null;
        } finally {
            if (readable != null && readable != scaled) readable.recycle();
            if (scaled != null && scaled != crop) scaled.recycle();
            if (crop != source) crop.recycle();
        }
    }

    private static void blur(int[] source, int[] result, int stride) {
        for (int line = 0; line < SIZE; line++) {
            int start = stride == 1 ? line * SIZE : line;
            int red = 0, green = 0, blue = 0, alpha = 0, count = 0;
            // Fill the first window, then add and remove only the pixels that
            // change as it moves. The window is truncated at each edge.
            for (int position = -RADIUS; position < SIZE; position++) {
                int incoming = position + RADIUS;
                if (incoming < SIZE) {
                    int color = source[start + incoming * stride];
                    red += Color.red(color);
                    green += Color.green(color);
                    blue += Color.blue(color);
                    alpha += Color.alpha(color);
                    count++;
                }
                int outgoing = position - RADIUS - 1;
                if (outgoing >= 0) {
                    int color = source[start + outgoing * stride];
                    red -= Color.red(color);
                    green -= Color.green(color);
                    blue -= Color.blue(color);
                    alpha -= Color.alpha(color);
                    count--;
                }
                if (position >= 0) {
                    result[start + position * stride] = Color.argb(alpha / count,
                            red / count, green / count, blue / count);
                }
            }
        }
    }

    static float textureSide(float clusterWidth, float maximumBarHeight) {
        return Math.max(clusterWidth, maximumBarHeight) * 1.1f;
    }

}
