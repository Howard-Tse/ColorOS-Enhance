package dev.howard.colorosenhance.controlcenter;

import android.view.View;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;

/** Follow the QS root after SystemUI has applied its expansion and window state. */
final class TileVisibility implements View.OnAttachStateChangeListener,
        ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnWindowVisibilityChangeListener {
    private final Runnable opened, closed;
    private WeakReference<View> root = new WeakReference<>(null);
    private boolean visible;

    TileVisibility(Runnable opened, Runnable closed) {
        this.opened = opened;
        this.closed = closed;
    }

    void watch(View view) {
        View old = root.get();
        if (old != view) {
            clear();
            root = new WeakReference<>(view);
            view.addOnAttachStateChangeListener(this);
            if (view.isAttachedToWindow()) onViewAttachedToWindow(view);
        }
        sync();
    }

    void clear() {
        View old = root.get();
        if (old != null) {
            old.removeOnAttachStateChangeListener(this);
            onViewDetachedFromWindow(old);
        }
        root.clear();
        setVisible(false);
    }

    @Override public void onViewAttachedToWindow(View view) {
        var observer = view.getViewTreeObserver();
        observer.addOnGlobalLayoutListener(this);
        observer.addOnWindowVisibilityChangeListener(this);
        sync();
    }

    @Override public void onViewDetachedFromWindow(View view) {
        var observer = view.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnGlobalLayoutListener(this);
            observer.removeOnWindowVisibilityChangeListener(this);
        }
        setVisible(false);
    }

    @Override public void onGlobalLayout() { sync(); }
    @Override public void onWindowVisibilityChanged(int visibility) {
        if (visibility != View.VISIBLE) setVisible(false);
        else sync();
    }

    boolean sync() {
        View view = root.get();
        setVisible(view != null && view.isAttachedToWindow()
                && view.getWindowVisibility() == View.VISIBLE && view.isShown());
        return visible;
    }

    private void setVisible(boolean next) {
        if (visible == next) return;
        visible = next;
        (next ? opened : closed).run();
    }
}
