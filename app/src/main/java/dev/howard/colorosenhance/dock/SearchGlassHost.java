package dev.howard.colorosenhance.dock;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.PowerManager;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewTreeObserver;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.glass.BehindLayer;
import dev.howard.colorosenhance.glass.GlassMaterial;

import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.SEARCH_GLASS;

/** One window-local lens below the launcher. The original view owns every foreground draw and touch. */
final class SearchGlassHost implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnWindowFocusChangeListener, ViewTreeObserver.OnWindowVisibilityChangeListener {
    final View view;
    private final SearchGlassHooks.Api api;
    private final SearchGlass config;
    private final DockConfig style;
    private final Runnable release;
    private final BehindLayer layer = new BehindLayer("Search");
    private final RectF local = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DesktopBlur blur;
    private final DesktopBlur.Pass blurPass = new DesktopBlur.Pass();
    private final int[] origin = new int[2];
    private final PowerManager power;
    private final KeyguardManager keyguard;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) resetSurface();
            view.invalidate();
        }
    };
    private boolean registered, night, ready, drawn, broken, replacing, parked;
    private Canvas drawing;
    private SurfaceControl surface;
    private int radius, height;
    private float opacity;
    private SearchGlass.Finish finish;
    private Frame last;
    private SearchGlassMotion.Plate plate;
    volatile SearchGlassMotion.Animation motion;
    private boolean handedOff;

    record Frame(float x, float y, int width, int height, int radius, float sx, float sy, float alpha) {
        static Frame place(RectF rect, int radius, int x, int y, float sx, float sy, float alpha,
                           int windowWidth, int windowHeight) {
            float left = x + sx * rect.left, top = y + sy * rect.top;
            int w = Math.round(rect.width()), h = Math.round(rect.height());
            if (!(alpha > 0 && sx > 0 && sy > 0 && radius > 0 && w >= h && h >= 2)
                    || !Float.isFinite(left + top + sx + sy + alpha + rect.width() + rect.height())
                    || left < 0 || top < 0 || left + w * sx > windowWidth || top + h * sy > windowHeight) return null;
            return new Frame(left, top, w, h, Math.min(radius, h / 2), sx, sy, Math.min(1, alpha));
        }
    }

    SearchGlassHost(View view, SearchGlassHooks.Api api, SearchGlass config, DockConfig style, Runnable release) {
        this.view = view;
        blur = new DesktopBlur(view);
        this.api = api;
        this.config = config;
        this.style = style;
        this.release = release;
        power = view.getContext().getSystemService(PowerManager.class);
        keyguard = view.getContext().getSystemService(KeyguardManager.class);
    }

    LauncherBuild attach() throws ReflectiveOperationException {
        Context context = view.getContext();
        LauncherBuild build = LauncherBuild.resolve(context);
        if (context.checkSelfPermission("android.permission.READ_FRAME_BUFFER") != PackageManager.PERMISSION_GRANTED)
            throw new NoSuchMethodException("Indicator renderer");
        IntentFilter events = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        events.addAction(Intent.ACTION_USER_PRESENT);
        context.registerReceiver(screen, events, Context.RECEIVER_NOT_EXPORTED);
        registered = true;
        view.addOnAttachStateChangeListener(this);
        ViewTreeObserver tree = view.getViewTreeObserver();
        tree.addOnPreDrawListener(this);
        tree.addOnWindowFocusChangeListener(this);
        tree.addOnWindowVisibilityChangeListener(this);
        ready = available();
        return build;
    }

    private boolean available() {
        Display display = view.getDisplay();
        if (!view.isShown() || view.getWindowVisibility() != View.VISIBLE
                || display == null || display.getDisplayId() != Display.DEFAULT_DISPLAY
                || display.getRotation() != Surface.ROTATION_0 || view.getRootView().getWidth() >= view.getRootView().getHeight())
            return false;
        for (View v = view; v != null; v = v.getParent() instanceof View parent ? parent : null) {
            if (!(v.getAlpha() > 0 && v.getScaleX() > 0 && v.getScaleY() > 0)
                    || v.getRotation() != 0 || v.getRotationX() != 0 || v.getRotationY() != 0) return false;
        }
        return true;
    }

    private Frame placement() {
        float sx = 1, sy = 1, alpha = opacity;
        for (View v = view; v != null; v = v.getParent() instanceof View parent ? parent : null) {
            sx *= v.getScaleX();
            sy *= v.getScaleY();
            alpha *= v.getAlpha();
        }
        view.getLocationInWindow(origin);
        View root = view.getRootView();
        return Frame.place(local, radius, origin[0], origin[1], sx, sy, alpha, root.getWidth(), root.getHeight());
    }

    View begin(Canvas canvas) throws ReflectiveOperationException {
        if (broken || drawing != null || !canvas.isHardwareAccelerated()) return null;
        if (!ready) { hide(); return null; }
        View child = api.background(view);
        if (child == null) {
            hide();
            DiagnosticReporter.report(SEARCH_GLASS, State.NATIVE);
            return null;
        }
        if (!layer.visible() && !DockWallpaperLayer.unlocked(power, keyguard)) return null;
        SurfaceControl root = DockPostEffect.surface(view);
        if (root == null) { resetSurface(); return null; }
        if (surface != root || (last != null && !layer.visible())) {
            resetSurface();
            surface = root;
        }
        return beginRecording(canvas, child, layer.visible());
    }

    View beginRecording(Canvas canvas, View child, boolean layerVisible) throws ReflectiveOperationException {
        replacing = last != null && layerVisible;
        // A previously submitted plate can resume on this same surface. Wait for
        // the actual plate pass to submit it: Breeno can still request alpha zero.
        if (parked) {
            replacing = !local.isEmpty() && local.equals(api.bounds().get(view))
                    && radius == (int) api.radius().invoke(view);
        }
        if (replacing) api.visibility().invoke(child, View.INVISIBLE);
        drawing = canvas;
        drawn = false;
        return replacing ? child : null;
    }

    void paint(Canvas canvas, int alpha) throws ReflectiveOperationException {
        if (drawing != canvas) return;
        drawn = true;
        local.set((RectF) api.bounds().get(view));
        radius = (int) api.radius().invoke(view);
        float blend = api.opacity().getFloat(view);
        opacity = Math.clamp(alpha / 255f, 0f, 1f) * Math.clamp(blend, 0f, 1f);
        Frame frame = placement();
        if (frame == null) {
            // A repeated zero must not hide the moving lens between animation frames.
            if (alpha == 0) handOff();
            else hide();
            if (opacity > 0) {
                parked = false;
                if (replacing) view.postInvalidateOnAnimation();
            }
            return;
        }
        boolean dark = (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (finish == null || height != frame.height || night != dark) {
            night = dark;
            height = frame.height;
            finish = config.finish(style, night, height);
            last = null;
        }
        show(frame);
        if (!replacing) {
            view.postInvalidateOnAnimation();
            return;
        }
        // The launcher's canvas already applies parent opacity and the page transition fade.
        if (blur.active()) {
            blurPass.update(blur,view,local.left,local.top,opacity);
            blurPass.draw(canvas,local.left,local.top,finish.optics(),
                    new GlassMaterial.Shape(frame.width,frame.height,frame.radius,2),SEARCH_GLASS);
        }
        paint.setColor(finish.color());
        paint.setAlpha(Math.round(paint.getAlpha() * Math.clamp(alpha / 255f, 0f, 1f)));
        canvas.drawRoundRect(local, frame.radius, frame.radius, paint);
    }

    private synchronized void show(Frame frame) throws ReflectiveOperationException {
        handedOff = false;
        if (frame.equals(last) && layer.visible()) return;
        var bounds = new BehindLayer.Bounds(frame.x, frame.y, frame.width, frame.height,
                frame.sx, frame.sy, Math.max(frame.width, view.getWidth()), frame.radius);
        submit(bounds, frame.alpha);
        if (plate == null || plate.width() != frame.width || plate.height() != frame.height
                || plate.radius() != frame.radius || plate.color() != finish.color()) {
            View root = view.getRootView();
            plate = new SearchGlassMotion.Plate(frame.width, frame.height, root.getWidth(), root.getHeight(),
                    frame.radius, finish.color());
        }
        if (last == null && !parked) DiagnosticReporter.report(SEARCH_GLASS, State.ACTIVE);
        parked = false;
        last = frame;
    }

    private void submit(BehindLayer.Bounds bounds, float alpha) throws ReflectiveOperationException {
        var shape = new GlassMaterial.Shape(bounds.width(), bounds.height(), bounds.clipRadius(), 2);
        byte[] uniforms = finish.optics().behind(shape, 1, GlassMaterial.ForegroundRow.NONE,
                GlassMaterial.Occlusion.NONE, alpha);
        layer.show(surface, bounds, -1, uniforms);
    }

    // Icon recording and the animation transaction can run off the view thread.
    // Share only the last successfully submitted geometry and the existing surface.
    synchronized SearchGlassMotion.Plate motionPlate() {
        return plate != null && surface != null && surface.isValid() && layer.registered()
                && DockWallpaperLayer.unlocked(power, keyguard) ? plate : null;
    }

    synchronized void beginMotion(SearchGlassMotion.Animation next) {
        if (plate == next.plate) motion = next;
    }

    private synchronized void handOff() {
        if (handedOff) return;
        hide();
        handedOff = true;
    }

    synchronized void move(SearchGlassMotion.Animation active, Matrix transform, Rect crop,
                           SurfaceControl.Transaction transaction) throws ReflectiveOperationException {
        if (motion != active || !handedOff || !parked || plate != active.plate) return;
        if (transaction == null || !active.icon.isValid() || !surface.isValid()
                || !active.map(transform, crop)) {
            layer.hide();
            return;
        }
        var bounds = active.bounds();
        if (!layer.visible()) submit(bounds, 1);
        layer.moveWith(transaction, bounds);
    }

    synchronized void endMotion(Object icon) {
        if (motion == null || motion.icon != icon) return;
        motion = null;
        if (handedOff) hide();
    }

    void end(Canvas canvas) {
        if (drawing != canvas) return;
        drawing = null;
        if (!drawn) throw new IllegalStateException("Missing indicator background pass");
    }

    @Override public boolean onPreDraw() {
        if (broken) return true;
        try {
            boolean visible = available();
            if (visible) blur.update();
            else blur.clear();
            if (blurPass.update(blur,view,local.left,local.top,opacity)) view.invalidate();
            if (ready != visible) {
                ready = visible;
                view.invalidate();
            }
            if (!visible) hide();
            else if (last != null) {
                // Parent translations and scales can reuse the indicator display list.
                Frame next = placement();
                if (!layer.visible()) {
                    resetSurface();
                    view.invalidate();
                } else if (next == null) {
                    hide();
                    view.invalidate();
                } else show(next);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            resetSurface();
            view.invalidate();
            DiagnosticReporter.unavailable(SEARCH_GLASS, e);
        }
        return true;
    }

    private synchronized void hide() {
        handedOff = false;
        if (last != null) parked = layer.visible();
        layer.hide();
        last = null;
    }

    private synchronized void resetSurface() {
        // ViewRootImpl can reuse a SurfaceControl wrapper across window lifetimes.
        // A valid child of the previous surface will never reach the new window.
        motion = null;
        blur.clear();
        blurPass.clear();
        plate = null;
        handedOff = false;
        layer.close();
        surface = null;
        last = null;
        parked = false;
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        if (!focus && !DockWallpaperLayer.unlocked(power, keyguard)) { ready = false; resetSurface(); }
        view.invalidate();
    }
    @Override public void onWindowVisibilityChanged(int visibility) {
        if (visibility != View.VISIBLE) { ready = false; resetSurface(); }
        view.invalidate();
    }
    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { release.run(); }

    void close() {
        drawing = null;
        view.removeOnAttachStateChangeListener(this);
        ViewTreeObserver tree = view.getViewTreeObserver();
        if (tree.isAlive()) {
            tree.removeOnPreDrawListener(this);
            tree.removeOnWindowFocusChangeListener(this);
            tree.removeOnWindowVisibilityChangeListener(this);
        }
        if (registered) view.getContext().unregisterReceiver(screen);
        resetSurface();
        view.invalidate();
    }
}
