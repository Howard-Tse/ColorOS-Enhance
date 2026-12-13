package dev.lsposed.fluidcloud;

import android.graphics.RectF;
import android.graphics.Matrix;
import android.view.View;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Footprint of a capsule drawn outside its native status bar window. Main thread only. */
public final class StatusBarCapsuleBounds {
    private static final WeakHashMap<View, StatusBarCapsuleBounds> byWindow = new WeakHashMap<>();
    private static final WeakHashMap<View, Instant> instants = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> statusBars = new WeakHashMap<>();
    private static final WeakHashMap<View, Guard> guards = new WeakHashMap<>();
    private static final WeakHashMap<View, WeakReference<NativeCapsulePosition>> positions = new WeakHashMap<>();
    /** Screen coordinates of the two fixed glyphs, including their requested clearances. */
    public record Guard(int left, int clockTop, int clockBottom, int right, int batteryTop, int batteryBottom) {
        int constrain(int dx, int x1, int top, int x2, int bottom) {
            if (dx < 0 && top < clockBottom && bottom > clockTop)
                return Math.max(dx, Math.min(0, left - x1));
            if (dx > 0 && top < batteryBottom && bottom > batteryTop)
                return Math.min(dx, Math.max(0, right - x2));
            return dx;
        }
    }

    public static void protect(View bar, Guard guard) {
        View window = bar.getRootView();
        Guard old = guard == null ? guards.remove(window) : guards.put(window, guard);
        if (java.util.Objects.equals(old, guard)) return;
        var ref = positions.get(window);
        NativeCapsulePosition position = ref == null ? null : ref.get();
        if (position != null) position.reapply(window);
    }

    static Guard guard(View root, NativeCapsulePosition position) {
        View window = root.getRootView();
        var ref = positions.get(window);
        if (ref == null || ref.get() != position) positions.put(window, new WeakReference<>(position));
        return guards.get(window);
    }
    private static final int[] instantLocation = new int[2];
    private static final Matrix instantMatrix = new Matrix();
    private static final float[] instantOrigin = new float[2];
    private record Instant(int display, int rotation, RectF bounds) {}

    private final RectF screenBounds = new RectF();
    private final int[] location = new int[2];
    private WeakReference<View> window = new WeakReference<>(null);
    private boolean locking;

    void update(View host, View surface, RectF bounds) {
        update(host, surface, bounds, false);
    }

    void update(View host, View surface, RectF bounds, boolean lockExit) {
        View root = bounds == null ? null : host.getRootView();
        View previous = window.get();
        if (previous != root) {
            if (previous != null && byWindow.get(previous) == this) {
                byWindow.remove(previous);
                previous.invalidate();
            }
            window = new WeakReference<>(root);
        }
        if (root == null) {
            screenBounds.setEmpty();
            locking = false;
            return;
        }

        surface.getLocationOnScreen(location);
        float left = bounds.left + location[0], right = bounds.right + location[0];
        float top = bounds.top + location[1], bottom = bounds.bottom + location[1];
        if (byWindow.get(root) == this && screenBounds.left == left && screenBounds.top == top
                && screenBounds.right == right && screenBounds.bottom == bottom && locking == lockExit) return;
        screenBounds.set(left, top, right, bottom);
        locking = lockExit;
        byWindow.put(root, this);
        root.invalidate();
    }

    public static boolean isLockExit(View statusBar) {
        StatusBarCapsuleBounds publisher = byWindow.get(statusBar.getRootView());
        return publisher != null && publisher.locking;
    }

    public static boolean read(View statusBar, RectF out, int[] location) {
        StatusBarCapsuleBounds publisher = byWindow.get(statusBar.getRootView());
        if (publisher == null) return false;
        statusBar.getLocationOnScreen(location);
        out.set(publisher.screenBounds);
        out.offset(-location[0], -location[1]);
        return !out.isEmpty();
    }

    static void instant(View container, View capsule) {
        var display = container.getDisplay();
        Instant next = null;
        if (display != null && capsule != null && capsule.isShown() && capsule.getWidth() > 0
                && capsule.getHeight() > 0 && capsule.getAlpha() > 0 && container.getAlpha() > 0) {
            var drawable = capsule.getBackground();
            RectF bounds = drawable != null && !drawable.getBounds().isEmpty()
                    ? new RectF(drawable.getBounds()) : new RectF(0, 0, capsule.getWidth(), capsule.getHeight());
            if (bounds.intersect(0, 0, capsule.getWidth(), capsule.getHeight())) {
                instantMatrix.reset();
                capsule.transformMatrixToGlobal(instantMatrix);
                instantOrigin[0] = instantOrigin[1] = 0;
                instantMatrix.mapPoints(instantOrigin);
                instantMatrix.mapRect(bounds);
                capsule.getLocationOnScreen(instantLocation);
                bounds.offset(instantLocation[0] - instantOrigin[0], instantLocation[1] - instantOrigin[1]);
                next = new Instant(display.getDisplayId(), display.getRotation(), bounds);
            }
        }
        Instant before = next == null ? instants.remove(container) : instants.put(container, next);
        if (java.util.Objects.equals(next, before)) return;
        for (View bar : statusBars.keySet()) bar.invalidate();
    }

    public static boolean readInstant(View statusBar, RectF out, int[] location) {
        statusBars.put(statusBar, true);
        var display = statusBar.getDisplay();
        if (display == null || instants.isEmpty()) return false;
        statusBar.getLocationOnScreen(location);
        out.setEmpty();
        instants.forEach((view, frame) -> {
            RectF bounds = frame.bounds();
            if (frame.display() == display.getDisplayId() && frame.rotation() == display.getRotation()
                    && view.isShown() && view.getAlpha() > 0 && bounds.bottom > location[1]
                    && bounds.top < location[1] + statusBar.getHeight()) out.union(bounds);
        });
        out.offset(-location[0], -location[1]);
        return !out.isEmpty();
    }
}
