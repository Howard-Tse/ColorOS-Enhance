package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Picture;
import android.view.View;
import android.widget.ImageView;

/** A read-only projection of the authorized desktop slot into the keyguard bar. */
final class LockNativeLayer {
    private final NativeCapsuleSelection.Pill pill;
    private final int width, height;
    private final NativeMediaWave.LockSlot wave;
    private final Indicator left, right;
    private final int inset;
    private Bitmap ambientFrame;

    private record Indicator(ImageView image, float x, float y) {
        static Indicator read(View pill, String method) {
            try {
                var parent = pill.getParent();
                var getter = Reflect.method(parent.getClass(),method,ImageView.class);
                ImageView view = (ImageView) Reflect.call(getter,parent);
                if (view == null || view.getParent() != parent || !LockCapsuleContent.drawable(view)) return null;
                return new Indicator(view,view.getX()-pill.getX(),view.getY()-pill.getY());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
        }
        void draw(Canvas canvas, View pill) {
            if (image.getParent() != pill.getParent() || !LockCapsuleContent.drawable(image)) return;
            int save = canvas.save();
            try {
                canvas.translate(x,y);
                if (image.getAlpha() < 1) canvas.saveLayerAlpha(0,0,image.getWidth(),image.getHeight(),
                        Math.round(255*image.getAlpha()));
                image.draw(canvas);
            } finally { canvas.restoreToCount(save); }
        }
    }

    LockNativeLayer(NativeCapsuleSelection.Pill pill, NativeMediaWave.LockSlot wave, boolean indicators) {
        this.pill = pill;
        this.wave = wave;
        View view = pill.view();
        left = indicators ? Indicator.read(view,"getLeftMoon") : null;
        right = indicators ? Indicator.read(view,"getRightMoon") : null;
        int extra = left == null || right == null ? 0 : (int)Math.ceil(Math.max(-left.x(),
                right.x()+right.image().getWidth()-view.getWidth()));
        inset = extra > 0 && extra < view.getHeight() ? extra : 0;
        width = view.getWidth()+2*inset;
        height = pill.view().getHeight();
    }

    int width() { return width; }
    boolean ready() {
        return pill.current() && width == pill.view().getWidth()+2*inset && height == pill.view().getHeight()
                && (wave == null || wave.valid());
    }

    boolean prepare(boolean ambient) {
        if (!ready()) return false;
        if (wave != null) wave.prepare(ambient);
        if (!ambient) return true;
        // A RenderNode would keep references to the live children's display lists.
        // Rasterize only this already authorized view, never the unlocked window.
        Picture frame = new Picture();
        Canvas recording = frame.beginRecording(width,height);
        try { if (!drawBody(recording)) return false; }
        finally { frame.endRecording(); }
        ambientFrame = Bitmap.createBitmap(frame);
        return true;
    }

    private boolean drawBody(Canvas canvas) {
        int save = canvas.save();
        try {
            if (inset > 0) {
                canvas.translate(inset,0);
                left.draw(canvas,pill.view());
                right.draw(canvas,pill.view());
            }
            canvas.clipRect(0,0,pill.view().getWidth(),height);
            if (wave != null) {
                // Replace only the known Lottie slot. All other pixels (including
                // the cover, camera gap and stroke) come from the OEM CapsuleView.
                View view = pill.view();
                if (view.getBackground() != null) {
                    int bg = canvas.save();
                    canvas.clipRect(wave.area);
                    view.getBackground().draw(canvas);
                    canvas.restoreToCount(bg);
                }
                canvas.clipOutRect(wave.area);
            }
            return pill.draw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    boolean draw(Canvas canvas, int w, int h) {
        if (!ready()) return false;
        int save = canvas.save();
        try {
            float ratio = Math.min((float)w/width,(float)h/height);
            canvas.translate((w-width*ratio)/2f,(h-height*ratio)/2f);
            canvas.scale(ratio,ratio);
            if (ambientFrame != null) canvas.drawBitmap(ambientFrame,0,0,null);
            else if (!drawBody(canvas)) return false;
            if (wave == null) return false;
            canvas.translate(inset,0);
            return wave.draw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    String player() { return wave != null && wave.live() ? wave.player : null; }
    boolean needsFrame(MediaWaveEnvelope envelope, boolean settled) {
        return wave != null && wave.needsFrame(envelope,settled);
    }
}
