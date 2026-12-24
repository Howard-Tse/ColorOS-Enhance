package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedInterface;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** The registered sliders, their detail and the brightness mirror share the
 * ROM's measurement, progress, color and animation. */
final class FreeTileSliderApi {
    private final Method track,icon,draw,location,transition,source,detail,resize;
    private final Method mirrorPosition,mirrorHidden,mirrorOrigin;
    private final FreeTileSliderReturn returns;
    private final Field mirrorFrame;
    private FreeTileSliderMirror mirror;
    private final Field mix,base,active,clip,background,progress;
    private final WeakHashMap<View,WeakReference<FreeTileSliders.Bar>> sources=new WeakHashMap<>();
    private final WeakHashMap<View,WeakReference<FreeTileSliders.Bar>> tracks=new WeakHashMap<>();
    private final WeakHashMap<View,WeakReference<Turn>> details=new WeakHashMap<>();

    private FreeTileSliderApi(ClassLoader loader) throws ReflectiveOperationException {
        String qs="com.oplus.systemui.qs.";
        Class<?> slider=Class.forName(qs+"base.seek.OplusQsBaseToggleSliderLayout",false,loader);
        Class<?> bar=Class.forName(qs+"base.seek.OplusQsVerticalSeekBar",false,loader);
        Class<?> panel=Class.forName(qs+"slider.OplusQsDetailToggleSliderLayout",false,loader);
        Class<?> manager=Class.forName(qs+"slider.OplusQsSliderDetailAnimationManager",false,loader);
        returns=FreeTileSliderReturn.resolve(manager);
        Class<?> views=Class.forName(manager.getName()+"$AnimationViews",false,loader);
        Class<?> controller=Class.forName("com.oplus.systemui.statusbar.policy.OplusQsBrightnessSliderMirrorController",false,loader);
        mirrorPosition=method(controller,"setMirrorTranslationAndSize");
        mirrorHidden=method(controller,"handleMirrorInvisible");
        mirrorOrigin=method(controller,"getOriginView");
        mirrorFrame=field(controller,"mBrightnessMirror");
        if (mirrorPosition.getDeclaringClass()!=controller || mirrorHidden.getDeclaringClass()!=controller
                || mirrorPosition.getReturnType()!=void.class || mirrorHidden.getReturnType()!=void.class
                || !View.class.isAssignableFrom(mirrorOrigin.getReturnType())
                || !ViewGroup.class.isAssignableFrom(mirrorFrame.getType()))
            throw new NoSuchMethodException("QS brightness mirror");
        track=method(slider,"getSlider");
        icon=method(slider,"getToggleView");
        draw=method(bar,"onDraw",Canvas.class);
        mix=field(bar,"isDrawingWithMixColor");
        base=field(bar,"baseMixColorDrawable");
        active=field(bar,"activeMixColorDrawable");
        clip=field(bar,"mClipProgressRect");
        background=field(bar,"mBackgroundRect");
        progress=field(bar,"mProgressRect");
        location=method(manager,"getViewLocation",slider);
        transition=method(manager,"beginTransition",views,Float.class,Float.class,Rect.class,Rect.class);
        source=method(views,"getFromSlider");
        detail=method(views,"getDetailSlider");
        resize=method(panel,"onSizeChanged",int.class,int.class,int.class,int.class);
        if (draw.getDeclaringClass()!=bar || resize.getDeclaringClass()!=panel
                || draw.getReturnType()!=void.class || transition.getReturnType()!=void.class
                || location.getReturnType()!=Rect.class || mix.getType()!=boolean.class
                || !bar.isAssignableFrom(track.getReturnType()) || !View.class.isAssignableFrom(icon.getReturnType())
                || !slider.isAssignableFrom(source.getReturnType()) || !slider.isAssignableFrom(detail.getReturnType())
                || !Drawable.class.isAssignableFrom(base.getType()) || !Drawable.class.isAssignableFrom(active.getType())
                || clip.getType()!=Rect.class || background.getType()!=Rect.class || progress.getType()!=Rect.class)
            throw new NoSuchMethodException("QS slider geometry");
    }

