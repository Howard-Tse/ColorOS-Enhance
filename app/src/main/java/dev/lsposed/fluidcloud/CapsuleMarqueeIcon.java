package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Picture;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;
import java.lang.ref.WeakReference;

/** A live icon for this draw, or the last complete image while the plugin rebinds the slot. */
record CapsuleMarqueeIcon(int width, int height, ImageView image, Picture snapshot) {
    static CapsuleMarqueeIcon live(ImageView image, boolean measuring) {
        if (image == null) return null;
        return measuring ? new CapsuleMarqueeIcon(image.getMeasuredWidth(), image.getMeasuredHeight(), image, null)
                : new CapsuleMarqueeIcon(image.getWidth(), image.getHeight(), image, null);
    }

    void draw(Canvas canvas, float x, float y, Path circle) {
        if (image != null) {
            if (image.getVisibility() != View.VISIBLE || image.getDrawable() == null || image.getAlpha() <= 0f) return;
            if (image.getAlpha() == 1f && image.getMatrix().isIdentity()) {
                NativeCapsuleMarquee.drawIcon(canvas, image, x, y, circle);
                return;
            }
            int save = canvas.save();
            try {
                canvas.translate(x, y);
                canvas.concat(image.getMatrix());
                if (image.getAlpha() < 1f)
                    canvas.saveLayerAlpha(0, 0, width, height, Math.round(255 * image.getAlpha()));
                NativeCapsuleMarquee.drawIcon(canvas, image, 0, 0, circle);
            } finally { canvas.restoreToCount(save); }
            return;
        }
        int save = canvas.save();
        try {
            canvas.translate(x, y);
            canvas.drawPicture(snapshot);
        } finally { canvas.restoreToCount(save); }
    }

    /** Never keep a strong reference to the plugin's view hierarchy or mutable drawable. */
    static final class Saved {
        private final WeakReference<ImageView> source;
        private final WeakReference<Drawable> drawable;
        private final int generation, width, height;
        final CapsuleMarqueeIcon fallback;
        long expiresAt = -1;

        Saved(ImageView image) {
            source = new WeakReference<>(image);
            drawable = new WeakReference<>(image.getDrawable());
            generation = generation(image.getDrawable());
            width = image.getWidth();
            height = image.getHeight();
            fallback = recordIcon(image);
        }

        private static CapsuleMarqueeIcon recordIcon(ImageView image) {
            // Record the actual crop, tint and any clone badge once, before the same
            // ImageView is cleared. No pixel readback or reference to the view is needed.
            try {
                Picture picture = new Picture();
                Canvas recording = picture.beginRecording(image.getWidth(), image.getHeight());
                try { NativeCapsuleMarquee.drawIcon(recording, image, 0, 0, new Path()); }
                finally { picture.endRecording(); }
                return new CapsuleMarqueeIcon(picture.getWidth(), picture.getHeight(), null, picture);
            } catch (RuntimeException | LinkageError unsupported) {
                // Keep drawing the live image without retrying a failed recording every frame.
                return null;
            }
        }

        ImageView source() { return source.get(); }

        boolean matches(ImageView image) {
            return expiresAt < 0 && source.get() == image && drawable.get() == image.getDrawable()
                    && generation == generation(image.getDrawable())
                    && width == image.getWidth() && height == image.getHeight();
        }

        private static int generation(Drawable drawable) {
            return drawable instanceof BitmapDrawable bitmap && bitmap.getBitmap() != null
                    ? bitmap.getBitmap().getGenerationId() : 0;
        }
    }
}
