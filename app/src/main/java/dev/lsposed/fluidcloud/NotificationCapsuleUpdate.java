package dev.lsposed.fluidcloud;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Ask the ColorOS capsule state machine for its shrink-in / expand-out scene.
 * Keep both ends on the selected item. Do not change the list or synthesize a gesture. */
final class NotificationCapsuleUpdate {
    private static final String BASE = "com.oplus.systemui.plugins.seedling.";
    private static final String TAG = "COSCapsuleMarquee";
    private final Set<View> views = Collections.newSetFromMap(new WeakHashMap<>());
    private final Field selected, owner, state, key, content, running, continuity;
    private final Method makeChange, dispatch, currentState;
    private final Constructor<?> event;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final XposedInterface.HookHandle closing;
    private final HookEntry module;
    private Pending pending;
    private Runnable selection;
    private WeakReference<View> animating = new WeakReference<>(null);
    private long resumeDeadline;
    private Runnable resume;

    static NotificationCapsuleUpdate resolve(ClassLoader loader, Class<?> container, Class<?> capsule, HookEntry module) {
        try { return new NotificationCapsuleUpdate(loader, container, capsule, module); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
    }

    private NotificationCapsuleUpdate(ClassLoader loader, Class<?> container, Class<?> capsule, HookEntry module)
            throws ReflectiveOperationException {
        this.module = module;
        boolean flat = CapsulePluginContract.flattened(container);
        String r8 = CapsulePluginContract.FLATTENED;
        Class<?> model = Reflect.type(loader, flat ? r8 + "tb" : BASE + "capsule.ui.viewmodel.A");
        Class<?> ui = Reflect.type(loader, flat ? r8 + "ck" : BASE + "capsule.ui.model.f");
        Class<?> change = Reflect.type(loader, flat ? r8 + "kb" : BASE + "capsule.ui.viewmodel.u");
        Class<?> data = Reflect.type(loader, flat ? r8 + "g70" : BASE + "statemachine.fluid.x");
        Class<?> dispatcher = Reflect.type(loader, flat ? r8 + "ue0" : "com.heytap.log.core.bean.b");
        Class<?> type = flat ? FlattenedPlugin.find(loader, "za1", "ab1", candidate ->
                Modifier.isStatic(Reflect.method(dispatcher, "S", void.class, candidate).getModifiers()))
                : Reflect.type(loader, BASE + "statemachine.event.c");
        if (!data.isAssignableFrom(change)) throw new NoSuchMethodException("Capsule change data");
        owner = Reflect.field(container, flat ? "o" : "n", model);
        selected = CapsulePluginContract.key(container, false);
        running = Reflect.field(container, flat ? "t" : "s", boolean.class);
        continuity = Reflect.field(container, flat ? "u" : "t", boolean.class);
        state = Reflect.field(model, "f", ui);
        key = Reflect.field(ui, "b", String.class);
        content = Reflect.field(ui, "c", Reflect.type(loader, BASE + "capsule.data.model.ContentState"));
        makeChange = Reflect.method(model, flat ? "y" : "m", change, model, Boolean.class, boolean.class, boolean.class,
                ui, ui, int.class);
        Class<?> machine = flat ? FlattenedPlugin.find(loader, "bc1", "cc1", candidate ->
                Modifier.isStatic(Reflect.method(candidate, "b", String.class).getModifiers()))
                : Reflect.type(loader, BASE + "statemachine.i");
        currentState = Reflect.method(machine, "b", String.class);
        event = type.getConstructor(String.class, data, Reflect.type(loader, flat ? r8 + "gb0" : BASE + "statemachine.event.a"));
        dispatch = Reflect.method(dispatcher, flat ? "S" : "I", void.class, type);
        for (Method method : new Method[]{makeChange, currentState, dispatch})
            if (!Modifier.isStatic(method.getModifiers())) throw new NoSuchMethodException(method.getName());

        Class<?> close = Reflect.type(loader, flat ? r8 + "qt" : BASE + "capsule.animation.r");
        Field body = Reflect.field(close, flat ? "f" : "e", capsule);
        Method animator = Reflect.method(close, flat ? "e" : "g", Animator.class,
                Reflect.type(loader, flat ? r8 + "t11" : BASE + "engine.animatorengine.o"));
        Method size = Reflect.method(View.class, "setMeasuredDimension", void.class, int.class, int.class);
        closing = module.hook(animator).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Pending p = pending;
            if (p == null || !p.dispatched || p.started || body.get(chain.getThisObject()) != p.view)
                return chain.proceed();
            p.started = true;
            // Both fragments reference the same CapsuleView. Only the close
            // builder needs the previous measurement. Open reads the live one.
            int w = p.view.getMeasuredWidthAndState(), h = p.view.getMeasuredHeightAndState();
            Animator result;
            Reflect.call(size, p.view, p.width, h);
            try { result = (Animator) chain.proceed(); }
            finally { Reflect.call(size, p.view, w, h); }
            if (result != null) result.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) { p.run(); }
            });
            return result;
        });
    }

    void track(View view, boolean converted) {
        if (converted) views.add(view);
        else views.remove(view);
        if (pending != null && pending.view == view && (!converted || !pending.matches())) pending.run();
    }

    void close() {
        cancelSelection();
        if (pending != null) pending.run();
        if (resume != null) handler.removeCallbacks(resume);
        closing.unhook();
        views.clear();
    }

    // ColorOS queues template changes during a seize scene, but does not
    // animate them when draining the queue. Keep only the latest live revision
    // in the store and bind it once the previous scene has returned to idle.
    boolean defer(String updated, NativeNotificationCapsule capsules, Runnable refresh) {
        View view = animating.get();
        if (view == null || SystemClock.uptimeMillis() >= resumeDeadline || !view.isShown()
                || !updated.equals(capsules.convertedKey(view))) return false;
        try {
            Object container = view.getParent();
            if (!owner.getDeclaringClass().isInstance(container) || !updated.equals(selected.get(container))
                    || !running.getBoolean(container) && "CAPSULE_STATE".equals(currentState.invoke(null))) {
                animating.clear();
                return false;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
        if (resume == null) {
            resume = new Runnable() {
                @Override public void run() {
                    resume = null;
                    if (!defer(updated, capsules, refresh)) refresh.run();
                }
            };
            handler.postDelayed(resume, 60);
        }
        return true;
    }

    void prepare(String updated, String caption, NativeNotificationCapsule capsules) {
        cancelSelection();
        if (Looper.myLooper() != Looper.getMainLooper() || !ValueAnimator.areAnimatorsEnabled()) return;
        try {
            for (View view : views) {
                if (!(view instanceof ViewGroup group) || !updated.equals(capsules.convertedKey(view))
                        || activeModel(group, updated) == null) continue;
                if (pending != null) {
                    if (pending.dispatched) return;
                    pending.run();
                }
                pending = new Pending(group, updated, caption, capsules);
                pending.start();
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            if (pending != null && !pending.dispatched) pending.run();
            if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "update skipped " + unsupported.getClass().getSimpleName());
        }
    }

    private void cancelSelection() {
        if (selection != null) handler.removeCallbacks(selection);
        selection = null;
    }

    // The hidden candidate can still be animating from its previous caption.
    // Starting the native switch now would snapshot that old caption. Wait for
    // the destination, without forcing a redraw or overriding a later gesture.
    void selectWhenBound(String updated, String caption, NativeNotificationCapsule capsules,
                         java.util.function.BooleanSupplier current, NotificationCloudFeature feature) {
        cancelSelection();
        if (pending != null || Looper.myLooper() != Looper.getMainLooper()) return;
        try {
            for (View view : views) {
                String shown = capsules.convertedKey(view);
                if (shown == null || shown.equals(updated) || activeModel(view, shown) == null) continue;
                selection = new Runnable() {
                    final long deadline = SystemClock.uptimeMillis() + 600;
                    @Override public void run() {
                        if (selection != this) return;
                        selection = null;
                        try {
                            if (!current.getAsBoolean() || !feature.unlocked() || !shown.equals(capsules.convertedKey(view))
                                    || SystemClock.uptimeMillis() > deadline) return;
                            Object vm = activeModel(view, shown);
                            if (vm == null) return;
                            for (View candidate : views) {
                                if (candidate instanceof ViewGroup target && target.getParent() == view.getParent()
                                        && updated.equals(capsules.convertedKey(target)) && bound(target, caption)) {
                                    feature.showIncoming(vm, updated);
                                    return;
                                }
                            }
                            selection = this;
                            handler.postDelayed(this, 32);
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                            feature.failure("Native capsule selection unavailable", unavailable);
                        }
                    }
                };
                handler.post(selection);
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Native capsule selection unavailable", unavailable);
        }
    }

    static boolean bound(ViewGroup view, String caption) {
        View payload = CapsuleMarqueeContent.measuredPayload(view);
        var strip = payload == null ? null : CapsuleMarqueeContent.findNotification(payload, null, () -> {}, true);
        return strip != null && caption.contentEquals(strip.label.getText())
                && !view.isLayoutRequested() && view.getWidth() == view.getMeasuredWidth();
    }

    private Object activeModel(View view, String updated) throws ReflectiveOperationException {
        if (!view.isShown() || view.getWindowVisibility() != View.VISIBLE || view.getAlpha() != 1f
                || view.getWidth() <= 0) return null;
        Object container = view.getParent();
        if (!owner.getDeclaringClass().isInstance(container) || !updated.equals(selected.get(container))
                || running.getBoolean(container) || continuity.getBoolean(container)) return null;
        Object model = owner.get(container);
        Object ui = model == null ? null : state.get(model);
        if (ui == null || !updated.equals(key.get(ui)) || !(content.get(ui) instanceof Enum<?> mode)
                || !mode.name().equals("NORMAL") || !"CAPSULE_STATE".equals(currentState.invoke(null))) return null;
        return model;
    }

    // Starting the scene before the template is bound makes ColorOS defer the
    // new caption until the whole scene finishes. Wait for the actual new line.
    private final class Pending implements ViewTreeObserver.OnPreDrawListener, Runnable {
        final ViewGroup view;
        final String updated, caption;
        final NativeNotificationCapsule capsules;
        final NativeCapsuleMarquee marquee = module.capsuleMarquee();
        final int width;
        boolean dispatched, started;

        Pending(ViewGroup view, String updated, String caption, NativeNotificationCapsule capsules) {
            this.view = view;
            this.updated = updated;
            this.caption = caption;
            this.capsules = capsules;
            width = view.getWidth();
        }

        void start() {
            if (marquee != null) marquee.holdStrip(view);
            view.getViewTreeObserver().addOnPreDrawListener(this);
            handler.postDelayed(this, 600);
        }

        boolean matches() { return updated.equals(capsules.convertedKey(view)); }

        @Override public boolean onPreDraw() {
            if (pending != this || dispatched) return true;
            try {
                Object model = matches() ? activeModel(view, updated) : null;
                if (model == null) { run(); return true; }
                if (!bound(view, caption)) return true;
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                Object ui = state.get(model);
                // Default argument mask used by the plugin for normal-to-normal.
                Object change = makeChange.invoke(null, model, Boolean.FALSE, false, false, ui, ui, 155);
                dispatched = true;
                dispatch.invoke(null, event.newInstance("EVENT_CAPSULE_SLIDE", change, null));
                animating = new WeakReference<>(view);
                resumeDeadline = SystemClock.uptimeMillis() + 1500;
                if (Log.isLoggable(TAG, Log.DEBUG))
                    Log.d(TAG, "native update width=" + width + " to=" + view.getMeasuredWidth());
                return false;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                run();
                return true;
            }
        }

        @Override public void run() {
            if (pending != this) return;
            pending = null;
            handler.removeCallbacks(this);
            var observer = view.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(this);
            if (marquee != null) marquee.releaseStrip(view);
            if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "update released closing=" + started);
        }
    }
}