    static FreeTileSliderApi install(ControlCenterModule module,ClassLoader loader) {
        var hooks=new ArrayList<XposedInterface.HookHandle>();
        var protect=XposedInterface.ExceptionMode.PROTECTIVE;
        try {
            var api=new FreeTileSliderApi(loader);
            hooks.add(module.hook(api.draw).setExceptionMode(protect).intercept(chain->{
                var owner=api.tracks.get(chain.getThisObject());
                var bar=owner==null?null:owner.get();
                if (bar!=null && api.paint(bar,(Canvas)chain.getArg(0))) return null;
                View seek=(View)chain.getThisObject();
                var turn=api.details.isEmpty()?null:api.turn(seek);
                // Vertical details do not rotate. Their two layers can be created during onDraw.
                boolean glass=ControlCenterGlass.active() && (turn!=null || api.isDetailTrack(seek));
                if (glass) ControlCenterGlass.track(seek);
                try { return turn!=null && turn.alpha>0 ? turn.paint(chain) : chain.proceed(); }
                finally { if (glass) ControlCenterGlass.track(seek); }
            }));
            hooks.add(module.hook(api.location).setExceptionMode(protect).intercept(chain->{
                Rect rect=(Rect)chain.proceed();
                if (rect==null || !(chain.getArg(0) instanceof View view)) return rect;
                var owner=api.sources.get(view);
                if (owner!=null && owner.get()!=null)
                    return FreeTileSliders.centered(rect);
                var turn=api.turn(view);
                if (turn!=null && view.getRotation()!=0) return turn.unrotated(rect);
                return rect;
            }));
            hooks.add(module.hook(api.transition).setExceptionMode(protect).intercept(chain->{
                Object result=chain.proceed();
                api.begin(chain.getThisObject(),chain.getArg(0),(Rect)chain.getArg(3),(Rect)chain.getArg(4));
                return result;
            }));
            hooks.add(module.hook(api.resize).setExceptionMode(protect).intercept(chain->{
                Object result=chain.proceed();
                var turn=api.turn((View)chain.getThisObject());
                if (turn!=null) turn.update();
                return result;
            }));
            hooks.add(module.hook(api.mirrorPosition).setExceptionMode(protect).intercept(chain->{
                Object result=chain.proceed();
                if (!api.sources.isEmpty()) api.positionMirror(chain.getThisObject());
                return result;
            }));
            // onMirrorHide starts the return fade. Keep the mirror horizontal
            // until the system actually makes it invisible.
            hooks.add(module.hook(api.mirrorHidden).setExceptionMode(protect).intercept(chain->{
                Object result=chain.proceed();
                if (api.mirror!=null && get(api.mirrorFrame,chain.getThisObject())==api.mirror.frame)
                    api.closeMirror();
                return result;
            }));
            for (Method m:new Method[]{api.draw,api.location,api.transition,api.resize,
                    api.mirrorPosition,api.mirrorHidden}) module.deoptimize(m);
            return api;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            return null;
        }
    }

    FreeTileSliders.Bar resolve(View pair,String id) {
        View slider=FreeTileRow.find(pair,id);
        return slider!=null && slider.getParent()==pair ? bar(slider) : null;
    }

    private FreeTileSliders.Bar bar(View slider) {
        if (!track.getDeclaringClass().isInstance(slider)) return null;
        if (!(call(track,slider) instanceof View bar) || !draw.getDeclaringClass().isInstance(bar)
                || !(call(icon,slider) instanceof View toggle) || !Boolean.TRUE.equals(get(mix,bar))) return null;
        return new FreeTileSliders.Bar(slider,bar,toggle);
    }

    private void positionMirror(Object controller) {
        var ref=sources.get(call(mirrorOrigin,controller));
        var owner=ref==null?null:ref.get();
        var frame=(ViewGroup)get(mirrorFrame,controller);
        View child=frame!=null && frame.getChildCount()==1?frame.getChildAt(0):null;
        if (mirror!=null && (mirror.source!=owner || mirror.frame!=frame || mirror.copy.slider!=child))
            closeMirror();
        if (owner==null || child==null || child==owner.slider) return;
        if (mirror==null) {
            var copy=bar(child);
            if (copy==null) return;
            mirror=new FreeTileSliderMirror(owner,frame,copy,this::closeMirror);
            tracks.put(copy.track,new WeakReference<>(copy));
            copy.track.invalidate();
        }
        mirror.align();
    }

    private void closeMirror() {
        if (mirror==null) return;
        tracks.remove(mirror.copy.track);
        mirror.restore();
        mirror=null;
    }

    void register(FreeTileSliders.Bar bar) {
        var ref=new WeakReference<>(bar);
        sources.put(bar.slider,ref);
        tracks.put(bar.track,ref);
        bar.track.invalidate();
    }

    void release(FreeTileSliders.Bar bar) {
        var current=sources.get(bar.slider);
        if (current==null || current.get()!=bar) return;
        sources.remove(bar.slider);
        tracks.remove(bar.track);
        if (mirror!=null && mirror.source==bar) closeMirror();
        if (bar.turn!=null) bar.turn.close();
        bar.restore();
    }

    private boolean paint(FreeTileSliders.Bar owner,Canvas canvas) {
        View bar=owner.track;
        if (!bar.isAttachedToWindow() || !Boolean.TRUE.equals(get(mix,bar))) return false;
        if (!(get(base,bar) instanceof Drawable bg) || !(get(active,bar) instanceof Drawable fill)) {
            // Native onDraw lazily creates the two blur proxies.
            if (!owner.requested) { owner.requested=true; bar.postInvalidateOnAnimation(); }
            return false;
        }
        var bounds=(Rect)get(clip,bar);
        var full=(Rect)get(background,bar);
        var part=(Rect)get(progress,bar);
        if (bounds==null || bounds.isEmpty() || full==null || part==null) return false;
        FreeTileSliders.drawMaterial(canvas,bg,bounds);
        int save=canvas.save();
        try {
            if (canvas.clipRect(full.left,part.top,part.right,full.bottom))
                FreeTileSliders.drawMaterial(canvas,fill,bounds);
        } finally { canvas.restoreToCount(save); }
        return true;
    }

