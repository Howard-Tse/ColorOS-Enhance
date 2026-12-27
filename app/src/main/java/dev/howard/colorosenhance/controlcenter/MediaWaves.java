package dev.howard.colorosenhance.controlcenter;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.AbsSeekBar;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Supplier;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Optional COUI renderer. A bar is eligible only through the owner of a wide card
 * or a media holder belonging to the detail window launched from that card. */
final class MediaWaves {
    private static final String MEDIA = "com.oplus.systemui.qs.media.";
    private static final String ANIMATOR = "com.android.systemui.animation.OplusMediaPanelAnimator";
    private final Supplier<ControlCenterConfig> config;
    private final WeakHashMap<AbsSeekBar,Track> bars = new WeakHashMap<>();
    private final Field model, data, visual, source, destination;
    private final Method draw, bind, prepare, finish, simpleBar, detailBar, detailModel;
    private final Method playing, available, scrubbing, enabled, state, bounds, scale, color, progress, thumb, radius;
    private final Rect visible = new Rect();
    private final RectF track = new RectF();
    private Link link;
    private boolean failed, observed;

    private static final class Track implements Runnable {
        final WeakReference<Object> owner;
        final WeakReference<WideMediaCard> card;
        final MediaWaveform wave = new MediaWaveform();
        final WeakReference<AbsSeekBar> view;
        float fraction;
        int duration;
        boolean running, seeking, pending;
        Track(AbsSeekBar bar, Object owner, WideMediaCard card) {
            view = new WeakReference<>(bar);
            this.owner = new WeakReference<>(owner);
            this.card = card==null ? null : new WeakReference<>(card);
        }
        void schedule(AbsSeekBar bar, int delay) {
            if (delay<16) bar.postInvalidateOnAnimation();
            else if (!pending) {
                pending=true;
                bar.postOnAnimationDelayed(this,delay);
            }
        }
        @Override public void run() {
            pending=false;
            var bar=view.get();
            if (bar!=null && bar.isShown()) bar.invalidate();
        }
    }

    private static final class Link {
        final WeakReference<Object> animator;
        final WeakReference<View> container;
        final WeakReference<AbsSeekBar> simple, detail;
        MediaWaveform.Span cardSpan, detailSpan;
        final Track card;
        final boolean expanding;
        boolean moving = true;
        float fraction;
        int duration;
        boolean playing;
        Link(Object animator, View container, Track card, boolean expanding, AbsSeekBar simple, AbsSeekBar detail) {
            this.animator = new WeakReference<>(animator);
            this.container = new WeakReference<>(container);
            this.simple = new WeakReference<>(simple);
            this.detail = new WeakReference<>(detail);
            this.card = card;
            this.expanding = expanding;
        }
    }

    private MediaWaves(ClassLoader loader, Class<?> panel, Supplier<ControlCenterConfig> config)
            throws ReflectiveOperationException {
        this.config = config;
        simpleBar = method(panel,"getSeekBar");
        Class<?> bar = simpleBar.getReturnType();
        draw = method(bar,"onDraw",Canvas.class);
        if (!draw.getDeclaringClass().getName().equals("com.coui.appcompat.seekbar.core.COUISeekBarCore"))
            throw new NoSuchMethodException("COUI track geometry");
        model = field(panel,"seekBarViewModel");
        data = field(model.getType(),"_data");
        playing = method(data.getType(),"getPlaying");
        available = method(data.getType(),"getSeekAvailable");
        scrubbing = method(data.getType(),"getScrubbing");
        enabled = method(data.getType(),"getEnabled");
        state = method(bar,"getMState");
        bounds = method(bar,"getMBackgroundRect");
        var type = state.getReturnType();
        scale = method(type,"getDrawProgressScale");
        color = method(type,"getProgressColor");
        progress = method(type,"getShowProgress");
        thumb = method(type,"getShowThumb");
        radius = method(type,"getCurThumbRadius");
        var adapter = Class.forName(MEDIA+"OplusMediaViewPagerAdapter",false,loader);
        var holder = Class.forName(adapter.getName()+"$OplusMediaViewHolder",false,loader);
        bind = method(adapter,"onBindViewHolder",holder,int.class);
        detailBar = method(holder,"getMSeekBar");
        detailModel = method(holder,"getMSeekBarViewModel");
        visual = field(detailBar.getReturnType(),"mCurrentVisualState");
        var animator = Class.forName(ANIMATOR,false,loader);
        prepare = method(animator,"prepareExpand",boolean.class,Class.forName(ANIMATOR+"$MediaAnimValue",false,loader));
        finish = method(animator,"finishExpand",boolean.class);
        source = field(animator,"mediaSimpleViewProvider");
        destination = field(animator,"detailSeekBarPlaceholder");
        if (bounds.getReturnType()!=RectF.class || scale.getReturnType()!=float.class || radius.getReturnType()!=float.class
                || color.getReturnType()!=int.class || detailModel.getReturnType()!=model.getType()
                || !draw.getDeclaringClass().isAssignableFrom(detailBar.getReturnType()) || !visual.getType().isEnum()
                || !View.class.isAssignableFrom(destination.getType()) || !source.getType().isAssignableFrom(panel))
            throw new NoSuchMethodException("COUI media tracks");
        for (var getter : List.of(playing,available,scrubbing,enabled,progress,thumb))
            if (getter.getReturnType()!=boolean.class) throw new NoSuchMethodException(getter.getName());
    }

