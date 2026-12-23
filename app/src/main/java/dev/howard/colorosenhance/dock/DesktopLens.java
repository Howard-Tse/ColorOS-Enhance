package dev.howard.colorosenhance.dock;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.SurfaceControl;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.glass.BehindLayer;
import dev.howard.colorosenhance.glass.GlassMaterial;
import java.util.Map;

/** A render-thread position marker for one launcher background. */
final class DesktopLens extends Drawable implements AutoCloseable, View.OnAttachStateChangeListener {
    private static int sequence;
    private final View view;
    private final float radius;
    private final DiagnosticPoint point;
    private final BehindLayer layer = new BehindLayer("Desktop" + (++sequence));
    private final SurfaceControl parent;
    private final Object owner;
    private final GlassMaterial material;
    private final GlassMaterial.Shape shape;
    private final BehindLayer.Bounds bounds;
    private float strength = -1;
    private final Runnable confirm = this::confirm;
    private boolean ready, closed;
    private int retries;

    static boolean valid(int w, int h, float r) {
        return w >= 32 && w <= 1600 && h >= 32 && h <= 2400 && r > 0 && r <= Math.min(w, h) / 2f;
    }

    DesktopLens(View view, float r, DiagnosticPoint point, int h, float opacity) throws ReflectiveOperationException {
        this.view = view;
        this.radius = r;
        this.point = point;
        if (view.getContext().checkSelfPermission("android.permission.READ_FRAME_BUFFER") !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) throw new NoSuchMethodException("Wallpaper sampling");
        int w = view.getWidth();
        if (!valid(w, h, r) || h>view.getHeight()) throw new IllegalArgumentException("Lens bounds");
        setBounds(0, 0, w, h);
        parent = DockPostEffect.surface(view);
        owner = DockBackdrop.viewRoot(view);
        if (parent == null || owner == null) throw new IllegalStateException("Missing surface");
        float unit = Math.min(view.getResources().getDisplayMetrics().density, Math.min(w, h) / 70f);
        material = DockCompositor.material(new DockConfig(Map.of()), unit, DockTone.LIGHT_MODE);
        // The suggestions plate and its bevel share the same continuous corner.
        shape = new GlassMaterial.Shape(w, h, r, point == DiagnosticPoint.SUGGEST_GLASS ? 3f : 2.6f);
        bounds = new BehindLayer.Bounds(0, 0, w, h, 1, 1, w, .58f * r);
        try {
            opacity(opacity);
            if (point == DiagnosticPoint.OPEN_FOLDER_GLASS) view.addOnAttachStateChangeListener(this);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            layer.close();
            throw error;
        }
    }

    boolean matches(View target, float r) {
        return matches(target,r,target.getHeight());
    }

    boolean matches(View target, float r, int height) {
        return view == target && radius == r && getBounds().width() == view.getWidth()
                && getBounds().height() == height;
    }

    void park() {
        if (!ready() || strength < 0) return;
        layer.hide();
        strength = -1;
    }

    void opacity(float next) throws ReflectiveOperationException {
        if (closed || strength == next) return;
        layer.show(parent, bounds, -1, material.behind(shape, 1, GlassMaterial.ForegroundRow.NONE,
                GlassMaterial.Occlusion.NONE, next), owner);
        if (strength < 0) {
            // A resumed layer has a fresh position marker. Record it in this
            // frame and verify its position just as on the initial attachment.
            if (ready) view.invalidate();
            ready = false;
            retries = 0;
            view.postOnAnimation(confirm);
        }
        strength = next;
    }

    boolean ready() { return ready && !closed && !layer.trackingFailed(); }
    boolean failed() { return closed || layer.trackingFailed(); }

    private void confirm() {
        if (closed) return;
        if (!view.isAttachedToWindow() || layer.trackingFailed()) {
            fail();
        } else if (layer.positioned()) {
            ready = true;
            point.observed();
            view.invalidate();
        } else if (++retries < 12) {
            view.postOnAnimation(confirm);
        } else fail();
    }

    private void fail() {
        close();
        DiagnosticReporter.report(point, DiagnosticPoint.State.PARTIAL);
    }

    boolean paint(Canvas canvas) {
        if (closed) return false;
        if (layer.trackingFailed() || !canvas.isHardwareAccelerated()) { fail(); return false; }
        try {
            layer.drawPosition(canvas, 0, 0);
            return ready;
        } catch (RuntimeException | LinkageError error) {
            fail();
            return false;
        }
    }

    @Override public void draw(Canvas canvas) { paint(canvas); }
    @Override public void setAlpha(int value) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { close(); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (point == DiagnosticPoint.OPEN_FOLDER_GLASS) view.removeOnAttachStateChangeListener(this);
        view.removeCallbacks(confirm);
        try {
            if (getCallback() != null) view.getOverlay().remove(this);
        } finally {
            layer.close();
            view.invalidate();
        }
    }
}
