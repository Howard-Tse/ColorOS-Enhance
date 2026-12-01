package dev.howard.colorosenhance;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.provider.Settings;
import android.view.RoundedCorner;
import android.view.View;
import android.view.ViewOutlineProvider;

/** Supplies a rounded first frame to the platform's forward Activity transition. */
public final class RoundedPageEnter {
    private final View decor;
    private final ViewOutlineProvider previousOutline;
    private final boolean previousClip;
    private final Runnable timeout = this::finish;
    private boolean running = true;

    public static RoundedPageEnter begin(Activity owner) {
        if (!ValueAnimator.areAnimatorsEnabled() || owner.isInMultiWindowMode()) return null;
        float scale = 1f;
        try {
            scale = Settings.Global.getFloat(owner.getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, 1f);
        } catch (SecurityException unavailable) {
            // Some firmwares keep transition scale private to Settings.
        }
        if (!(scale > 0f)) return null;
        return new RoundedPageEnter(owner, Math.round(1000 * Math.clamp(scale, 1f, 10f)));
    }

    private RoundedPageEnter(Activity owner, long deadlineMillis) {
        var window = owner.getWindow();
        decor = window.getDecorView();
        previousOutline = decor.getOutlineProvider();
        previousClip = decor.getClipToOutline();

        // Keep an alpha-capable surface for this window. Its content remains opaque once
        // the temporary outline is removed, without changing the surface format mid-frame.
        window.setFormat(PixelFormat.TRANSLUCENT);
        decor.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                if (view.getWidth() > 0 && view.getHeight() > 0)
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius(view));
            }
        });
        decor.setClipToOutline(true);
        decor.postDelayed(timeout, deadlineMillis);
    }

    public void finish() {
        if (!running) return;
        running = false;
        decor.removeCallbacks(timeout);
        decor.setOutlineProvider(previousOutline);
        decor.setClipToOutline(previousClip);
    }

    private static float radius(View view) {
        var insets = view.getRootWindowInsets();
        int radius = Integer.MAX_VALUE;
        if (insets != null) {
            for (int position = RoundedCorner.POSITION_TOP_LEFT; position <= RoundedCorner.POSITION_BOTTOM_LEFT; position++) {
                var corner = insets.getRoundedCorner(position);
                if (corner != null && corner.getRadius() > 0) radius = Math.min(radius, corner.getRadius());
            }
        }
        return radius == Integer.MAX_VALUE ? 28 * view.getResources().getDisplayMetrics().density : radius;
    }
}
