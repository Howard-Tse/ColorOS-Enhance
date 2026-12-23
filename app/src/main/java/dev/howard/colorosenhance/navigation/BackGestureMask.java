package dev.howard.colorosenhance.navigation;

import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Apply coverage once, in window coordinates, after ColorOS has rendered the rectangular texture. */
final class BackGestureMask {
    private final Paint erase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outside = new Path();
    private final Rect clip = new Rect();

    BackGestureMask() {
        erase.setBlendMode(BlendMode.DST_OUT);
    }

    void draw(Canvas canvas, Drawable texture, Path mask, RectF bounds) {
        bounds.roundOut(clip);
        if (clip.isEmpty()) return;
        outside.set(mask);
        outside.toggleInverseFillType();
        // Never erase the host canvas or include the stock outline and arrow in this layer.
        int saved = canvas.save();
        try {
            if (!canvas.clipRect(clip)) return;
            canvas.saveLayer(clip.left, clip.top, clip.right, clip.bottom, null);
            int content = canvas.save();
            try {
                texture.draw(canvas);
            } finally {
                canvas.restoreToCount(content);
                canvas.drawPath(outside, erase);
            }
        } finally {
            canvas.restoreToCount(saved);
        }
    }
}