    static MediaWaves install(ControlCenterModule module, ClassLoader loader, Class<?> panel,
                              Supplier<ControlCenterConfig> config, List<HookHandle> hooks) {
        int start = hooks.size();
        try {
            var waves = new MediaWaves(loader,panel,config);
            waves.hook(module,hooks);
            return waves;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            while (hooks.size()>start) hooks.remove(hooks.size()-1).unhook();
            module.log(Log.INFO,"ControlCenter","Using native media progress");
            return null;
        }
    }

    private void hook(ControlCenterModule module, List<HookHandle> hooks) {
        hooks.add(module.hook(bind).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            Object holder = chain.getArg(0);
            if (call(detailBar,holder) instanceof AbsSeekBar bar) register(bar,holder,null);
            return result;
        }));
        hooks.add(module.hook(prepare).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            link = null;
            if (!failed && config.get().wideMedia()) begin(chain.getThisObject(),(boolean)chain.getArg(0));
            return result;
        }));
        hooks.add(module.hook(finish).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            try { return chain.proceed(); }
            finally {
                if (link!=null && link.animator.get()==chain.getThisObject()) {
                    link.moving = false;
                    if (!link.expanding) link = null;
                }
            }
        }));
        hooks.add(module.hook(draw).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (failed || !config.get().wideMedia()) return chain.proceed();
            var bar = (AbsSeekBar)chain.getThisObject();
            Track item = bars.get(bar);
            if (item==null) return chain.proceed();
            Canvas canvas = (Canvas)chain.getArg(0);
            long frame = AnimationUtils.currentAnimationTimeMillis();
            float height;
            try { height = prepareFrame(bar,item,frame); }
            catch (RuntimeException | LinkageError error) { disable(error); return chain.proceed(); }
            if (height<0) return chain.proceed();
            // Run all native state, progress, buffer and thumb calculations exactly once.
            // CLEAR only affects this bar's own pixels, never the underlying cover.
            int save = height>0 ? canvas.saveLayer(0,0,bar.getWidth(),bar.getHeight(),null) : -1;
            try {
                float wavelengthScale = 1;
                try {
                    if (height>0 && joined(bar,item)) wavelengthScale = align(canvas,bar,link);
                } catch (RuntimeException | LinkageError error) {
                    disable(error);
                    return chain.proceed();
                }
                Object result = chain.proceed();
                try { render(canvas,bar,item,frame,height,wavelengthScale); }
                catch (RuntimeException | LinkageError error) { disable(error); bar.invalidate(); }
                return result;
            } finally { if (save>=0) canvas.restoreToCount(save); }
        }));
        for (var method : List.of(bind,prepare,finish,draw)) module.deoptimize(method);
    }

    void register(AbsSeekBar bar, Object owner, WideMediaCard card) {
        Track old = bars.get(bar);
        if (old==null || old.owner.get()!=owner || (old.card==null ? null : old.card.get())!=card)
            bars.put(bar,new Track(bar,owner,card));
    }

    void changed() {
        if (!config.get().wideMedia()) link = null;
        bars.forEach((bar,item) -> { item.wave.reset(); bar.invalidate(); });
    }

    private void begin(Object animator, boolean expanding) {
        Object panel = get(source,animator);
        if (!simpleBar.getDeclaringClass().isInstance(panel) ||
                !(call(simpleBar,panel) instanceof AbsSeekBar bar) ||
                !(get(destination,animator) instanceof View container)) return;
        Track card = bars.get(bar);
        if (card==null || card.card==null || card.card.get()==null || !card.card.get().ownsTrack(bar)) return;
        for (var entry : bars.entrySet()) {
            var detail = entry.getValue();
            if (detail.card!=null || entry.getKey().getParent()!=container) continue;
            var next = new Link(animator,container,card,expanding,bar,entry.getKey());
            Track from = expanding ? card : detail;
            Track to = expanding ? detail : card;
            to.wave.follow(from.wave);
            next.fraction = from.fraction;
            next.duration = from.duration;
            next.playing = from.running;
            link = next;
            entry.getKey().invalidate();
            bar.invalidate();
            return;
        }
    }

    private boolean joined(AbsSeekBar bar, Track item) {
        if (link==null || !link.moving) return false;
        View container = link.container.get();
        return container!=null && container.isAttachedToWindow() && (item==link.card || bar.getParent()==container);
    }

    private MediaWaveform.Span span(AbsSeekBar bar) {
        if (bar==null || !(bar.getParent() instanceof View parent)) return null;
        return MediaWaveform.Span.measure((RectF)call(bounds,bar),bar.getX(),bar.getY(),
                parent.getWidth(),parent.getHeight());
    }

    private float align(Canvas canvas, AbsSeekBar bar, Link transition) {
        View container = transition.container.get();
        if (container==null || !(bar.getParent() instanceof View parent)) return 1;
        // On first open the detail rectangle may be empty until COUI's first draw.
        if (transition.cardSpan==null) transition.cardSpan = span(transition.simple.get());
        if (transition.detailSpan==null) transition.detailSpan = span(transition.detail.get());
        var card = transition.cardSpan;
        var detail = transition.detailSpan;
        if (card==null || detail==null) return 1;
        float mix = Math.clamp(container.getAlpha(),0f,1f);
        boolean simple = bar==transition.simple.get();
        return (simple ? card : detail).align(canvas,simple ? detail : card,simple ? mix : 1-mix,
                bar.getX(),parent.getWidth(),parent.getHeight());
    }

    private boolean onScreen(AbsSeekBar bar) {
        if (!bar.isShown() || !bar.getGlobalVisibleRect(visible)) return false;
        for (View v=bar; v!=null; v=v.getParent() instanceof View parent ? parent : null)
            if (v.getAlpha()<=0 || v.getTransitionAlpha()<=0) return false;
        return true;
    }

    // Negative skips the frame entirely. Zero keeps the original straight track
    // and only extends its cap, without a saveLayer.
    private float prepareFrame(AbsSeekBar bar, Track item, long frame) {
        Object owner = item.owner.get();
        boolean moving = joined(bar,item);
        if (owner==null || !ValueAnimator.areAnimatorsEnabled() || !bar.isAttachedToWindow()
                || bar.getDisplay()==null || bar.getDisplay().getState()!=Display.STATE_ON
                || bar.getWindowVisibility()!=View.VISIBLE) return -1;
        if (item.card!=null) {
            WideMediaCard card = item.card.get();
            // Launching the player directly dismisses the dialog without a
            // collapse animation. A previous detail link never owns card visibility.
            if (card==null || !card.ownsTrack(bar)) return -1;
        } else {
            View container = link==null ? null : link.container.get();
            if (container==null || container.getRootView()!=bar.getRootView() || link.card.card.get()==null) return -1;
            Object mode = get(visual,bar);
            if (!(mode instanceof Enum<?> value) || value.name().startsWith("LOADING")) return -1;
        }
        Object vm = item.card==null ? call(detailModel,owner) : get(model,owner);
        Object info = vm==null ? null : get(data,vm);
        if (!moving && (info==null || !(boolean)call(available,info) || !(boolean)call(enabled,info)
                || bar.getMax()<=bar.getMin())) {
            item.wave.reset();
            item.running = false;
            return -1;
        }
        item.seeking = !moving && ((boolean)call(scrubbing,info) || bar.isPressed());
        item.running = moving ? link.playing : (boolean)call(playing,info) && !item.seeking;
        if (item.seeking) item.wave.forgetPosition();
        if (!config.get().waveEnabled()) return item.seeking ? -1 : 0;
        float level = item.wave.advance(frame,item.running);
        // Only a visible native draw can schedule another frame. Ghost sources
        // are temporarily INVISIBLE while the manufacturer animates their parents.
        if ((item.running || level>0) && (moving || onScreen(bar))) bar.postInvalidateOnAnimation();
        return level;
    }

    private void render(Canvas canvas, AbsSeekBar bar, Track item, long frame, float height, float wavelengthScale) {
        Object s = call(state,bar);
        if (s==null || !(boolean)call(progress,s) || !(call(bounds,bar) instanceof RectF rect) || rect.isEmpty()) return;
        track.set(rect);
        boolean moving = joined(bar,item);
        boolean hasThumb = (boolean)call(thumb,s);
        item.fraction = moving ? link.fraction : (float)call(scale,s);
        item.duration = moving ? link.duration : bar.getMax()-bar.getMin();
        int playingDuration = item.running && !hasThumb ? item.duration : 0;
        float position = item.seeking ? item.fraction
                : item.wave.playhead(frame,item.fraction,ValueAnimator.getDurationScale(),height==0,playingDuration);
        if (height==0) {
            if (!item.seeking && !hasThumb) {
                if (position>item.fraction) item.wave.drawStraight(canvas,track,position,(int)call(color,s),
                        bar.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL);
                int delay = item.wave.straightDelay(frame,track.width()-track.height());
                if (delay>=0 && (moving || onScreen(bar))) item.schedule(bar,delay);
            }
            return;
        }
        float thumbSize = hasThumb ? (float)call(radius,s) : 0f;
        int tint = (int)call(color,s);
        if (item.card==null && (tint>>>24)<230) tint = (tint & 0xffffff) | 0xe6000000;
        item.wave.draw(canvas,track,position,thumbSize,bar.getResources().getDisplayMetrics().density,
                tint,bar.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL,frame,height,wavelengthScale);
        if (!observed) {
            observed = true;
            DiagnosticPoint.CONTROL_CENTER_MEDIA.observed("wave");
        }
    }

    private void disable(Throwable error) {
        failed = true;
        link = null;
        DiagnosticReporter.failure(DiagnosticPoint.CONTROL_CENTER_MEDIA,error);
    }
}
