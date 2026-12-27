package dev.lsposed.fluidcloud;

import android.os.Handler;
import android.view.View;

/** Skip recording the transparent home stack after layout. Restore before revealing any rows. */
final class NotificationFolderDrawPause implements Runnable {
    private final View stack;
    private final Handler main;
    private boolean pending = true;

    private NotificationFolderDrawPause(View stack, Handler main) {
        this.stack = stack;
        this.main = main;
    }

    static NotificationFolderDrawPause begin(View stack, Handler main, boolean gestureActive) {
        // A live preview still owns the pointer and relies on the stack being shown.
        if (gestureActive || stack.getTransitionAlpha() != 0f || stack.getVisibility() != View.VISIBLE
                || !stack.isAttachedToWindow() || !stack.isHardwareAccelerated()
                || !(stack.getParent() instanceof View parent)) return null;
        var pause = new NotificationFolderDrawPause(stack, main);
        // The main queue runs this after the current traversal, even if there's no next animator tick.
        if (!main.post(pause)) return null;
        stack.setTransitionVisibility(View.INVISIBLE);
        parent.invalidate();
        return pause;
    }

    void restore() {
        if (!pending) return;
        main.removeCallbacks(this);
        run();
    }

    @Override public void run() {
        if (!pending) return;
        pending = false;
        if (stack.getVisibility() != View.INVISIBLE) return;
        stack.setTransitionVisibility(View.VISIBLE);
        stack.invalidate();
        if (stack.getParent() instanceof View parent) parent.invalidate();
    }
}
