package dev.lsposed.fluidcloud;

/** One pointer stream. Slots are frozen until release. Vertical drags can continue outside the strip. */
final class NotificationFolderGesture {
    enum Result { WAIT, OPEN, PREVIEW, SELECT, CANCEL }
    private final int slop, row;
    private float downX, downY, origin, focus;
    private float upper, lower;
    private boolean fromStrip, preview;
    private int pointer = -1, slot;

    NotificationFolderGesture(int slop, int row) {
        this.slop = slop;
        this.row = row;
    }

    boolean active() { return pointer >= 0; }
    int slot() { return slot; }
    float focus() { return focus; }
    static int slot(float y,int height,int last) {
        return Math.max(0,Math.min(last,(int)Math.floor(y / height)));
    }

    void start(int id, float x, float y, boolean strip, int initial, float railTop) {
        pointer = id;
        downX = x;
        downY = y;
        fromStrip = strip;
        preview = false;
        slot = initial;
        focus = initial;
        origin = strip ? y - (initial + .5f) * row : railTop;
        upper=lower=Float.NaN;
    }

    // With a middle-of-screen start on the last page the virtual first row may be off screen.
    // Preserve the initial 1:1 travel, then gradually map the remaining distance to the visible end.
    void fitStrip(float firstTop,int rows,float screenHeight) {
        if (!fromStrip) return;
        upper=Math.max(0,Math.min(firstTop,downY-row));
        lower=Math.min(screenHeight,Math.max(firstTop+rows*row,downY+row));
    }

    private float local(float y,int last) {
        float delta=y-downY, relative=y-origin;
        if (delta<0 && upper>origin) {
            float t=Math.min(1,-delta/Math.max(1,downY-upper));
            return relative-(upper-origin)*t*t;
        }
        float end=origin+(last+1)*row;
        if (delta>0 && end>lower) {
            float t=Math.min(1,delta/Math.max(1,lower-downY));
            return relative+(end-lower)*t*t;
        }
        return relative;
    }

    Result hold() {
        if (!active()) return Result.CANCEL;
        preview = true;
        return Result.PREVIEW;
    }

    Result update(int id, float x, float y, int last, boolean release) {
        if (id != pointer || !active()) return Result.CANCEL;
        // Resolve direction once. After a drag or hold, only the vertical position selects a page.
        if (!preview) {
            float dx = Math.abs(x-downX), dy = Math.abs(y-downY);
            if (dx > slop && dx >= dy) return Result.CANCEL;
            if (dy <= slop) return release ? (fromStrip ? Result.OPEN : Result.SELECT) : Result.WAIT;
            preview = true;
        }
        float local = local(y,last);
        // A small dead band at each boundary keeps a resting finger from alternating between pages.
        float band = Math.min(slop * .5f, row * .08f);
        if (local < slot * row - band || local > (slot+1) * row + band)
            slot = slot(local,row,last);
        float raw=Math.max(0,Math.min(last,local/row-.5f));
        focus=raw+(slot-raw)*.4f;
        return release ? Result.SELECT : Result.PREVIEW;
    }

    int scrollDirection(float y, int last) {
        float local = local(y,last);
        if (slot == last && local > (last + .65f) * row) return 1;
        if (slot == 0 && local < row * .35f) return -1;
        return 0;
    }

    void clear() {
        pointer = -1;
        preview = false;
    }
}
