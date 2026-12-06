package dev.howard.colorosenhance.navigation;

import android.annotation.SuppressLint;
import android.app.BroadcastOptions;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/** A non-interactive navigation panel independent of the moving app and native navbar surfaces. */
final class NavigationQuickSwitchHandle {
    static final String ACTION = "dev.howard.colorosenhance.navigation.QUICK_SWITCH_BOTTOM";
    private static final int NAVIGATION_BAR_PANEL = 2024;
    private static final long MAX_GESTURE_MS = 12_000, MAX_SETTLE_MS = 750, RESTORE_GRACE_MS = 120;
    private final NativeNavigationOverview overview;
    private final Handler ui;
    private long gesture = -1, lastGesture = -1;
    private long releasedAt;
    private boolean released, recentsFinished, restored, rotating, ready;
    private volatile boolean holding;
    private BottomView panel;
    private WindowManager window;
    private final Runnable finish = this::clear;

    NavigationQuickSwitchHandle(NativeNavigationOverview overview, Handler ui) {
        this.overview = overview;
        this.ui = ui;
    }

    static boolean keepBottom(int initial, int current) {
        return NavigationTransitionEdge.knownRotation(initial) && initial == current;
    }

    boolean holding() { return holding; }

    boolean masksNativeHandle() { return holding && ready; }

    void update(long id, boolean begin, int rotation) {
        if (id <= 0 || id > SystemClock.uptimeMillis()) return;
        if (!begin) {
            if (id == gesture && holding) {
                if (released) return;
                released = true;
                releasedAt = SystemClock.uptimeMillis();
                scheduleFinish();
            }
            return;
        }
        if (id <= lastGesture || !overview.canKeepLaunch()) return;
        View source = overview.renderedHandle();
        if (source == null || source.getDisplay() == null || source.getWidth() <= 0 || source.getHeight() <= 0
                || !keepBottom(rotation, source.getDisplay().getRotation())) return;
        if (holding && panel != null && keepBottom(panel.rotation, rotation) && !rotating) {
            startGesture(id);
            if (ready) acknowledge(panel);
            else panel.invalidate();
            return;
        }
        clear();
        var params = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, source.getHeight(),
                NAVIGATION_BAR_PANEL, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM;
        params.setFitInsetsTypes(0);
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        params.setTitle("ColorOS Enhance quick switch handle");
        try {
            Context panelContext = panelContext(source);
            window = panelContext.getSystemService(WindowManager.class);
            if (window == null) return;
            panel = new BottomView(panelContext, rotation);
            window.addView(panel, params);
            startGesture(id);
        } catch (RuntimeException unavailable) {
            Log.w("COSNavigation", "Could not open the quick switch navigation panel", unavailable);
            clear();
        }
    }

    @SuppressLint("WrongConstant") // SystemUI uses the framework-only TYPE_NAVIGATION_BAR_PANEL.
    private static Context panelContext(View source) {
        return source.getContext().createWindowContext(source.getDisplay(), NAVIGATION_BAR_PANEL, null);
    }

    private void startGesture(long id) {
        holding = true;
        lastGesture = gesture = id;
        released = recentsFinished = restored = false;
        ui.removeCallbacks(finish);
        ui.postDelayed(finish, MAX_GESTURE_MS);
    }

    void rotating() {
        if (!holding || rotating) return;
        rotating = true;
        ready = true;
        if (panel != null) {
            panel.setAlpha(0f);
            acknowledge(panel);
        }
        overview.refreshQuickSwitchPaint();
        scheduleFinish();
    }

    void settled() {
        if (!holding) return;
        recentsFinished = true;
        scheduleFinish();
    }

    void nativeRestored() {
        if (!holding) return;
        restored = true;
        scheduleFinish();
    }

    private void scheduleFinish() {
        if (!released) return;
        ui.removeCallbacks(finish);
        long deadline = releasedAt + MAX_SETTLE_MS;
        if (!rotating && recentsFinished && (restored || !overview.navSurfaceCarried()))
            deadline = Math.min(deadline, SystemClock.uptimeMillis() + RESTORE_GRACE_MS);
        ui.postAtTime(finish, deadline);
    }

    void cancel(long id) { if (id == gesture) clear(); }

    void clear() {
        ui.removeCallbacks(finish);
        holding = ready = released = recentsFinished = restored = rotating = false;
        var old = panel;
        var manager = window;
        panel = null;
        window = null;
        if (old != null && manager != null) {
            try { manager.removeViewImmediate(old); }
            catch (IllegalArgumentException ignored) { }
        }
        overview.refreshQuickSwitchPaint();
    }

    private void acknowledge(View view) {
        var options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
        try {
            view.getContext().sendBroadcast(new Intent(ACTION).setPackage("com.android.launcher")
                    .putExtra("gesture", gesture), NavigationQuickSwitchPreview.HANDOFF_PERMISSION, options.toBundle());
        } catch (RuntimeException ignored) { }
    }

    private final class BottomView extends View {
        final int rotation;
        private boolean waitingForFrame;

        BottomView(Context context, int rotation) {
            super(context);
            this.rotation = rotation;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onConfigurationChanged(Configuration configuration) {
            super.onConfigurationChanged(configuration);
            if (getDisplay() != null && !keepBottom(rotation, getDisplay().getRotation())) rotating();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!holding || rotating || getDisplay() == null || !keepBottom(rotation, getDisplay().getRotation())) return;
            View source = overview.renderedHandle();
            if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) return;
            int save = canvas.save();
            try {
                canvas.translate((getWidth() - source.getWidth()) / 2f, getHeight() - source.getHeight());
                NativeNavigationAppearance.drawTransitionSnapshot(source, canvas, Float.NaN, true);
            } finally { canvas.restoreToCount(save); }
            if (ready || waitingForFrame) return;
            waitingForFrame = true;
            Runnable committed = () -> ui.post(() -> {
                if (panel != this || !holding) return;
                ready = true;
                overview.refreshQuickSwitchPaint();
                acknowledge(this);
            });
            if (isHardwareAccelerated()) getViewTreeObserver().registerFrameCommitCallback(committed);
            else postOnAnimation(committed);
        }
    }
}
