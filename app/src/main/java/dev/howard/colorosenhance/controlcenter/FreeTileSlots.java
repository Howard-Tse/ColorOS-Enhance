package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import java.util.BitSet;

/** The symbols and tap regions share the same cell map, including the trailing row. */
final class FreeTileSlots extends Drawable {
    private final ViewGroup parent;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final BitSet vacant = new BitSet();
    private final int slop;
    private int left, right, width, pressed = -1;
    private FreeTileGeometry geometry;
    private float downX, downY;
    private boolean visible;

    FreeTileSlots(ViewGroup parent) {
        this.parent = parent;
        slop = ViewConfiguration.get(parent.getContext()).getScaledTouchSlop();
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void clear() {
        if (visible) parent.getOverlay().remove(this);
        visible = false;
        pressed = -1;
        vacant.clear();
    }

    void show(FreeTileGrid grid) {
        width = grid.cell;
        geometry = grid.placed;
        left = grid.left;
        right = grid.right;
        int rows = Math.min(FreeTileLayout.MAX_ROWS,Math.max(geometry.split,FreeTileLayout.height(grid.saved))+1);
        vacant.clear();
        vacant.set(0,rows*4);
        for (var tile : grid.saved) for (int y=0; y<tile.height(); y++) {
            int at = tile.cell()+4*y;
            vacant.clear(at,at+tile.width());
        }
        setBounds(left,geometry.top(0),right+4*width,geometry.end(true));
        if (!visible) {
            parent.getOverlay().add(this);
            visible = true;
        }
        invalidateSelf();
    }

    int hit(float x, float y) {
        if (!visible || !getBounds().contains((int)x,(int)y)) return -1;
        boolean second=geometry.split>0 && x>=right;
        int origin=second?right:left;
        if (x>=origin+4*width) return -1;
        int col = (int)(x-origin)/width, row = geometry.rowAt(y,second);
        if (row < 0) return -1;
        int cell = row*4+col;
        if (!vacant.get(cell)) return -1;
        float dx = x-origin-(col+.5f)*width, dy = y-center(row);
        return dx*dx+dy*dy < width*width*.18f ? cell : -1;
    }

    boolean begin(MotionEvent event, float x, float y) {
        pressed = hit(x,y);
        downX = event.getX();
        downY = event.getY();
        if (pressed < 0) return false;
        invalidateSelf();
        return true;
    }

    int update(MotionEvent event, boolean scrolling) {
        if (pressed < 0) return -1;
        int action = event.getActionMasked();
        boolean cancel = scrolling || action == MotionEvent.ACTION_CANCEL || event.getPointerCount()>1
                || Math.abs(event.getX()-downX)>slop || Math.abs(event.getY()-downY)>slop;
        if (!cancel && action!=MotionEvent.ACTION_UP) return -1;
        int result = !cancel && vacant.get(pressed) ? pressed : -1;
        pressed = -1;
        invalidateSelf();
        return result;
    }

    private float center(int row) {
        return geometry.top(row)+geometry.compact*.5f;
    }

    @Override public void draw(Canvas canvas) {
        for (int cell=vacant.nextSetBit(0); cell>=0; cell=vacant.nextSetBit(cell+1)) {
            float x = (geometry.right(cell/4)?right:left)+(cell%4+.5f)*width, y = center(cell/4);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(pressed==cell ? 0x58ffffff : 0x1affffff);
            canvas.drawCircle(x,y,width*.39f,paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1,width*.009f));
            paint.setColor(0x40ffffff);
            canvas.drawCircle(x,y,width*.39f,paint);
            paint.setStrokeWidth(width*.035f);
            paint.setColor(0xccffffff);
            float radius = width*.096f;
            canvas.drawLine(x-radius,y,x+radius,y,paint);
            canvas.drawLine(x,y-radius,x,y+radius,paint);
        }
    }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
