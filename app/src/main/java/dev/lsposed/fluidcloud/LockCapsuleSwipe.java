package dev.lsposed.fluidcloud;

import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** Observe one short horizontal swipe. The system continues to own the entire touch stream. */
final class LockCapsuleSwipe {
    private float x, y;
    private int pointer = -1;
    private boolean horizontal;

    void reset() { pointer = -1; horizontal = false; }
    boolean tracking() { return pointer >= 0; }

    int observe(MotionEvent event, boolean eligible, boolean inside, int slop, float distance) {
        int action = event.getActionMasked();
        if (!eligible || event.getPointerCount() != 1 || action == MotionEvent.ACTION_CANCEL
                || event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
                || (event.getFlags() & (MotionEvent.FLAG_WINDOW_IS_OBSCURED
                        | MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)) != 0) {
            reset();
            return -1;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            reset();
            if (inside) {
                pointer = event.getPointerId(0);
                x = event.getRawX();
                y = event.getRawY();
            }
            return -1;
        }
        if (!tracking() || event.getPointerId(0) != pointer
                || action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP
                || event.getEventTime()-event.getDownTime() >= ViewConfiguration.getLongPressTimeout()) {
            reset();
            return -1;
        }
        float dx = event.getRawX()-x, dy = Math.abs(event.getRawY()-y);
        if (Math.max(Math.abs(dx),dy) > slop) {
            if (Math.abs(dx) < 1.5f*dy) { reset(); return -1; }
            horizontal = true;
        }
        if (action != MotionEvent.ACTION_UP) return -1;
        boolean switchTask = horizontal && Math.abs(dx) >= Math.max(distance,2f*slop);
        reset();
        return switchTask ? dx < 0 ? 0 : 1 : -1;
    }
}
