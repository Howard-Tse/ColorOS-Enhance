package dev.lsposed.fluidcloud;

/** Projects the native panel's travel onto the rail. Only bridge gaps in the system's release frames. */
final class NotificationFolderSlide {
    private static final int ENTER_MS=245, EXIT_MS=145;
    private static final float MAX_STEP=.125f;
    private boolean initialized, settling, pending;
    private float hidden, start, endpoint;
    private long since;

    void reset() {
        initialized=settling=pending=false;
        hidden=0f;
    }

    void update(float offset, int width, long now, boolean animate) {
        if (width<=0 || !Float.isFinite(offset)) { reset(); return; }
        float distance=Math.abs(offset);
        // The rail belongs to the pane covering the centre of the display.
        float target=Math.min(1f,2f*distance/width);
        if (!initialized || !animate) {
            reset();
            initialized=true;
            hidden=target;
            return;
        }
        // A fresh drag immediately takes ownership, including a reversal during the rebound.
        if (distance>0f && distance<width) {
            settling=false;
        } else if (target!=hidden && (!settling || target!=endpoint)) {
            // ColorOS can assign the final panel coordinate in one frame on finger-up.
            settling=true;
            endpoint=target;
            since=now;
            start=hidden;
        }
        float next=target;
        if (settling) {
            float u=Math.min(1f,Math.max(0,now-since)/(endpoint==0f ? (float)ENTER_MS : EXIT_MS));
            float left=1f-u;
            // Ease out on exit. A small overshoot on entry expands towards the inside of the screen.
            float factor=endpoint==0f ? left*left*(2.25f*left-1.25f) : left*left;
            next=endpoint+(start-endpoint)*factor;
            if (u>=1f) settling=false;
        }
        float delta=next-hidden;
        pending=Math.abs(delta)>MAX_STEP;
        hidden=pending ? hidden+Math.copySign(MAX_STEP,delta) : next;
    }

    boolean needsFrame() { return settling || pending; }
    boolean atRest() { return !needsFrame() && hidden==0f; }
    float offset(int railWidth) { return -railWidth*Math.max(0f,hidden); }
    float scale() { return 1f-Math.min(0f,hidden); }
    float opacity() { return 1f-Math.max(0f,hidden); }
}
