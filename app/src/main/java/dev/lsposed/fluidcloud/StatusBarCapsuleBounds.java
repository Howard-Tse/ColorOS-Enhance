package dev.lsposed.fluidcloud;

import android.graphics.RectF;
import android.view.View;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Footprint of a capsule drawn outside its native status bar window. Main thread only. */
public final class StatusBarCapsuleBounds {
    private static final WeakHashMap<View, StatusBarCapsuleBounds> byWindow = new WeakHashMap<>();

    private final RectF screenBounds = new RectF();
    private final int[] location = new int[2];
    private WeakReference<View> window = new WeakReference<>(null);

    void update(View host, View surface, RectF bounds) {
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
            return;
        }

        surface.getLocationOnScreen(location);
        float left = bounds.left + location[0], right = bounds.right + location[0];
        float top = bounds.top + location[1], bottom = bounds.bottom + location[1];
        if (byWindow.get(root) == this && screenBounds.left == left && screenBounds.top == top
                && screenBounds.right == right && screenBounds.bottom == bottom) return;
        screenBounds.set(left, top, right, bottom);
        byWindow.put(root, this);
        root.invalidate();
    }

    public static boolean read(View statusBar, RectF out, int[] location) {
        StatusBarCapsuleBounds publisher = byWindow.get(statusBar.getRootView());
        if (publisher == null) return false;
        statusBar.getLocationOnScreen(location);
        out.set(publisher.screenBounds);
        out.offset(-location[0], -location[1]);
        return !out.isEmpty();
    }
}
