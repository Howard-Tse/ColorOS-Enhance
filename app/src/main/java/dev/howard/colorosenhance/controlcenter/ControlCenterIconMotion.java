package dev.howard.colorosenhance.controlcenter;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewTreeObserver;

/** Adds the content-scroll displacement to the native real/mirror icon handoff. */
public final class ControlCenterIconMotion implements AutoCloseable {
    private final View root,header;
    private final MatrixLease real,mirror;
    private final AlphaLease mirrorVisibility;
    private final Rect visible=new Rect();
    private final ViewTreeObserver.OnScrollChangedListener scrolled=this::schedule;
    private final ViewTreeObserver.OnPreDrawListener draw=()->{queued=false;removeDraw();sync();return true;};
    private float fraction=1;
    private int sampledScroll;
    private boolean departing,offscreen,queued,closed;

    ControlCenterIconMotion(View root,View header,View mirror,float fraction){
        this.root=root;this.header=header;real=new MatrixLease(header);this.mirror=new MatrixLease(mirror);mirrorVisibility=new AlphaLease(mirror);
        this.fraction=clamp(fraction);
        root.getViewTreeObserver().addOnScrollChangedListener(scrolled);schedule();
    }
    void fraction(float value){if(!Float.isFinite(value))return;fraction=clamp(value);schedule();}
    void onDown(){
        if(closed || departing)return;
        // The first native collapse frame can already have moved the last
        // visible pixel offscreen. DOWN freezes the rebound at the user's pose.
        sampledScroll=root.getScrollY();
        offscreen=sampledScroll!=0 && outsideHeader();
    }
    private boolean outsideHeader(){return !header.getGlobalVisibleRect(visible) || visible.isEmpty();}
    float reboundScale(View view){
        // Stretch calls this only for an interrupted spring. At the top the
        // scroll is already clamped to zero while the spring is still displaced.
        return !closed && !offscreen && (view==header || view==mirror.view)?fraction:1;
    }
    void schedule(){
        if(closed)return;
        // A hidden panel may not get another pre-draw until it opens again.
        // Release suppression now, so the next ordinary opening is native.
        if(root.getVisibility()!=View.VISIBLE){removeDraw();queued=false;reset();return;}
        // Only the handoff from a scrolled panel needs an extra pre-draw pass.
        if(!departing && (fraction>=1 || root.getScrollY()==0))return;
        ViewTreeObserver observer=root.getViewTreeObserver();
        if(!queued && observer.isAlive()){
            queued=true;observer.addOnPreDrawListener(draw);
        }
    }
    private void removeDraw(){if(root.getViewTreeObserver().isAlive())root.getViewTreeObserver().removeOnPreDrawListener(draw);}
    void sync(){
        if(closed)return;
        int scroll=root.getScrollY();
        if(root.getVisibility()!=View.VISIBLE){reset();return;}
        if(fraction>=1){reset();return;}
        if(scroll==0 && !departing){reset();return;}
        if(!departing){
            // A content drag or a non-touch close may have no matching DOWN.
            if(scroll!=sampledScroll)offscreen=outsideHeader();
            departing=true;
        }
        if(offscreen){
            // No seamless stand-in for an icon that has already left the
            // viewport. Let the ordinary status bar follow its native fade,
            // even while an interrupted content rebound still has displacement.
            real.restore();mirror.restore();mirrorVisibility.hide();
        }else{
            mirrorVisibility.restore();
            float offset=realOffset(scroll,fraction,false);
            real.apply(offset);mirror.apply(offset);
        }
    }
    private void reset(){
        sampledScroll=0;departing=false;offscreen=false;
        real.restore();mirror.restore();mirrorVisibility.restore();
    }
    /** The relocated icons draw outside the real/mirror animation matrices and need the same displacement. */
    public static float realOffset(int scroll,float fraction,boolean offscreen){return offscreen?0:scroll*(1-clamp(fraction));}
    private static float clamp(float value){return Float.isFinite(value)?Math.max(0,Math.min(1,value)):1;}
    @Override public void close(){
        closed=true;removeDraw();queued=false;
        if(root.getViewTreeObserver().isAlive())root.getViewTreeObserver().removeOnScrollChangedListener(scrolled);
        reset();
    }

    /** Suppress only the QS mirror; never take ownership of the real status bar. */
    static final class AlphaLease {
        private final View view;
        private float baseline;
        private boolean owned;
        AlphaLease(View view){this.view=view;}
        void hide(){
            float current=view.getAlpha();
            if(!owned || current!=0)baseline=current;
            owned=true;if(current!=0)view.setAlpha(0);
        }
        void restore(){if(owned && view.getAlpha()==0)view.setAlpha(baseline);owned=false;}
    }

    /** Separate from translationY, which the native and regional springs own. */
    static final class MatrixLease {
        private final View view;
        private final Matrix baseline=new Matrix(),last=new Matrix(),output=new Matrix();
        private boolean owned,hadBaseline;
        MatrixLease(View view){this.view=view;}
        void apply(float y){
            if(y==0){restore();return;}
            Matrix current=view.getAnimationMatrix();
            if(!owned || current==null || !current.equals(last)){
                hadBaseline=current!=null;
                if(current==null)baseline.reset();else baseline.set(current);
            }
            output.set(baseline);output.postTranslate(0,y);
            if(current==null || !current.equals(output))view.setAnimationMatrix(output);
            last.set(output);owned=true;
        }
        void restore(){
            if(!owned)return;
            Matrix current=view.getAnimationMatrix();
            if(current!=null && current.equals(last))view.setAnimationMatrix(hadBaseline?baseline:null);
            owned=false;
        }
    }
}
