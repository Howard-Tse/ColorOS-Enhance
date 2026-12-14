package dev.lsposed.fluidcloud;

import android.content.res.Configuration;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.WindowInsets;

/** Maps the display's top cutout into the capsule, including mirrored and lowered capsules. */
final class CapsuleMarqueeCutout {
    interface Projection { void capsuleToWindow(View capsule, Matrix matrix); }

    private final int[] location = new int[2];
    private final float[] origin = new float[2];
    private final Matrix matrix = new Matrix(), inverse = new Matrix();

    static RectF screen(Rect system, int widthDp, float density, int displayWidth, int statusHeight,
                        boolean portrait) {
        if (system != null && !system.isEmpty()) {
            if (widthDp == 0) return new RectF(system);
            float half = widthDp * density / 2;
            return new RectF(system.exactCenterX() - half, system.top, system.exactCenterX() + half, system.bottom);
        }
        if (!portrait || widthDp <= 0 || displayWidth <= 0 || statusHeight <= 0) return null;
        float left = (displayWidth - widthDp * density) / 2;
        return new RectF(left, 0, displayWidth - left, statusHeight);
    }

    private static RectF screen(View view, int widthDp) {
        var display = view.getDisplay();
        var cutout = display == null ? null : display.getCutout();
        Rect top = cutout == null ? null : cutout.getBoundingRectTop();
        var resources = view.getResources();
        var metrics = resources.getDisplayMetrics();
        int height = 0;
        if (widthDp > 0 && (top == null || top.isEmpty())) {
            var insets = view.getRootWindowInsets();
            if (insets != null) height = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
            if (height <= 0) height = Math.round(32 * metrics.density);
        }
        return screen(top, widthDp, metrics.density, metrics.widthPixels, height,
                resources.getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT);
    }

    RectF measuredHole(View capsule, int widthDp, int width, int height, int overflowY) {
        RectF hole = screen(capsule, widthDp);
        if (hole == null) return null;
        // Before the first layout assume the normal centred status-bar position.
        if (capsule.isLaidOut()) {
            capsule.getLocationOnScreen(location);
            float center = location[0] + capsule.getWidth() / 2f;
            float top = location[1] + overflowY;
            if (!hole.intersects(center - width / 2f, top, center + width / 2f, top + height)) return null;
        }
        return hole;
    }

    RectF local(View capsule, View output, RectF body, int widthDp) {
        return local(capsule, output, body, widthDp, false);
    }

    RectF local(View capsule, View output, RectF body, int widthDp, boolean scaling) {
        RectF hole = screen(capsule, widthDp);
        if (hole == null) return null;
        float screenLeft = hole.left, screenRight = hole.right;
        matrix.reset();
        if (output instanceof Projection projection) {
            projection.capsuleToWindow(capsule, matrix);
            output.getLocationOnScreen(location);
            matrix.postTranslate(location[0], location[1]);
        } else {
            capsule.transformMatrixToGlobal(matrix);
            capsule.getLocationOnScreen(location);
            origin[0] = origin[1] = 0;
            matrix.mapPoints(origin);
            matrix.postTranslate(location[0] - origin[0], location[1] - origin[1]);
        }
        if (!matrix.invert(inverse)) return null;
        inverse.mapRect(hole);
        hole.offset(capsule.getScrollX(), capsule.getScrollY());
        if (scaling) {
            // Layout uses the settled strip while the native shell rebounds.
            // Preserve the measured split through small rounding and zoom changes,
            // but keep following the display cutout for off-centre capsules.
            hole.offset(body.centerX() - capsule.getWidth() / 2f - capsule.getScrollX(), 0);
            var metrics = capsule.getResources().getDisplayMetrics();
            float origin = body.centerX() - metrics.widthPixels / 2f;
            if (Math.abs(hole.centerX() - origin - (screenLeft + screenRight) / 2f) <= metrics.density) {
                hole.left = screenLeft + origin;
                hole.right = screenRight + origin;
            }
        }
        return RectF.intersects(hole, body) ? hole : null;
    }
}
