package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

/** A single pair of native controllers. Neither the controllers nor the
 * original icon children are moved out of their native parents. */
final class FreeTileSliders implements View.OnAttachStateChangeListener {
    private final FreeTileSliderApi api;
    private final Matrix matrix=new Matrix();
    private final float[] point=new float[2];
    private View pair,editTarget;
    private Bar light,sound,touched;
    private enum Drag { PENDING, ADJUST, SCROLL }
    private Drag drag=Drag.PENDING;
    private ViewGroup gestureRoot;
    private float startX,startY;
    private int slop;

    FreeTileSliders(FreeTileSliderApi api) { this.api=api; }

    static final class Bar {
        final View slider,track,toggle;
        final float rotation,counter,x,y;
        FreeTileSliderApi.Turn turn;
        boolean requested;

        Bar(View slider,View track,View toggle) {
            this.slider=slider; this.track=track; this.toggle=toggle;
            rotation=slider.getRotation(); counter=toggle.getRotation();
            x=slider.getTranslationX(); y=slider.getTranslationY();
        }

        void position(View pair,boolean lower) {
            int w=slider.getWidth(), h=slider.getHeight();
            float dx=(pair.getWidth()-w)*.5f-slider.getLeft();
            float dy=(lower?pair.getHeight()-w:0)+(w-h)*.5f-slider.getTop();
            if (slider.getRotation()!=90) slider.setRotation(90);
            if (toggle.getRotation()!=-90) toggle.setRotation(-90);
            if (slider.getTranslationX()!=dx) slider.setTranslationX(dx);
            if (slider.getTranslationY()!=dy) slider.setTranslationY(dy);
        }

        void restore() {
            slider.setRotation(rotation);
            slider.setTranslationX(x);
            slider.setTranslationY(y);
            toggle.setRotation(counter);
            track.invalidate();
        }
    }

    static float angle(int height,int compact,int expanded) {
        if (expanded<=compact) return 0;
        return 90f*Math.clamp((expanded-height)/(float)(expanded-compact),0f,1f);
    }

    static Rect centered(Rect source) {
        var rect=new Rect(source);
        rect.offset(-(source.height()+source.width())/2,(source.width()-source.height())/2);
        return rect;
    }

    // Ease between the two native materials while the bar is turning.
    // Finish before the last spring frames, including a mid-turn reversal.
    static int materialAlpha(float degrees) {
        float t=Math.clamp((degrees-12f)/60f,0f,1f);
        return Math.round(255*t*t*(3-2*t));
    }

    static void drawTransition(Canvas canvas,Drawable bg,Drawable fill,Rect src,Rect dst,int edge,int alpha) {
        if (alpha<=0 || src.isEmpty() || dst.isEmpty()) return;
        int save=alpha==255?canvas.save():canvas.saveLayerAlpha(dst.left,dst.top,dst.right,dst.bottom,alpha);
        try {
            if (ControlCenterGlass.active()) {
                // Keep both endcaps circular while the shared surface changes aspect ratio.
                drawMaterial(canvas,bg,dst);
                if (canvas.clipRect(dst.left,Math.max(dst.top,edge),dst.right,dst.bottom))
                    drawMaterial(canvas,fill,dst);
                return;
            }
            canvas.translate(dst.left,dst.top);
            canvas.scale(dst.width()/(float)src.width(),dst.height()/(float)src.height());
            canvas.translate(-src.left,-src.top);
            drawMaterial(canvas,bg,src);
            // Use the live detail's progress, even when the compact control
            // is invisible and has not yet received its next layout.
            float top=src.top+(edge-dst.top)*(float)src.height()/dst.height();
            if (canvas.clipRect(src.left,Math.max(src.top,top),src.right,src.bottom))
                drawMaterial(canvas,fill,src);
        } finally { canvas.restoreToCount(save); }
    }

    // The blur renderer samples in screen space. Cancel the parent rotation
    // *before* drawing a genuinely wide drawable. The native progress clip
    // stays in the seek bar's coordinate space and includes the icon area.
    static void drawMaterial(Canvas canvas,Drawable layer,Rect bounds) {
        Rect old=layer.getBounds();
        int l=old.left,t=old.top,r=old.right,b=old.bottom;
        int save=canvas.save();
        try {
            canvas.translate(bounds.left,bounds.bottom);
            canvas.rotate(-90);
            layer.setBounds(0,0,bounds.height(),bounds.width());
            layer.draw(canvas);
        } finally {
            layer.setBounds(l,t,r,b);
            canvas.restoreToCount(save);
        }
    }

