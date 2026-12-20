package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;

/** No authentication hooks or window overlays. Never start or cancel a launcher animator. */
final class DockTransitions {
    private final View seat;
    private DockConfig c;
    private DockMotion.Frame frame=DockMotion.Frame.IDLE;
    private ValueAnimator motion, widthAnim, visibility, switcher;
    private float hidden;
    private DockMotion.Frame overview=DockMotion.Frame.IDLE;
    private Animator host;
    private boolean landing;
    private final Runnable landed=this::finishLanding;
    private boolean locked;
    private float width,widthTarget,opacity=1;
    private final AnimatorListenerAdapter endListener=new AnimatorListenerAdapter() {
        @Override public void onAnimationCancel(Animator a) {if (host==a) cancelMotion();}
        @Override public void onAnimationEnd(Animator a) {
            if (host!=a) return;
            if (c.on(GESTURE)) cancelMotion();
            else unlink();
            // Let the native end listeners finish writing the final transform.
            landing=true;
            seat.postOnAnimation(landed);
        }
    };
    DockTransitions(View seat) {this.seat=seat;}
    void configure(DockConfig config) { reset(); c=config; }
    boolean switching() {return overview!=DockMotion.Frame.IDLE;}
    boolean follows(Animator a) { return host!=null && host==a; }
    boolean unlocking() { return host!=null || landing; }
    private void finishLanding() {
        landing=false;
        seat.invalidate();
    }
    DockMotion.Frame frame() {return switching()?overview:frame;}
    float opacity() {return opacity;}
    float width() {return width;}
    private static ValueAnimator clock(int ms) {
        ValueAnimator a=ValueAnimator.ofFloat(0,1);
        a.setInterpolator(null);
        a.setDuration(ms);
        return a;
    }
    private void unlink() {
        if(host!=null) host.removeListener(endListener);
        host=null;
    }
    void cancelMotion() {
        seat.removeCallbacks(landed);
        landing=false;
        unlink();
        if (motion!=null) motion.cancel();
        motion=null; locked=false; frame=DockMotion.Frame.IDLE;
        seat.invalidate();
    }
    void reset() {
        cancelMotion();
        if (widthAnim!=null) widthAnim.cancel();
        if (visibility!=null) visibility.cancel();
        if (switcher!=null) switcher.cancel();
        switcher=null; hidden=0; overview=DockMotion.Frame.IDLE;
        widthAnim=null; visibility=null; width=0; widthTarget=0; opacity=1;
    }
    void resize(float target,boolean animate) {
        if (widthTarget==target) return;
        widthTarget=target;
        if (widthAnim!=null) widthAnim.cancel();
        if (!animate || width==0 || Math.abs(width-target)<1 || !c.on(RESIZE) || c.get(ANIM_MS)==0
                || !ValueAnimator.areAnimatorsEnabled()) {width=target;return;}
        float initial=width;
        widthAnim=clock(c.get(ANIM_MS));
        widthAnim.addUpdateListener(a->{
            float t=DockMotion.progress(c,a.getAnimatedFraction());
            width=Math.clamp(initial+(target-initial)*t,1f,Math.max(initial,target));
            seat.invalidate();
        });
        widthAnim.start();
    }
    void show(boolean show,boolean animate) {
        if(visibility!=null) visibility.cancel();
        float target=show?1:0;
        if (!animate || opacity==target || !ValueAnimator.areAnimatorsEnabled() || c.get(ANIM_MS)==0) {
            opacity=target;
            seat.invalidate();
            return;
        }
        float start=opacity;
        visibility=clock(c.get(ANIM_MS));
        visibility.addUpdateListener(a->{
            opacity=Math.clamp(start+(target-start)*DockMotion.progress(c,a.getAnimatedFraction()),0f,1f);
            seat.invalidate();
        });
        visibility.start();
    }
    private void switchProgress(float value) {
        hidden=Math.clamp(value,0f,1f);
        overview=DockMotion.recents(c,seat.getHeight(),hidden);
        seat.invalidate();
    }

    void recents(boolean entering,boolean animate) {
        if (switcher!=null) switcher.cancel();
        switcher=null;
        float from=hidden, to=entering?1:0;
        int duration=Math.round(c.get(entering?RECENTS_IN:RECENTS_OUT)*Math.abs(to-from));
        if (!animate || duration==0 || !ValueAnimator.areAnimatorsEnabled()) {
            switchProgress(to);
            return;
        }
        switcher=clock(duration);
        switcher.addUpdateListener(a->switchProgress(from+(to-from)*DockMotion.progress(c,a.getAnimatedFraction())));
        switcher.start();
    }

    void sleep() {
        if(locked) return;
        recents(false,false);
        DockMotion.Frame start=frame;
        cancelMotion();
        if (!c.enabled || c.get(LOCK)==0 || !ValueAnimator.areAnimatorsEnabled()) return;
        locked=true;
        motion=clock(c.get(LOCK_MS));
        motion.addUpdateListener(a->{
            frame=DockMotion.lock(c,seat.getHeight(),a.getAnimatedFraction(),start);
            seat.invalidate();
        });
        motion.start();
        observed("lock");
    }
    void wakeIfSkipped() { if (locked) cancelMotion(); }

    void unlock(Animator launcherAnimation) {
        if (follows(launcherAnimation)) return;
        recents(false,false);
        cancelMotion();
        if(!c.enabled || launcherAnimation==null || !launcherAnimation.isStarted() || !seat.isAttachedToWindow()
                || !ValueAnimator.areAnimatorsEnabled()) return;
        observed("unlock");
        host=launcherAnimation;
        host.addListener(endListener);
        boolean follow=c.on(GESTURE);
        // The default trajectory already comes from the hotseat's RenderNode.
        // A second fade on the UI thread can expose it before the delayed
        // native spring starts, then hide it again when its first value lands.
        if (c.get(UNLOCK)==1 || (follow && c.get(UNLOCK)==0 && c.get(TRAVEL)==100 &&
                c.get(SCALE)==100 && c.get(ALPHA)==0)) return;
        int duration=follow ? (int)Math.clamp(launcherAnimation.getTotalDuration(),0L,1800L) : c.get(UNLOCK_MS);
        if (follow && duration==0) duration=520;
        if(duration==0) return;
        float initialY=Math.max(0,seat.getTranslationY());
        float distance=seat.getHeight();
        motion=clock(duration);
        motion.setStartDelay(follow?0:c.get(DELAY));
        frame=follow ? DockMotion.follow(c,initialY,initialY,seat.getAlpha(),0)
                : DockMotion.unlock(c,distance,0,initialY,seat.getAlpha(),false);
        seat.invalidate();
        motion.addUpdateListener(a->{
            float y=seat.getTranslationY(), alpha=seat.getAlpha();
            float elapsed=a.getAnimatedFraction();
            frame=follow ? DockMotion.follow(c,initialY,y,alpha,elapsed)
                    : DockMotion.unlock(c,distance,elapsed,y,alpha,false);
            seat.invalidate();
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (motion==a) {
                    if (host==null || !host.isStarted()) unlink();
                    frame=DockMotion.Frame.IDLE; motion=null; seat.invalidate();
                }
            }
        });
        motion.start();
    }
    private static void observed(String event) {
        DiagnosticReporter.report(DiagnosticPoint.DOCK_MOTION,DiagnosticPoint.State.ACTIVE);
        DiagnosticReporter.detail(DiagnosticPoint.DOCK_MOTION,DiagnosticPoint.State.ACTIVE,event);
    }
}
