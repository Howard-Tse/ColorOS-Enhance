package dev.lsposed.fluidcloud;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** drawChild records the replacement in the parent, outside the label's display list. */
final class CapsuleMarqueeRedraw {
    private final WeakHashMap<ViewGroup, Watch> hosts = new WeakHashMap<>();

    void drawn(ViewGroup host, View output) {
        if (!host.isAttachedToWindow()) return;
        Watch watch = hosts.computeIfAbsent(host, Watch::new);
        if (watch.output.get() != output) watch.output = new WeakReference<>(output);
        watch.pending = false;
    }

    void remove(ViewGroup host) {
        Watch watch = hosts.remove(host);
        if (watch != null) watch.close(host);
    }

    void clear() {
        hosts.forEach((host, watch) -> watch.close(host));
        hosts.clear();
    }

    private final class Watch implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        final WeakReference<ViewGroup> parent;
        WeakReference<View> output = new WeakReference<>(null);
        boolean pending;

        Watch(ViewGroup host) {
            parent = new WeakReference<>(host);
            host.addOnAttachStateChangeListener(this);
            host.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override public boolean onPreDraw() {
            ViewGroup host = parent.get();
            if (pending || host == null || !host.isDirty()) return true;
            View target = output.get();
            if (target == null ? !host.isShown() : !target.isShown()) return true;
            // A hidden source can stay dirty for many traversals. Wait for the
            // next recording before asking either window to draw it again.
            pending = true;
            host.invalidate();
            if (target != null) target.invalidate();
            return true;
        }

        void close(View host) {
            host.removeOnAttachStateChangeListener(this);
            var observer = host.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(this);
        }

        @Override public void onViewAttachedToWindow(View host) { }
        @Override public void onViewDetachedFromWindow(View host) { remove((ViewGroup) host); }
    }
}
