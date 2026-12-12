package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Path;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Own only the collapsed template's main image. The plugin can reuse it for a native capsule. */
final class NotificationCapsuleIcon {
    private final WeakHashMap<View, WeakReference<ImageView>> bound = new WeakHashMap<>();

    void update(View capsule, boolean converted, boolean badged) {
        View payload = converted && capsule instanceof ViewGroup group ? CapsuleMarqueeContent.visiblePayload(group) : null;
        bind(capsule, converted ? CapsuleMarqueeContent.notificationIcon(payload == null ? capsule : payload) : null, badged);
    }

    void bind(View capsule, ImageView image, boolean badged) {
        var ref = bound.get(capsule);
        ImageView old = ref == null ? null : ref.get();
        if (old != image) restore(old);
        if (image == null) {
            bound.remove(capsule);
            return;
        }
        if (old != image) bound.put(capsule, new WeakReference<>(image));
        var circle = image.getOutlineProvider() instanceof Circle existing ? existing : new Circle(image);
        if (image.getOutlineProvider() != circle) image.setOutlineProvider(circle);
        // Marked icons already contain a circular base and an unclipped overlay.
        circle.badged = badged;
        if (badged) circle.restoreScale(image);
        else circle.fit(image);
        image.setClipToOutline(!badged);
    }

    void clear() {
        for (var ref : bound.values()) restore(ref.get());
        bound.clear();
    }

    private static void restore(ImageView image) {
        if (image != null && image.getOutlineProvider() instanceof Circle circle) {
            image.setOutlineProvider(circle.original);
            image.setClipToOutline(circle.clipped);
            circle.restoreScale(image);
        }
    }

    private static int diameter(View view) {
        return Math.max(0, Math.min(view.getWidth() - view.getPaddingLeft() - view.getPaddingRight(),
                view.getHeight() - view.getPaddingTop() - view.getPaddingBottom()));
    }

    private static int left(View view, int size) {
        return (view.getWidth() + view.getPaddingLeft() - view.getPaddingRight() - size) / 2;
    }

    private static int top(View view, int size) {
        return (view.getHeight() + view.getPaddingTop() - view.getPaddingBottom() - size) / 2;
    }

    private static final class Circle extends ViewOutlineProvider {
        final ViewOutlineProvider original;
        final boolean clipped;
        boolean badged;
        ImageView.ScaleType scale;

        Circle(ImageView view) {
            original = view.getOutlineProvider();
            clipped = view.getClipToOutline();
        }

        void fit(ImageView view) {
            var drawable = view.getDrawable();
            boolean rectangle = drawable != null && drawable.getIntrinsicWidth() > 0 && drawable.getIntrinsicHeight() > 0
                    && drawable.getIntrinsicWidth() != drawable.getIntrinsicHeight();
            if (!rectangle) restoreScale(view);
            else if (view.getScaleType() != ImageView.ScaleType.CENTER_CROP) {
                scale = view.getScaleType();
                view.setScaleType(ImageView.ScaleType.CENTER_CROP);
            }
        }

        void restoreScale(ImageView image) {
            if (scale != null && image.getScaleType() == ImageView.ScaleType.CENTER_CROP) image.setScaleType(scale);
            scale = null;
        }

        @Override public void getOutline(View view, Outline outline) {
            int size = diameter(view), x = left(view, size), y = top(view, size);
            outline.setOval(x, y, x + size, y + size);
        }
    }

    // Direct ImageView.draw calls bypass the RenderNode outline used by drawChild.
    static void clip(Canvas canvas, ImageView image, Path path) {
        if (image.getOutlineProvider() instanceof Circle circle && circle.badged) return;
        int size = diameter(image);
        float radius = size / 2f;
        path.rewind();
        path.addCircle(left(image, size) + radius, top(image, size) + radius, radius, Path.Direction.CW);
        canvas.clipPath(path);
    }
}
