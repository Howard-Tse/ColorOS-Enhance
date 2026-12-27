package dev.lsposed.fluidcloud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.List;

/** One native material, with a fixed left edge and a fixed vertical center throughout the transition. */
@android.annotation.SuppressLint("ViewConstructor") // Built by the shade adapter with its live page indicator.
final class NotificationFolderPanel extends FrameLayout {
    static final float MAX_STEP = .12f;
    final FrameLayout indicator, controls;
    private final View material, dots;
    private final int stripWidth, stripHeight;
    private final Rect bounds = new Rect();
    private final android.graphics.Path capsule=new android.graphics.Path();
    private boolean floating;
    private final NotificationFolderSpring motion = new NotificationFolderSpring(20,MAX_STEP);
    private float feedback;
    private float progress;
    private boolean open, interactive, protectBack;
    private final Rect exclusion = new Rect();

    NotificationFolderPanel(Context context, View dots,boolean liquid) {
        super(context);
        setPivotX(0f);
        float density = getResources().getDisplayMetrics().density;
        stripWidth = Math.round(14*density);
        stripHeight = liquid ? Math.round(82*density) : 2*Math.round(46*density);
        material = liquid ? null : NotificationFolderSurface.background(this,true);
        this.dots = dots;
        indicator = new FrameLayout(context);
        indicator.setClipChildren(false);
        indicator.addView(dots,new LayoutParams(-1,-1));
        addView(indicator,new LayoutParams(stripWidth,stripHeight));
        controls = new FrameLayout(context) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                // During contraction, new presses belong to the narrow strip or the underlying list.
                if (event.getActionMasked()==MotionEvent.ACTION_DOWN && (!open
                        || progress<.5f && inStrip(event.getX(),event.getY()))) return false;
                return super.dispatchTouchEvent(event);
            }
        };
        addView(controls,new LayoutParams(-1,-1));
        render(0f);
    }

    void setInteractive(boolean value, boolean guard) {
        if (interactive==value && guard==protectBack) return;
        interactive=value;
        protectBack=guard;
        updateExclusion();
    }

    private void updateExclusion() {
        boolean protect=interactive && protectBack && getHeight()>0;
        int top=open ? 0 : indicator.getTop();
        int bottom=open ? getHeight() : indicator.getBottom();
        int width=open ? getWidth() : stripWidth;
        if (!protect) {
            if (exclusion.isEmpty()) return;
            exclusion.setEmpty();
            setSystemGestureExclusionRects(List.of());
        } else if (exclusion.left!=0 || exclusion.top!=top || exclusion.right!=width || exclusion.bottom!=bottom) {
            exclusion.set(0,top,width,bottom);
            setSystemGestureExclusionRects(List.of(new Rect(exclusion)));
        }
    }

    boolean inStrip(float x,float y) {
        return x>=0 && x<stripWidth && y>=indicator.getTop() && y<indicator.getBottom();
    }

    boolean hit(float x,float y) {
        return interactive && (open ? x>=0 && y>=bounds.top && x<bounds.right && y<bounds.bottom : inStrip(x,y));
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN && !hit(event.getX(),event.getY())) return false;
        return super.dispatchTouchEvent(event);
    }

    void transition(boolean expand,boolean animate) {
        open=expand;
        feedback=0;
        indicator.setImportantForAccessibility(expand ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : IMPORTANT_FOR_ACCESSIBILITY_YES);
        controls.setImportantForAccessibility(expand ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
            motion.reset(expand ? 1 : 0);
            render(motion.value());
        } else {
            motion.aim(expand ? 1 : 0);
            invalidate();
        }
        updateExclusion();
    }

    void confirmFlick() {
        if (!open && ValueAnimator.areAnimatorsEnabled()) {
            feedback=.135f;
            motion.aim(1f);
            invalidate();
        }
    }

    boolean advance(float seconds,boolean animate) {
        if (!animate) {
            if (motion.moving() || feedback>0f) transition(open,false);
            return false;
        }
        if (feedback>0f && (feedback-=seconds)<=0f) motion.aim(0f);
        if (motion.moving()) {
            motion.step(seconds);
            render(motion.value());
        }
        return motion.moving() || feedback>0f;
    }

    float progress() { return progress; }
    int surfaceWidth() { return bounds.width(); }
    Rect surfaceBounds() { return bounds; }

    void setFloating(boolean value) {
        if (floating==value) return;
        floating=value;
        invalidate();
    }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        if (!floating || material==null) {
            super.dispatchDraw(canvas);
            return;
        }
        float radius=bounds.width()*.5f;
        capsule.rewind();
        capsule.addRoundRect(0,bounds.top,bounds.right,bounds.bottom,radius,radius,android.graphics.Path.Direction.CW);
        int save=canvas.save();
        try {
            canvas.clipPath(capsule);
            super.dispatchDraw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom) {
        int w=right-left, h=bottom-top;
        int compact=Math.min(h,stripHeight), y=(h-compact)/2;
        indicator.layout(0,y,stripWidth,y+compact);
        controls.layout(0,0,w,h);
        updateExclusion();
        render(progress);
    }

    // Only the material changes bounds. The shade, list and buttons keep their measured sizes.
    private void render(float value) {
        progress = value;
        int w = getWidth(), h = getHeight();
        int width = stripWidth + Math.round((w-stripWidth)*value);
        int compact = Math.min(h,stripHeight);
        int height = compact + Math.round((h-compact)*value);
        int y = (h-height)/2;
        bounds.set(0,y,width,y+height);
        if (w>0 && h>0) {
            if (material!=null) {
                int left = ((LayoutParams)material.getLayoutParams()).leftMargin;
                material.layout(left,y,width,y+height);
            }
            controls.setClipBounds(bounds);
        }
        float mix = Math.max(0f,Math.min(1f,(value-.16f)/.62f));
        mix = mix*mix*(3f-2f*mix);
        dots.setTranslationX((width-stripWidth)*.5f);
        dots.setScaleY(1f+value*.6f);
        dots.setAlpha(1f-mix);
        controls.setAlpha(mix);
        controls.setVisibility(value==0f ? INVISIBLE : VISIBLE);
    }

    @Override protected void onDetachedFromWindow() {
        setInteractive(false,false);
        feedback=0;
        motion.reset(0);
        super.onDetachedFromWindow();
    }
}
