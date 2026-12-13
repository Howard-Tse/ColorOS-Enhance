package dev.howard.colorosenhance.icons;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Relative ink for the unlit part of a keyguard icon. 255 means the normal artwork. */
final class LockscreenInk {
    private LockscreenInk() {}

    // SOA uses type 2 (full-screen HSL) | 1 (effect enabled). State 1 hides
    // that effect on wake. Oval, ripple and screen-off effects are not uniform.
    static int loss(int type, int state, float progress) {
        if (type != 3 || state != 1 || !Float.isFinite(progress) || progress < 0 || progress >= 1) return 0;
        return Math.round((1 - progress) * 255);
    }

    static final int UNKNOWN = -1;
    private static final int MAX_CORRECTION = 227; // 89% of the way from inactive to fully lit.
    private static final int NORMAL_PEAK = 199;  // 78% leaves room for the white fill.
    private static final int COLOR_PEAK = 166;   // 65% keeps white digits and lightning legible.

    /** Sample only the status-bar end of the existing SystemUI color thumbnail, once per change. */
    static int background(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE) return UNKNOWN;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        // Some builds pass an entire scaled wallpaper and others just the top strip.
        int y = Math.min(h / 2, Math.max(0, w / 16));
        int sum = 0, count = 0;
        for (int i = 0; i < 9; i++) {
            int pixel = bitmap.getPixel(w * (76 + i * 2) / 100, y);
            if (Color.alpha(pixel) < 240) continue;
            sum += 77 * Color.red(pixel) + 150 * Color.green(pixel) + 29 * Color.blue(pixel);
            count++;
        }
        return count == 0 ? UNKNOWN : Math.round(sum / (256f * count));
    }

    // In the HSL pass a light pixel loses L code values before compositing.
    // To keep a fraction k of lit contrast over B, use k + (1-k)*L/(A*(1-B/255)).
    // The white keyguard endpoint A is 204. Allow for clipping, shadows and a
    // wallpaper frame that can arrive one traversal later than the icon row.
    static int detail(int loss, int background) {
        if (loss <= 0) return 255;
        int wall = background == UNKNOWN ? 188 : Math.min(188, background + 9);
        float behind = Math.max(12 + 10 * wall / 188f, wall - loss);
        float correction = loss / (204f * (1 - behind / 255f));
        // Ease out the last quarter of the lift, with no step at the join.
        if (correction < .25f) {
            float t = correction / .25f;
            correction *= t * t * (3 - 2 * t);
        }
        return 255 - Math.min(MAX_CORRECTION, Math.round(255 * correction));
    }

    static int forTint(int detail, int tint) {
        if (detail == 255 || Color.alpha(tint) == 0) return 255;
        return detail + Math.round((255 - detail) * BatteryColors.inferredDark(tint));
    }

    static int inactive(int tint, int base, int detail) {
        int relative = base + ((255 - base) * (255 - detail) + 127) / 255;
        int alpha = (Color.alpha(tint) * relative + 127) / 255;
        return (tint & 0xffffff) | (alpha << 24);
    }

    static int track(BatteryColors colors, int detail) {
        int color = colors.track();
        int base = Color.alpha(color);
        if (detail == 255 || base == 0) return color;
        float x = Math.min(1f, (255 - detail) / (float) MAX_CORRECTION);
        float normal = (NORMAL_PEAK - base) * x * (1.5f - .5f * x);
        float remaining = 1 - x;
        float colored = (COLOR_PEAK - base) * (1 - remaining * remaining * remaining);
        // BatteryColors blends cutout digits into solid digits on a power-state
        // change. Use that same blend even when the user hides the numerals.
        float mix = Color.alpha(colors.digits()) / 255f;
        int alpha = base + Math.round(normal + (colored - normal) * mix);
        return (color & 0xffffff) | (alpha << 24);
    }
}
