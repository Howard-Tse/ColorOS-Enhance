package dev.howard.colorosenhance.navigation;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import java.lang.ref.WeakReference;

/** A non-interactive overlay confined to the settings window that owns the slider. */
@SuppressLint("ViewConstructor") // Created only for an existing window, never inflated from XML.
public final class BackGesturePreview extends View {
    private static WeakReference<BackGesturePreview> active = new WeakReference<>(null);
    private final ViewGroup host;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final Runnable fade = () -> animate().alpha(0f).setDuration(200).withEndAction(this::remove).start();
    private int percent;

    private BackGesturePreview(ViewGroup host) {
        super(host.getContext());
        this.host = host;
        dp = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        TypedValue accent = new TypedValue();
        boolean resolved = getContext().getTheme().resolveAttribute(android.R.attr.colorAccent, accent, true);
        fill.setColor(resolved && accent.isColorType() ? accent.data : 0xff327aff);
        fill.setAlpha(210);
        outline.setColor(0xbfffffff);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(dp);
    }

    public static void show(View anchor, int percent) {
        if (anchor == null || !anchor.isAttachedToWindow() || !(anchor.getRootView() instanceof ViewGroup root)
                || root.getWidth() == 0 || root.getHeight() == 0) return;
        BackGesturePreview bars = active.get();
        if (bars == null || bars.host != root || !bars.isAttachedToWindow()) {
            if (bars != null) bars.remove();
            bars = new BackGesturePreview(root);
            root.getOverlay().add(bars);
            active = new WeakReference<>(bars);
        }
        bars.layout(0, 0, root.getWidth(), root.getHeight());
        bars.percent = percent;
        bars.removeCallbacks(bars.fade);
        bars.animate().cancel();
        bars.setAlpha(1f);
        bars.invalidate();
        bars.postDelayed(bars.fade, 900);
    }

    public static void dismiss(View anchor) {
        BackGesturePreview bars = active.get();
        if (bars != null && anchor != null && bars.host == anchor.getRootView()) bars.remove();
    }

    private void remove() {
        removeCallbacks(fade);
        animate().cancel();
        host.getOverlay().remove(this);
        if (active.get() == this) active.clear();
    }

    @Override protected void onDraw(Canvas canvas) {
        WindowInsets insets = host.getRootWindowInsets();
        Insets safe = insets == null ? Insets.NONE : insets.getInsets(WindowInsets.Type.systemBars()
                | WindowInsets.Type.displayCutout() | WindowInsets.Type.mandatorySystemGestures());
        int top = Math.max(safe.top, BackGestureHeight.top(getHeight(), percent));
        int bottom = getHeight() - safe.bottom;
        if (bottom <= top) return;
        drawBar(canvas, 2 * dp, top, bottom);
        drawBar(canvas, getWidth() - 8 * dp, top, bottom);
    }

    private void drawBar(Canvas canvas, float left, float top, float bottom) {
        float right = left + 6 * dp, radius = 3 * dp;
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, fill);
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, outline);
    }
}
