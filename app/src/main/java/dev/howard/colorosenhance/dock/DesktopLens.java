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
final class DesktopLens extends Drawable implements AutoCloseable {
    private static final DockConfig DEFAULTS = new DockConfig(Map.of());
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
    private DesktopBlur.Pass blurPass;
    private float strength = -1;
    private final Runnable confirm = this::confirm;
    private boolean ready, closed;
    private int retries;

    static boolean valid(int w, int h, float r) {
        return w >= 32 && w <= 1600 && h >= 32 && h <= 2400 && r > 0 && r <= Math.min(w, h) / 2f;
    }

    // Folder plates repeat across the page. Keep the curved ray, magnification
    // and adaptive lighting, without scattering each ray into eight extra taps.
    static GlassMaterial folderMaterial(float unit) {
        var m=DockCompositor.material(DEFAULTS,unit,DockTone.LIGHT_MODE);
        var l=m.lens();
        var ray=new GlassMaterial.Lens(l.path(),l.index(),l.magnification(),0,0,0,l.fill(),
                l.dispersion(),0,l.brightness(),l.saturation(),l.outerBend(),l.bendOverflow());
        return new GlassMaterial(m.bandWidth(),m.depth(),ray,m.light());
    }

    static float unit(View view,int height) {
        return Math.min(view.getResources().getDisplayMetrics().density,Math.min(view.getWidth(),height)/70f);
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
        float unit = unit(view,h);
        material = point==DiagnosticPoint.SUGGEST_GLASS
                ? DockCompositor.material(DEFAULTS,unit,DockTone.LIGHT_MODE) : folderMaterial(unit);
        // The suggestions plate and its bevel share the same continuous corner.
        shape = new GlassMaterial.Shape(w, h, r, point == DiagnosticPoint.SUGGEST_GLASS ? 3f : 2.6f);
        bounds = new BehindLayer.Bounds(0, 0, w, h, 1, 1, w, .58f * r);
        try {
            opacity(opacity);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            close();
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
        if (blurPass!=null && blurPass.clear()) view.invalidate();
        layer.hide();
        strength = -1;
    }

    // Bound optics-only binder updates during long fades. Geometry is still
    // driven on every moving frame by the RenderThread marker.
    static float folderStrength(float opacity) {
        return Math.round(Math.clamp(opacity,0f,1f)*32)/32f;
    }

    void opacity(float next) throws ReflectiveOperationException {
        if (point==DiagnosticPoint.FOLDER_GLASS) next=folderStrength(next);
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

    boolean updateBlur(DesktopBlur source, float localAlpha, boolean confirmed) {
        if (failed()) return blurPass!=null && blurPass.clear();
        if (blurPass==null) {
            if (confirmed && !source.active()) return false;
            blurPass = new DesktopBlur.Pass();
        }
        return blurPass.updatePreview(source,view,localAlpha,confirmed);
    }

    boolean drawBlur(Canvas canvas) {
        if (blurPass==null) return false;
        blurPass.draw(canvas,0,0,material,shape,point);
        return blurPass.drawn();
    }

    private void confirm() {
        if (closed) return;
        if (!view.isAttachedToWindow() || layer.trackingFailed()) {
            fail();
        } else if (layer.positioned()) {
            ready = true;
            if (point==DiagnosticPoint.OPEN_FOLDER_GLASS) {
                point.observed("panel=positioned size="+getBounds().width()+"x"+getBounds().height()+
                        " radius="+radius);
            } else point.observed();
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

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (blurPass!=null) blurPass.clear();
        view.removeCallbacks(confirm);
        try {
            if (getCallback() != null) view.getOverlay().remove(this);
        } finally {
            layer.close();
            view.invalidate();
        }
    }
}
