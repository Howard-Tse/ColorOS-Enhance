package dev.howard.colorosenhance.icons;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.LruCache;
import java.nio.ByteBuffer;

/** Rasterize at the requested pixel size once. Tint and panel opacity stay independent of the cache. */
final class SymbolMask {
    private static final int SCALE = 4;
    private static final int MAX_EDGE = 160;
    // Each loaded symbol owns one immutable set of paths. Identical sizes need not imply identical icons.
    private record Key(Path[] paths, int width16, int height16, int parityX, int parityY, int level, boolean mirror) {}
    private final LruCache<Key, Bitmap> masks = new LruCache<>(128 * 1024) {
        @Override protected int sizeOf(Key key, Bitmap mask) { return mask.getByteCount(); }
    };
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint coverage = new Paint(Paint.ANTI_ALIAS_FLAG);

    boolean draw(Canvas canvas, RectF box, int tint, RectF bounds, Path[] paths, int level, boolean mirror) {
        if (box.isEmpty() || box.width() > MAX_EDGE || box.height() > MAX_EDGE) return false;
        // Align the axis to the nearest pixel centre or boundary. A whole-pixel
        // bitmap origin then avoids filtering the mask twice in the resting row.
        int cx = Math.round(2 * box.centerX()), cy = Math.round(2 * box.centerY());
        Key key = new Key(paths, Math.round(16 * box.width()), Math.round(16 * box.height()), cx & 1, cy & 1,
                level, mirror);
        Bitmap mask = masks.get(key);
        if (mask == null) {
            mask = rasterize(bounds, key);
            masks.put(key, mask);
        }
        ink.setColor(tint);
        canvas.drawBitmap(mask, (cx - mask.getWidth()) / 2f, (cy - mask.getHeight()) / 2f, ink);
        return true;
    }

    private static int extent(int size16, int parity) {
        int pixels = (size16 + 15) / 16;
        // Transparent border for the fractional translations used by the panel.
        return pixels + ((pixels ^ parity) & 1) + 2;
    }

    private Bitmap rasterize(RectF bounds, Key key) {
        int w = extent(key.width16, key.parityX), h = extent(key.height16, key.parityY);
        Bitmap source = Bitmap.createBitmap(w * SCALE, h * SCALE, Bitmap.Config.ALPHA_8);
        try {
            Canvas c = new Canvas(source);
            c.translate(source.getWidth() * .5f, source.getHeight() * .5f);
            c.scale(SCALE * key.width16 / (16f * bounds.width()), SCALE * key.height16 / (16f * bounds.height()));
            c.translate(-bounds.centerX(), -bounds.centerY());
            // Merge the layers before applying tint so overlaps fade with the rest of the icon.
            for (int i = 0; i < key.paths.length; i++) {
                coverage.setAlpha(i < key.paths.length - key.level ? 64 : 255);
                c.drawPath(key.paths[i], coverage);
            }
            return reduce(source, w, h, key.mirror);
        } finally {
            source.recycle();
        }
    }

    private static Bitmap reduce(Bitmap source, int w, int h, boolean mirror) {
        Bitmap mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        mask.setDensity(Bitmap.DENSITY_NONE);
        byte[] input = new byte[source.getByteCount()];
        byte[] output = new byte[mask.getByteCount()];
        source.copyPixelsToBuffer(ByteBuffer.wrap(input));
        int stride = source.getRowBytes(), outStride = mask.getRowBytes();
        int samples = SCALE * SCALE;
        for (int y = 0; y < h; y++) {
            int start = y * outStride;
            for (int x = 0; x < w; x++) {
                int sum = 0;
                for (int dy = 0; dy < SCALE; dy++) {
                    int pos = (SCALE * y + dy) * stride + SCALE * x;
                    for (int dx = 0; dx < SCALE; dx++) sum += input[pos + dx] & 255;
                }
                output[start + x] = (byte) ((sum + samples / 2) / samples);
            }
            // Only the Wi-Fi arcs have a mirrored Bézier join at their centre.
            if (mirror) for (int x = 0; x < w / 2; x++) {
                int left = start + x, right = start + w - 1 - x;
                int average = ((output[left] & 255) + (output[right] & 255) + 1) / 2;
                output[left] = output[right] = (byte) average;
            }
        }
        mask.copyPixelsFromBuffer(ByteBuffer.wrap(output));
        return mask;
    }
}
