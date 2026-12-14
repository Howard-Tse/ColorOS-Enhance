package dev.lsposed.fluidcloud;

import android.graphics.Matrix;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** A lockscreen page drag changes the visible bounds, not the intrinsic
 * height used to place the clock. Only the final page requests a stack layout. */
final class NotificationPagerPreview implements ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnDrawListener {
    record Bounds(Class<?> child, Method get, Method set) {
        static Bounds resolve(ClassLoader loader, Class<?> row) {
            try {
                Class<?> child = Reflect.type(loader, "com.android.systemui.statusbar.notification.row.ExpandableView");
                if (child.isAssignableFrom(row)) return new Bounds(child,
                        Reflect.method(child, "getActualHeight", int.class),
                        Reflect.method(row, "setActualHeight", void.class, int.class, boolean.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // Keep the settled-only keyguard behaviour on older layouts.
            }
            return null;
        }
    }

    private final Bounds bounds;
    private final ViewGroup row;
    private final View pages;
    private final NotificationStackProjection projection;
    private final ArrayList<Follower> shifted = new ArrayList<>();
    private int start, applied, targetHeight;
    private boolean updating;

    NotificationPagerPreview(Bounds bounds, ViewGroup row, View pages, NotificationStackProjection projection) {
        this.bounds = bounds;
        this.row = row;
        this.pages = pages;
        this.projection = projection;
    }

    boolean updating() { return updating; }

    @Override public void onDraw() {
        // ExpandableViewState may run *after* our pre-draw callback on release.
        // Only repair a reset to the original clip. Never lay out views, modify
        // the observer list or notify the height listener during drawing.
        if (start == 0 || updating || applied == start || pages.getParent() != row) return;
        try {
            if ((int) Reflect.call(bounds.get(), row) == start)
                Reflect.call(bounds.set(), row, applied, false);
        } catch (RuntimeException | LinkageError unavailable) {
            // Allow the next layout to take over.
        }
    }

    void move(int height, int destination) {
        if (updating || height <= 0 || pages.getWidth() <= 0 || pages.getHeight() <= 0
                || !(row.getParent() instanceof ViewGroup stack)) return;
        int actual = (int) Reflect.call(bounds.get(), row);
        if (start == 0) {
            if (actual <= 0 || actual != pages.getHeight()) return;
            start = applied = actual;
            row.getViewTreeObserver().addOnPreDrawListener(this);
            row.getViewTreeObserver().addOnDrawListener(this);
            for (int i = 0; i < stack.getChildCount(); i++) {
                View child = stack.getChildAt(i);
                if (child == row || !bounds.child().isInstance(child) || child.getVisibility() != View.VISIBLE
                        || child.getY() <= row.getY() || child.getAnimationMatrix() != null) continue;
                if (projection != null && !bounds.set().getDeclaringClass().isInstance(child)
                        && !projection.ordinary().isInstance(child)) continue;
                int visible = (int) Reflect.call(bounds.get(), child);
                if (visible > 0) shifted.add(new Follower(child, visible));
            }
        }
        if (actual != applied && actual != start) { finish(); return; }
        if (destination > 0 && destination != targetHeight && destination != start) {
            targetHeight = destination;
            project(stack);
        }
        if (actual == height && pages.getHeight() == height) return;
        updating = true;
        try {
            layoutPages(height);
            // ExpandableView.setActualHeight(..., false) updates the native clip,
            // corner radii and background without notifying the stack listener.
            if (actual != height) Reflect.call(bounds.set(), row, height, false);
            applied = height;
            for (int i = shifted.size() - 1; i >= 0; i--) {
                Follower follower = shifted.get(i);
                if (follower.view.getParent() != stack || !follower.move(height - start, targetHeight - start)) {
                    follower.restore();
                    shifted.remove(i);
                }
            }
        } finally { updating = false; }
    }

    private void project(ViewGroup stack) {
        if (projection == null || shifted.isEmpty()) return;
        var layout = projection.layout(stack);
        if (layout == null) return;
        float next = row.getTranslationY() + targetHeight + layout.gap();
        for (int i = 0; i < shifted.size(); i++) {
            Follower follower = shifted.get(i);
            follower.target = projection.place(layout, next, follower.height, follower.view);
            next += follower.height + layout.gap();
        }
    }

    static final class Follower {
        final View view;
        final int height;
        final float y, scale;
        final Matrix matrix = new Matrix();
        NotificationStackProjection.Placement target;

        Follower(View view, int height) {
            this.view = view;
            this.height = height;
            y = view.getTranslationY();
            scale = view.getScaleX();
        }

        boolean move(int delta, int extent) {
            Matrix current = view.getAnimationMatrix();
            if (current != null && !matrix.equals(current)) return false;
            if (delta == 0) { restore(); return true; }
            if (target == null || extent == 0 || scale <= 0) {
                matrix.setTranslate(0, delta);
            } else {
                float fraction = Math.clamp((float) delta / extent, 0f, 1f);
                float factor = 1f + (target.scale() / scale - 1f) * fraction;
                // The animation matrix acts on the row after its native translation.
                // Scaling around the local origin also scales the whole stack offset.
                matrix.setScale(factor, factor, view.getTranslationX() + view.getWidth() * .5f, y + height * .5f);
                matrix.postTranslate(0, (target.y() - y) * fraction);
            }
            view.setAnimationMatrix(matrix);
            return true;
        }

        void restore() {
            if (matrix.equals(view.getAnimationMatrix())) view.setAnimationMatrix(null);
        }
    }

    @Override public boolean onPreDraw() {
        // A stack pass on touch release can restore the original clip after
        // the pager callback, while the pager is still settling. Only repair
        // our own starting height, never another native height transition.
        if (start == 0 || updating) return true;
        try {
            int actual = (int) Reflect.call(bounds.get(), row);
            if (pages.getParent() != row || actual != start && actual != applied) {
                finish();
            } else if (actual != applied || pages.getHeight() != applied) {
                updating = true;
                layoutPages(applied);
                if (actual != applied) Reflect.call(bounds.set(), row, applied, false);
            }
        } catch (RuntimeException | LinkageError failure) {
            try { finish(); } catch (RuntimeException | LinkageError ignored) { }
        } finally { updating = false; }
        return true;
    }

    private void layoutPages(int height) {
        if (pages.getHeight() == height || pages.getParent() != row) return;
        int width = pages.getWidth(), left = pages.getLeft(), top = pages.getTop();
        pages.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        pages.layout(left, top, left + width, top + height);
    }

    void finish() { finish(0); }

    void finish(int selectedHeight) {
        if (start == 0) return;
        updating = true;
        try {
            var observer = row.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnPreDrawListener(this);
                observer.removeOnDrawListener(this);
            }
            for (Follower child : shifted) child.restore();
            shifted.clear();
            int actual = (int) Reflect.call(bounds.get(), row);
            int target = selectedHeight > 0 ? selectedHeight : start;
            if (actual != target && (actual == applied || actual == start))
                Reflect.call(bounds.set(), row, target, false);
            layoutPages(target);
        } finally {
            start = applied = targetHeight = 0;
            updating = false;
        }
    }
}
