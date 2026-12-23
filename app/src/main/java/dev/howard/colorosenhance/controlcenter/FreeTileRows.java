package dev.howard.colorosenhance.controlcenter;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.FrameLayout;

/** The three slots are local children. Only their native tile views are borrowed from the pool. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed by the panel with a card identity, never inflated.
final class FreeTileRows extends FreeTileSurface.Content {
    private final FrameLayout[] slots=new FrameLayout[3];
    private final String id;
    private final Runnable failed;
    private boolean unavailable,editing;
    private boolean reading;
    private FrameLayout driver;
    private static final int PRESS_ALPHA=54;
    private int lit=-1;
    private Paint light;
    private ValueAnimator fade;
    private boolean release;
    private final Runnable expire=this::clearLight;

    FreeTileRows(Context context,String id,Runnable failed) {
        super(context);
        this.id=id;
        this.failed=failed;
        for (int i=0;i<slots.length;i++) {
            FrameLayout frame=new FrameLayout(context);
            frame.setClipChildren(false);
            frame.setClipToPadding(false);
            slots[i]=frame;
            addView(frame,new LayoutParams(0,0));
        }
    }

    FrameLayout frame(int slot) { return slots[slot]; }

    void reading(boolean value) {
        if (reading==value) return;
        reading=value;
        syncTitles();
    }

    private void syncTitles() {
        for (var frame:slots) {
            var row=FreeTileRow.get(frame);
            if (row!=null) row.sync(reading && hasWindowFocus(),true);
        }
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        syncTitles();
    }

    void editing(boolean value) {
        if (value==editing) return;
        editing=value;
        setImportantForAccessibility(value?IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS:IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (value) {
            clearLight();
            press(null,1,1);
        }
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        return !editing && super.dispatchTouchEvent(event);
    }

    void light(int index) {
        clearLight();
        if (editing || slots[index].getChildCount()==0) return;
        if (light==null) light=new Paint(Paint.ANTI_ALIAS_FLAG);
        lit=index;
        light.setColor((PRESS_ALPHA<<24)|0xffffff);
        invalidate();
    }

    void releaseLight() {
        if (lit<0 || release || fade!=null && fade.isStarted()) return;
        if (!ValueAnimator.areAnimatorsEnabled()) { clearLight();return; }
        release=true;
        // The dialog can hide this view before the next draw. Never replay a
        // pending press when returning to the card.
        postDelayed(expire,ViewConfiguration.getLongPressTimeout());
        invalidate();
    }

    void clearLight() {
        if (lit<0) return;
        removeCallbacks(expire);
        if (fade!=null && fade.isStarted()) fade.cancel();
        release=false;
        lit=-1;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        clearLight();
        super.onDetachedFromWindow();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (lit<0) return;
        // Record the tint in the native launch source itself. Work in pixels
        // and clip the full card at the two dividers, before edit decorations.
        int save=canvas.save();
        int side=getWidth();
        float radius=side*FreeTileRow.RADIUS;
        canvas.clipRect(0,side*FreeTileRow.edge(lit),side,side*FreeTileRow.edge(lit+1));
        canvas.drawRoundRect(0,0,side,side,radius,radius,light);
        canvas.restoreToCount(save);
        if (!release) return;
        release=false;
        removeCallbacks(expire);
        // DOWN and UP can arrive in the same frame. Start fading only after
        // recording a fully lit frame, without holding up the native action.
        if (fade==null) {
            fade=ValueAnimator.ofInt(PRESS_ALPHA,0);
            fade.setStartDelay(ViewConfiguration.getPressedStateDuration());
            fade.setDuration(140);
            fade.addUpdateListener(a->{
                int alpha=(int)a.getAnimatedValue();
                if (alpha==0) lit=-1;
                light.setAlpha(alpha);
                invalidate();
            });
        }
        fade.start();
    }

    // Reuse the native press spring. Cancel it only inside the touched slot
    // so the complete content, including its dividers, scales exactly once.
    void press(View source,float sx,float sy) {
        var next=source!=null && source.getParent() instanceof FrameLayout frame?frame:null;
        if (next!=driver && driver!=null) {
            driver.setScaleX(1);driver.setScaleY(1);driver.resetPivot();
        }
        driver=next;
        if (driver!=null) {
            driver.setPivotX(source.getPivotX());driver.setPivotY(source.getPivotY());
            driver.setScaleX(1f/sx);driver.setScaleY(1f/sy);
        }
        setScaleX(sx);setScaleY(sy);
    }

    @Override protected void onMeasure(int width,int height) {
        int side=MeasureSpec.getSize(width);
        for (int i=0;i<slots.length;i++) {
            var lp=(LayoutParams)slots[i].getLayoutParams();
            lp.width=Math.round(side*.95f);
            lp.height=Math.round(side*.30f);
            lp.leftMargin=(side-lp.width)/2;
            lp.topMargin=FreeTileRow.offset(side,i);
        }
        super.onMeasure(width,height);
    }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        super.onLayout(changed,l,t,r,b);
        if (unavailable || r==l) return;
        try {
            boolean first=true;
            for (int i=0;i<slots.length;i++) {
                FrameLayout frame=slots[i];
                if (frame.getChildCount()==0) continue;
                if (!FreeTileRow.apply(frame,0,0,(r-l)/2,0,r-l,i,first,id))
                    throw new IllegalStateException("Unsupported card content");
                FreeTileRow.get(frame).sync(reading && hasWindowFocus(),true);
                first=false;
            }
        } catch (RuntimeException | LinkageError error) {
            // Do not remove views from a hierarchy in the middle of layout.
            unavailable=true;
            post(failed);
        }
    }
}