    Drawable material(View seek,boolean fill) {
        return draw.getDeclaringClass().isInstance(seek)?(Drawable)get(fill?active:base,seek):null;
    }

    private boolean isDetailTrack(View seek) {
        View child=seek;
        for (int i=0;i<5 && child.getParent() instanceof View parent;i++) {
            if (resize.getDeclaringClass().isInstance(parent)) return call(track,parent)==seek;
            if (track.getDeclaringClass().isInstance(parent)) return false;
            child=parent;
        }
        return false;
    }

    private Turn turn(View view) {
        var ref=details.get(view);
        return ref==null?null:ref.get();
    }

    private void begin(Object manager,Object views,Rect start,Rect end) {
        if (sources.isEmpty() || views==null || start==null || end==null) return;
        var ref=sources.get(call(source,views));
        var bar=ref==null?null:ref.get();
        if (bar==null || !(call(detail,views) instanceof View target)
                || !resize.getDeclaringClass().isInstance(target)
                || !(call(icon,target) instanceof View toggle)) return;
        var current=turn(target);
        var seek=call(track,target) instanceof View v && draw.getDeclaringClass().isInstance(v)?v:null;
        if (current!=null && current.owner==bar && current.seek==seek) {
            current.arm(manager,start,end);
            current.update();
            return;
        }
        if (current!=null) current.close();
        if (bar.turn!=null) bar.turn.close();
        int length=bar.slider.getHeight();
        int expanded=Math.max(start.height(),end.height());
        if (length<=0 || expanded<=length) return;
        var turn=new Turn(bar,target,toggle,seek,length,expanded);
        bar.turn=turn;
        var binding=new WeakReference<>(turn);
        details.put(target,binding);
        if (seek!=null) details.put(seek,binding);
        target.addOnAttachStateChangeListener(turn);
        turn.arm(manager,start,end);
        // The first visible frame may precede the first size notification.
        turn.rotate(start.height()<end.height()?90:0);
    }

    final class Turn implements View.OnAttachStateChangeListener {
        private final FreeTileSliders.Bar owner;
        private final View slider,icon,seek;
        private final int compact,expanded;
        private FreeTileSliderReturn.Pending pending;
        private int alpha;

        Turn(FreeTileSliders.Bar owner,View slider,View icon,View seek,int compact,int expanded) {
            this.owner=owner; this.slider=slider; this.icon=icon; this.seek=seek;
            this.compact=compact; this.expanded=expanded;
        }

        Object paint(XposedInterface.Chain chain) throws Throwable {
            View card=owner.track;
            if (!card.isAttachedToWindow() || !Boolean.TRUE.equals(get(mix,seek))
                    || !Boolean.TRUE.equals(get(mix,card))
                    || !(get(base,card) instanceof Drawable bg) || !(get(active,card) instanceof Drawable fill)
                    || !(get(clip,card) instanceof Rect src) || src.isEmpty()
                    || !(get(clip,seek) instanceof Rect dst) || dst.isEmpty()
                    || !(get(progress,seek) instanceof Rect part)) return chain.proceed();
            // The detail creates its own blur lazily. Let it draw the underlay
            // during the blend, then use only the compact material at handoff.
            if (alpha<255) chain.proceed();
            FreeTileSliders.drawTransition((Canvas)chain.getArg(0),bg,fill,src,dst,part.top,alpha);
            return null;
        }

        Rect unrotated(Rect rect) {
            double angle=Math.toRadians(slider.getRotation());
            double x=rect.width()*.5, y=rect.height()*.5;
            Rect result=new Rect(rect);
            result.offset((int)Math.round(x*Math.cos(angle)-y*Math.sin(angle)-x),
                    (int)Math.round(x*Math.sin(angle)+y*Math.cos(angle)-y));
            return result;
        }

        void arm(Object manager,Rect start,Rect end) {
            pending=returns==null?null:returns.arm(manager,start.height(),end.height(),compact,
                    slider.getResources().getDisplayMetrics().density);
        }

        void update() {
            int height=slider.getHeight();
            rotate(FreeTileSliders.angle(height,compact,expanded));
            if (pending!=null && pending.ready(height)) {
                var closing=pending;
                pending=null;
                if (owner.turn==this && slider.isAttachedToWindow() && owner.slider.isAttachedToWindow()
                        && owner.slider.getHeight()==compact) closing.complete();
            }
        }

        void rotate(float degrees) {
            if (slider.getRotation()!=degrees) slider.setRotation(degrees);
            if (icon.getRotation()!=-degrees) icon.setRotation(-degrees);
            int next=FreeTileSliders.materialAlpha(degrees);
            if (alpha!=next) {
                alpha=next;
                if (seek!=null) seek.invalidate();
            }
        }

        void close() {
            pending=null;
            slider.removeOnAttachStateChangeListener(this);
            details.remove(slider);
            if (seek!=null) details.remove(seek);
            if (owner.turn==this) owner.turn=null;
            rotate(0);
        }

        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { close(); }
    }
}
