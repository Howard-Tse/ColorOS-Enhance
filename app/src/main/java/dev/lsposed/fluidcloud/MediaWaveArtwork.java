package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;

/** Prepares a soft cover texture once per distinct artwork image. */
final class MediaWaveArtwork {
    private static final int SIZE = 24;
    private static final int RADIUS = 3;
    private static final float MIN_BLACK_LUMINANCE = .10f;
    private static final float SHADOW_LIMIT = .25f;

    static Bitmap prepare(Bitmap source) {
        if (source == null || source.isRecycled()) return null;
        Bitmap scaled = null, readable = null;
        try {
            if (source.getConfig() == Bitmap.Config.HARDWARE) {
                scaled = Bitmap.createScaledBitmap(source, SIZE, SIZE, true);
                readable = scaled.getConfig() == Bitmap.Config.HARDWARE
                        ? scaled.copy(Bitmap.Config.ARGB_8888, false) : scaled;
                if (readable == null) return null;
            } else {
                readable = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
                int side = Math.min(source.getWidth(), source.getHeight());
                int left = (source.getWidth() - side) / 2, top = (source.getHeight() - side) / 2;
                new Canvas(readable).drawBitmap(source, new Rect(left, top, left + side, top + side),
                        new Rect(0, 0, SIZE, SIZE), new Paint(Paint.FILTER_BITMAP_FLAG));
            }
            int[] pixels = new int[SIZE * SIZE];
            readable.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
            int[] blurred = new int[pixels.length];
            for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                int red = 0, green = 0, blue = 0, alpha = 0;
                for (int dy = -RADIUS; dy <= RADIUS; dy++) {
                    int row = Math.clamp(y + dy, 0, SIZE - 1) * SIZE;
                    for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                        int pixel = pixels[row + Math.clamp(x + dx, 0, SIZE - 1)];
                        int opacity = Color.alpha(pixel);
                        alpha += opacity;
                        red += Color.red(pixel) * opacity;
                        green += Color.green(pixel) * opacity;
                        blue += Color.blue(pixel) * opacity;
                    }
                }
                blurred[y * SIZE + x] = alpha == 0 ? Color.DKGRAY
                        : Color.rgb(lift(red / alpha), lift(green / alpha), lift(blue / alpha));
            }
            return Bitmap.createBitmap(blurred, SIZE, SIZE, Bitmap.Config.ARGB_8888);
        } finally {
            if (readable != null && readable != source && readable != scaled) readable.recycle();
            if (scaled != null && scaled != source) scaled.recycle();
        }
    }

    /** Corrects the opaque texture using the steady-state fill over a black capsule. */
    static Bitmap brightenForBlack(Bitmap artwork, int fillOpacity) {
        if (fillOpacity <= 0) return artwork;
        float[] displayedLight = new float[256];
        for (int channel = 0; channel < displayedLight.length; channel++) {
            int displayed = (channel * fillOpacity + 127) / 255;
            displayedLight[channel] = Color.luminance(Color.rgb(displayed, displayed, displayed));
        }

        int width = artwork.getWidth(), height = artwork.getHeight();
        int[] pixels = new int[width * height];
        artwork.getPixels(pixels, 0, width, 0, 0, width, height);
        boolean adjusted = false;
        for (int i = 0; i < pixels.length; i++) {
            int color = pixels[i];
            float luminance = luminance(color, displayedLight);
            if (luminance >= SHADOW_LIMIT) continue;
            float shadow = 1 - luminance / SHADOW_LIMIT;
            // A soft lift near black keeps the shadow gradient while leaving bright colors intact.
            float target = Math.min(displayedLight[255], luminance + MIN_BLACK_LUMINANCE * shadow * shadow);
            if (target <= luminance) continue;
            int low = 0, high = 255;
            while (low < high) {
                int mix = (low + high) / 2;
                if (luminance(mixWhite(color, mix), displayedLight) < target) low = mix + 1;
                else high = mix;
            }
            pixels[i] = mixWhite(color, low);
            adjusted = true;
        }
        return adjusted ? Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888) : artwork;
    }

    private static float luminance(int color, float[] light) {
        return .2126f * light[Color.red(color)] + .7152f * light[Color.green(color)]
                + .0722f * light[Color.blue(color)];
    }

    private static int mixWhite(int color, int mix) {
        return Color.rgb(mixWhiteChannel(Color.red(color), mix), mixWhiteChannel(Color.green(color), mix),
                mixWhiteChannel(Color.blue(color), mix));
    }

    private static int mixWhiteChannel(int channel, int mix) {
        return channel + ((255 - channel) * mix + 127) / 255;
    }

    private static int lift(int channel) {
        // Keep dark artwork legible on the capsule's black background.
        return 46 + channel * 209 / 255;
    }
}