    void show(FreeTileGrid grid) {
        View next=grid.hosts.sliders!=null?grid.pair:null;
        if (next!=pair || pair!=null && (light.slider.getParent()!=pair || sound.slider.getParent()!=pair
                || !light.track.isAttachedToWindow() || !sound.track.isAttachedToWindow())) close();
        if (api==null || next==null || pair!=null) return;
        try {
            var brightness=api.resolve(next,"brightness_slider");
            var volume=api.resolve(next,"qs_volume_slider_layout");
            if (brightness==null || volume==null || brightness.slider==volume.slider) return;
            pair=next;
            light=brightness;
            sound=volume;
            slop=ViewConfiguration.get(next.getContext()).getScaledTouchSlop();
            pair.addOnAttachStateChangeListener(this);
            api.register(light);
            api.register(sound);
            prepare();
        } catch (RuntimeException | LinkageError unsupported) { close(); }
    }

    void prepare() {
        if (pair==null) return;
        light.position(pair,false);
        sound.position(pair,true);
    }

    void close() {
        editTarget=null;
        finishTouch();
        if (pair==null) return;
        pair.removeOnAttachStateChangeListener(this);
        api.release(light);
        api.release(sound);
        pair=null;
        light=sound=null;
    }

    boolean tracking() { return touched!=null; }

    private void finishTouch() {
        touched=null;
        drag=Drag.PENDING;
        if (gestureRoot!=null) {
            gestureRoot.requestDisallowInterceptTouchEvent(false);
            gestureRoot=null;
        }
    }

    private boolean inside(View v,MotionEvent event) {
        if (!v.isShown() || v.getWidth()<=0 || v.getHeight()<=0) return false;
        matrix.reset();
        v.transformMatrixToLocal(matrix);
        point[0]=event.getRawX();
        point[1]=event.getRawY();
        matrix.mapPoints(point);
        return point[0]>=0 && point[0]<v.getWidth() && point[1]>=0 && point[1]<v.getHeight();
    }

    // Let native editing see the entire stream, including the long-press
    // required for dragging. Only a stationary short tap changes direction.
    boolean observe(MotionEvent e,FreeTileGrid grid,boolean editing) {
        int action=e.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            editTarget=null;
            finishTouch();
            if (grid==null || grid.pair==null || !inside(grid.pair,e)) return false;
            startX=e.getRawX();startY=e.getRawY();
            if (editing) {
                if (point[0]<grid.innerSide*.18f && point[1]<grid.innerSide*.18f) return false;
                editTarget=grid.pair;
                slop=ViewConfiguration.get(editTarget.getContext()).getScaledTouchSlop();
            } else if (pair==grid.pair) {
                if (inside(light.slider,e)) touched=light;
                else if (inside(sound.slider,e)) touched=sound;
            }
        } else if (editTarget!=null) {
            if (!editing || grid==null || grid.pair!=editTarget || action==MotionEvent.ACTION_CANCEL
                    || e.getPointerCount()!=1 || e.getEventTime()-e.getDownTime()>=ViewConfiguration.getLongPressTimeout()
                    || Math.abs(e.getRawX()-startX)>slop || Math.abs(e.getRawY()-startY)>slop) editTarget=null;
            if (action==MotionEvent.ACTION_UP && editTarget!=null) {
                editTarget=null;
                return inside(grid.pair,e);
            }
        }
        return false;
    }

    // A rotated layout's screen origin is its top right. The ROM compares raw
    // MOVE coordinates with a vertical rectangle starting there, cancelling
    // even a stationary hold. Keep DOWN and UP native and wait for real travel.
    static boolean stationary(MotionEvent e,float x,float y,int slop) {
        return e.getActionMasked()==MotionEvent.ACTION_MOVE && e.getPointerCount()==1
                && Math.abs(e.getRawX()-x)<=slop && Math.abs(e.getRawY()-y)<=slop;
    }

    boolean route(ControlCenterSession session,MotionEvent e) {
        if (touched==null) return false;
        int action=e.getActionMasked();
        boolean end=action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL;
        try {
            if (action==MotionEvent.ACTION_DOWN) {
                gestureRoot=session.root;
                gestureRoot.requestDisallowInterceptTouchEvent(true);
            }
            if (drag==Drag.PENDING && action==MotionEvent.ACTION_MOVE) {
                if (stationary(e,startX,startY,slop)) return true;
                if (touched.turn==null && session.keepGesture(e)) {
                    drag=Drag.SCROLL;
                    dispatch(session.root,touched.slider,e,true);
                } else drag=Drag.ADJUST;
            }
            if (drag==Drag.SCROLL) session.scrollTouch(e);
            else dispatch(session.root,touched.slider,e,false);
            return true;
        } finally {
            if (end) finishTouch();
        }
    }

    private void dispatch(View root,View target,MotionEvent event,boolean cancel) {
        matrix.reset();
        root.transformMatrixToGlobal(matrix);
        target.transformMatrixToLocal(matrix);
        var copy=MotionEvent.obtain(event);
        try {
            copy.transform(matrix);
            if (cancel) copy.setAction(MotionEvent.ACTION_CANCEL);
            target.dispatchTouchEvent(copy);
        } finally { copy.recycle(); }
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) { close(); }
}
