package dev.howard.colorosenhance.controlcenter;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;

/** Draws only the platform's current blurred image, without changing its paint or matrix. */
final class ShadeMaterial {
    static final int STOCK_RADIUS = 250;
    private static final int MIN_RADIUS = 15;
    private static final int PEAK_RADIUS = 205;
    private static final float RAMP_START = .10f, RAMP_END = .60f;
    private static final float[] COLOR = {
            .391f, -.029f, -.003f, 0, 10.2f,
            -.008f, .371f, -.003f, 0, 10.2f,
            -.009f, -.029f, .397f, 0, 10.2f,
            0, 0, 0, 1, 0
    };
    private final Matrix filled = new Matrix();
    private final RectF bounds = new RectF();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final float[] color = new float[20];
    private float previousRgb = -1, previousBias = -1;

    static float request(float weight, boolean unlocked) {
        if (weight <= 0) return 0;
        float radius = PEAK_RADIUS * (.1f + .9f * weight);
        if (unlocked && weight < RAMP_END) {
            // This shader floors positive radii at 15 (25 on some pulls).
            // Going below 5% of STOCK_RADIUS also changes its source alpha.
            // Ease off the floor and meet the original radius and slope again.
            float u = Math.max(0, (weight - RAMP_START) / (RAMP_END - RAMP_START));
            radius = MIN_RADIUS + (radius - MIN_RADIUS) * u * u * (3 - 2 * u);
        }
        // The platform truncates the scaled radius to an integer.
        return (Math.round(radius) + .01f) / STOCK_RADIUS;
    }

    static void interpolate(float rgb, float bias, float[] out) {
        for (int i = 0; i < COLOR.length; i++) {
            float identity = i % 6 == 0 ? 1 : 0;
            float weight = i % 5 == 4 ? bias : rgb;
            out[i] = identity + weight * (COLOR[i] - identity);
        }
    }

    static float scale(float sourceWidth, float sourceHeight, int width, int height) {
        if (!(width > 0 && height > 0 && sourceWidth > 0 && sourceHeight > 0)) return 0;
        float x = width / sourceWidth, y = height / sourceHeight;
        float factor = Math.max(x, y);
        return factor >= .95f && factor <= 1.14f && Math.abs(x - y) <= .02f ? factor : 0;
    }

    boolean fit(Matrix original, int imageWidth, int imageHeight, int width, int height) {
        if (original == null || !original.rectStaysRect()) return false;
        bounds.set(0, 0, imageWidth, imageHeight);
        original.mapRect(bounds);
        float factor = scale(bounds.width(), bounds.height(), width, height);
        if (factor == 0) return false;
        filled.set(original);
        filled.postTranslate(-bounds.centerX(), -bounds.centerY());
        filled.postScale(factor, factor);
        filled.postTranslate(.5f * width, .5f * height);
        bounds.set(0, 0, imageWidth, imageHeight);
        filled.mapRect(bounds);
        return bounds.left <= .01f && bounds.top <= .01f && bounds.right >= width - .01f &&
                bounds.bottom >= height - .01f;
    }

    int draw(Canvas canvas, Bitmap image, int source, ShadeTransition motion, boolean unlocked) {
        int alpha = motion.alpha(source, unlocked);
        float base = motion.baseWeight(source, alpha, unlocked);
        float rgb = motion.rgbWeight(base, unlocked);
        float bias = motion.biasWeight(base, unlocked);
        if (previousRgb != rgb || previousBias != bias) {
            interpolate(rgb, bias, color);
            paint.setColorFilter(new ColorMatrixColorFilter(color));
            previousRgb = rgb;
            previousBias = bias;
        }
        paint.setAlpha(alpha);
        if (alpha > 0) canvas.drawBitmap(image, filled, paint);
        return alpha;
    }
}
