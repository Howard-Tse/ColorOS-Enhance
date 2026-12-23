package dev.howard.colorosenhance.navigation;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.field;
import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;
import static dev.howard.colorosenhance.navigation.BackGestureAppearance.BLUR;
import static dev.howard.colorosenhance.navigation.BackGestureAppearance.HIDDEN;
import static dev.howard.colorosenhance.navigation.BackGestureAppearance.SYSTEM;

/** Draws the ColorOS back indicator with the native Bézier mask and keeps its arrow and gesture logic. */
final class NativeBackGestureMaterial implements View.OnAttachStateChangeListener {
    private static final DiagnosticPoint POINT = DiagnosticPoint.NAVIGATION_BACK_MATERIAL;
    private static final long LIVE_CAPTURE_INTERVAL_MS = 32;
    private final Constructor<?> blur, blurParams;
    private final Method getParams, getRadius, setParamRadius, setParams, remove, material;
    private final Method calculator, path, viewRoot, rootSurface, updateCapture;
    private final Field backdrop, border;
    private final Class<?> drawableBase;
    private final ScopedBlur scopedBlur;
    private final BackGestureMask coverage = new BackGestureMask();
    private NativeBackGestureGeometry geometry;
    private final WeakHashMap<View, Effect> effects = new WeakHashMap<>();
    private final Map<Drawable, SamplingOffset> samplingOffsets = Collections.synchronizedMap(new WeakHashMap<>());
    private final RectF bounds = new RectF();
    private final int[] inSurface = new int[2], onScreen = new int[2];
    private boolean observed, failed, scopedBlurFailed, liveUnavailable;

    private NativeBackGestureMaterial(ClassLoader loader, Class<?> view) throws ReflectiveOperationException {
        calculator = view.getDeclaredMethod("getBezierCalculator");
        calculator.setAccessible(true);
        path = method(calculator.getReturnType(), "getPath", Path.class);
        backdrop = field(view, "bezierPaint", Paint.class);
        Field outline;
        try {
            outline = field(view, "borderPaint", Paint.class);
        } catch (NoSuchFieldException absent) {
            outline = null;
        }
        border = outline;
        Class<?> root = Class.forName("android.view.ViewRootImpl", false, loader);
        viewRoot = method(View.class, "getViewRootImpl", root);
        rootSurface = method(root, "getSurfaceControl", SurfaceControl.class);

        Class<?> drawable = Class.forName("com.oplus.posteffect.BlurDrawable", false, loader);
        Class<?> params = Class.forName("com.oplus.posteffect.BlurParam", false, loader);
        blur = drawable.getConstructor(Context.class, SurfaceControl.class);
        blurParams = params.getConstructor(int.class, int.class);
        getParams = drawable.getMethod("getBlurParams");
        getRadius = params.getMethod("getBlurRadius");
        setParamRadius = params.getMethod("setBlurRadius", int.class);
        setParams = drawable.getMethod("setBlurParamsSync", params);
        drawableBase = drawable.getMethod("updatePath", boolean.class).getDeclaringClass();
        remove = drawable.getMethod("removeBlurDrawable", boolean.class);
        Method factory;
        try {
            Class<?> provider = Class.forName("com.oplusos.systemui.common.util.QSBlurConfigProvider", false, loader);
            factory = method(provider, "getSepEmptyHolderBlurDrawable", drawable,
                    Context.class, SurfaceControl.class, float.class, boolean.class, Float.class, float.class);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            factory = null;
            if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.error("factory", unavailable);
        }
        material = factory;
        scopedBlur = ScopedBlur.find(loader, setParams.getDeclaringClass());
        Method capture = null;
        try {
            Class<?> facade = Class.forName("com.oplus.posteffect.Blur", false, loader);
            Method candidate = method(facade, "updateCapture", void.class, Context.class, SurfaceControl.class);
            if (java.lang.reflect.Modifier.isStatic(candidate.getModifiers())) capture = candidate;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Older firmware may expose the drawable without a live capture request.
        }
        updateCapture = capture;
    }

    static void install(NavigationFollowModule module, ClassLoader loader, Supplier<BackGestureAppearance> selection) {
        HookHandle resetHook = null, positionHook = null;
        try {
            Class<?> type = Class.forName(
                    "com.oplus.systemui.navigationbar.gesture.sidegesture.view.SideGestureNavView", false, loader);
            Method draw = method(type, "onDraw", void.class, Canvas.class);
            NativeBackGestureMaterial availableRenderer = null;
            try {
                availableRenderer = new NativeBackGestureMaterial(loader, type);
                positionHook = availableRenderer.installSamplingCoordinates(module);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.error(
                        availableRenderer == null ? "renderer" : "positionHook", unavailable);
                availableRenderer = null;
                module.log(Log.DEBUG, "COSNavigation", "Side back blur interface unavailable", unavailable);
            }
            var renderer = availableRenderer;
            if (renderer != null) {
                try {
                    renderer.geometry = NativeBackGestureGeometry.install(module, renderer.path, draw, selection);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    DiagnosticReporter.failure(POINT, unavailable);
                    module.log(Log.DEBUG, "COSNavigation", "Side back gesture geometry hook unavailable", unavailable);
                }
                try {
                    Method reset = method(type, "resetState", void.class);
                    resetHook = module.hook(reset).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                        View host = (View) chain.getThisObject();
                        renderer.release(host);
                        Object result = chain.proceed();
                        if (renderer.geometry != null) renderer.geometry.reset(renderer.calculator.invoke(host));
                        return result;
                    });
                } catch (NoSuchMethodException unavailable) {
                    // Empty masks and detached views release the effect as well.
                }
            }
            module.hook(draw).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                View view = (View) chain.getThisObject();
                BackGestureAppearance options = selection.get();
                if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.draw(options, renderer != null);
                if (options.mode() == HIDDEN) {
                    if (renderer != null) renderer.release(view);
                    return null;
                }
                if (renderer == null) return chain.proceed();
                NativeBackGestureGeometry.Pose previous = null;
                Paint paint = null, stroke = null;
                try {
                    Object bezier = renderer.calculator.invoke(view);
                    if (renderer.geometry != null) previous = renderer.geometry.enter(bezier, options);
                    paint = renderer.draw(view, (Canvas) chain.getArg(0), options, bezier);
                    if (paint != null && renderer.border != null) stroke = (Paint) renderer.border.get(view);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.event(DiagnosticPoint.State.FAILED,
                            "drawException mode=" + options.mode() + " effect=" + renderer.effects.containsKey(view));
                    renderer.release(view);
                    if (!renderer.failed) {
                        renderer.failed = true;
                        DiagnosticReporter.failure(POINT, unavailable);
                        DiagnosticReporter.report(POINT, DiagnosticPoint.State.PARTIAL);
                        module.log(Log.WARN, "COSNavigation", "Side back material unavailable", unavailable);
                    }
                }
                int alpha = paint == null ? 0 : paint.getAlpha();
                float width = stroke == null ? 0f : stroke.getStrokeWidth();
                int strokeAlpha = stroke == null ? 0 : stroke.getAlpha();
                try {
                    if (paint != null) paint.setAlpha(options.tintAlpha(alpha));
                    // Spread the stock half-pixel hairline over a pixel at the same integrated opacity.
                    if (width > 0f && width < 1f) {
                        stroke.setStrokeWidth(1f);
                        stroke.setAlpha(Math.round(strokeAlpha * width));
                    }
                    return chain.proceed();
                } finally {
                    if (width > 0f && width < 1f) {
                        stroke.setStrokeWidth(width);
                        stroke.setAlpha(strokeAlpha);
                    }
                    if (paint != null) paint.setAlpha(alpha);
                    if (renderer.geometry != null) renderer.geometry.exit(previous);
                }
            });
            DiagnosticReporter.report(POINT, renderer == null || renderer.material == null || renderer.scopedBlur == null
                    ? DiagnosticPoint.State.PARTIAL : DiagnosticPoint.State.INSTALLED);
            if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.event(DiagnosticPoint.State.INSTALLED,
                    "hooks draw=true reset=" + (resetHook != null) + " position=" + (positionHook != null)
                            + " factory=" + (renderer != null && renderer.material != null)
                            + " scoped=" + (renderer != null && renderer.scopedBlur != null)
                            + " geometry=" + (renderer != null && renderer.geometry != null)
                            + " capture=" + (renderer != null && renderer.updateCapture != null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (resetHook != null) resetHook.unhook();
            if (positionHook != null) positionHook.unhook();
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
            if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.event(DiagnosticPoint.State.UNSUPPORTED, "hooks draw=false");
            DiagnosticReporter.failure(POINT, unavailable);
            module.log(Log.DEBUG, "COSNavigation", "Side back material interface unavailable", unavailable);
        }
    }

    private HookHandle installSamplingCoordinates(NavigationFollowModule module) throws NoSuchMethodException {
        Class<?> base = drawableBase;
        Method update = method(base, "access$updatePosition", void.class, base, Rect.class, long.class);
        for (Class<?> listener : base.getDeclaredClasses()) {
            try {
                module.deoptimize(method(listener, "positionChanged", void.class,
                        long.class, int.class, int.class, int.class, int.class));
            } catch (NoSuchMethodException ignored) { }
        }
        return module.hook(update).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object drawable = chain.getArg(0);
            SamplingOffset offset = samplingOffsets.get(drawable);
            if (offset == null) return chain.proceed();
            Rect position = (Rect) chain.getArg(1);
            Rect screen = screenPosition(position, offset.x, offset.y);
            if (offset.diagnostics != null && !position.isEmpty()) offset.diagnostics.position(screen != position);
            return screen == position ? chain.proceed()
                    : chain.proceed(new Object[]{drawable, screen, chain.getArg(2)});
        });
    }

    static Rect screenPosition(Rect surface, int dx, int dy) {
        if (surface.isEmpty() || dx == 0 && dy == 0) return surface;
        Rect screen = new Rect(surface);
        screen.offset(dx, dy);
        return screen;
    }

    private Paint draw(View view, Canvas canvas, BackGestureAppearance options, Object bezier)
            throws ReflectiveOperationException {
        int mode = options.mode();
        if (failed || mode != BLUR && (mode != SYSTEM || material == null)
                || !canvas.isHardwareAccelerated() || !view.isShown()) {
            if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.skipped(mode, failed ? "previousFailure"
                    : mode == SYSTEM && material == null ? "factory" : !canvas.isHardwareAccelerated() ? "software" : "hiddenView");
            release(view);
            return null;
        }
        Path mask = geometry == null ? null : geometry.maskForDraw();
        if (mask == null) mask = (Path) path.invoke(bezier);
        mask.computeBounds(bounds, true);
        if (bounds.isEmpty()) {
            if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.skipped(mode, "emptyMask");
            release(view);
            return null;
        }
        Object root = viewRoot.invoke(view);
        if (root == null || !(rootSurface.invoke(root) instanceof SurfaceControl surface) || !surface.isValid()) {
            if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.skipped(mode, root == null ? "root" : "surface");
            release(view);
            return null;
        }
        boolean dark = (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        Effect effect = effects.get(view);
        if (effect == null || effect.surface != surface || !effect.options.equals(options) || effect.dark != dark) {
            release(view);
            effect = createEffect(view, surface, options, dark);
            effects.put(view, effect);
            view.addOnAttachStateChangeListener(this);
        }
        int left = (int) Math.floor(bounds.left), top = (int) Math.floor(bounds.top);
        // The RenderNode reports coordinates in the overlay's surface, but the
        // ColorOS blur bitmap is indexed in display coordinates.
        view.getLocationInSurface(inSurface);
        view.getLocationOnScreen(onScreen);
        int dx = onScreen[0] - inSurface[0], dy = onScreen[1] - inSurface[1];
        SamplingOffset previous = samplingOffsets.get(effect.drawable);
        if (previous == null || previous.x != dx || previous.y != dy)
            samplingOffsets.put(effect.drawable, new SamplingOffset(dx, dy, effect.diagnostics));
        // The native geometry setters invalidate synchronously. Ignore those
        // invalidations during onDraw and still redraw when a new buffer arrives.
        effect.callback.updatingGeometry = true;
        try {
            if (mode == BLUR && options.liveBackground()) {
                // Keep the blur texture mapped to a fixed rectangle in this edge window.
                // The gesture shape can move or grow independently of that texture.
                effect.drawable.setBounds(0, 0, view.getWidth(), view.getHeight());
            } else {
                effect.drawable.setBounds(left, top, (int) Math.ceil(bounds.right), (int) Math.ceil(bounds.bottom));
            }
        } finally {
            effect.callback.updatingGeometry = false;
        }
        coverage.draw(canvas, effect.drawable, mask, bounds);
        if (effect.diagnostics != null) effect.diagnostics.submitted(effect.drawable);
        if (!observed && material != null && effect.scoped) {
            observed = true;
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.ACTIVE);
        }
        if (options.liveBackground() && !effect.scoped && !liveUnavailable) refreshBackground(view, effect);
        return (Paint) backdrop.get(view);
    }

    private void refreshBackground(View view, Effect effect) {
        try {
            if (updateCapture == null) throw new NoSuchMethodException("Side back live blur capture");
            long now = SystemClock.uptimeMillis();
            if (now >= effect.nextCaptureAt) {
                updateCapture.invoke(null, view.getContext(), effect.surface);
                effect.nextCaptureAt = now + LIVE_CAPTURE_INTERVAL_MS;
            }
            // A stationary finger produces no native redraws. Keep requesting frames
            // only while onDraw still sees the visible, non-empty gesture mask.
            if (effect.nextFrame == null) {
                effect.nextFrame = () -> {
                    effect.nextFrame = null;
                    view.invalidate();
                };
                view.postDelayed(effect.nextFrame, Math.max(1L, effect.nextCaptureAt - now));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            liveUnavailable = true;
            DiagnosticReporter.failure(POINT, unavailable);
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.PARTIAL);
        }
    }

    private Effect createEffect(View view, SurfaceControl surface, BackGestureAppearance options, boolean dark)
            throws ReflectiveOperationException {
        Context context = view.getContext();
        Drawable drawable;
        Object params;
        int radius;
        if (options.mode() == SYSTEM) {
            drawable = (Drawable) material.invoke(null, context, surface, 0f, dark, null, 1f);
            // Use the radius and parameters carried by this firmware's material.
            params = getParams.invoke(drawable);
            radius = options.materialRadiusPx((int) getRadius.invoke(params));
            setParamRadius.invoke(params, radius);
            drawable.setAlpha(options.materialAlpha());
        } else {
            drawable = (Drawable) blur.newInstance(context, surface);
            radius = Math.round(options.blurRadiusDp() * context.getResources().getDisplayMetrics().density);
            // Same native parameter defaults as the ColorOS material factory.
            params = blurParams.newInstance(radius, 59);
        }
        boolean scoped = false;
        if (scopedBlur != null && !scopedBlurFailed) {
            try {
                scopedBlur.attach(context, drawable, options.liveBackground());
                scoped = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                scopedBlurFailed = true;
                DiagnosticReporter.failure(POINT, unavailable);
                DiagnosticReporter.report(POINT, DiagnosticPoint.State.PARTIAL);
            }
        }
        // Assign the parameters before the first draw registers this drawable.
        setParams.invoke(drawable, params);
        var effect = new Effect(surface, options, dark, drawable, scoped, new GestureDrawableCallback(view));
        if (BackGestureDiagnostics.ENABLED) effect.diagnostics = new BackGestureDiagnostics(options, radius, scoped);
        drawable.setCallback(effect.callback);
        DiagnosticReporter.detail(POINT, scoped ? DiagnosticPoint.State.ACTIVE : DiagnosticPoint.State.PARTIAL,
                "mode=" + options.mode() + ", radiusPx=" + radius + ", live=" + options.liveBackground()
                        + ", scopedBlur=" + scoped);
        return effect;
    }

    private void release(View view) {
        Effect effect = effects.remove(view);
        if (effect == null) return;
        if (effect.diagnostics != null) effect.diagnostics.finish(view, effect.drawable);
        if (effect.nextFrame != null) view.removeCallbacks(effect.nextFrame);
        effect.drawable.setCallback(null);
        Handler handler = view.getHandler();
        if (handler != null) handler.removeCallbacksAndMessages(effect.drawable);
        samplingOffsets.remove(effect.drawable);
        view.removeOnAttachStateChangeListener(this);
        try {
            remove.invoke(effect.drawable, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            effect.drawable.setVisible(false, false);
        }
    }

    @Override public void onViewAttachedToWindow(View view) { }
    @Override public void onViewDetachedFromWindow(View view) { release(view); }

    /** The shade can pause its blur connection. Give only our drawables their own connection. */
    private static final class ScopedBlur {
        // Use the faster ColorOS motion mode on this connection alone.
        private static final int STATIC = -1, MOTION_60 = 2;
        private final Constructor<?> managerConstructor, initializedLazyConstructor;
        private final Field lazyManager;
        private final Method getLazyValue, setFrequency;
        private Object manager, initializedManager;

        private ScopedBlur(ClassLoader loader, Class<?> continuous) throws ReflectiveOperationException {
            Class<?> managerType = Class.forName("com.oplus.posteffect.manager.BlurDrawableManager", false, loader);
            managerConstructor = managerType.getConstructor(Context.class);
            setFrequency = method(managerType, "setBlurFrequency", void.class, int.class);
            Class<?> lazy = Class.forName("kotlin.Lazy", false, loader);
            lazyManager = field(continuous, "blurDrawableManager$delegate", lazy);
            getLazyValue = lazy.getMethod("getValue");
            Class<?> initialized = Class.forName("kotlin.InitializedLazyImpl", false, loader).asSubclass(lazy);
            initializedLazyConstructor = initialized.getConstructor(Object.class);
        }

        static ScopedBlur find(ClassLoader loader, Class<?> continuous) {
            try {
                return new ScopedBlur(loader, continuous);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                if (BackGestureDiagnostics.ENABLED) BackGestureDiagnostics.error("scopedManager", unavailable);
                return null;
            }
        }

        void attach(Context context, Drawable drawable, boolean live) throws ReflectiveOperationException {
            if (initializedManager == null) {
                // Let ColorOS initialize its process-wide shader defaults normally.
                getLazyValue.invoke(lazyManager.get(drawable));
                manager = managerConstructor.newInstance(context.getApplicationContext());
                initializedManager = initializedLazyConstructor.newInstance(manager);
            }
            setFrequency.invoke(manager, live ? MOTION_60 : STATIC);
            lazyManager.set(drawable, initializedManager);
        }
    }

    private static final class GestureDrawableCallback implements Drawable.Callback {
        private final WeakReference<View> view;
        boolean updatingGeometry;

        GestureDrawableCallback(View view) {
            this.view = new WeakReference<>(view);
        }

        @Override public void invalidateDrawable(Drawable drawable) {
            View host = view.get();
            if (host != null && !updatingGeometry) host.postInvalidateOnAnimation();
        }

        @Override public void scheduleDrawable(Drawable drawable, Runnable task, long when) {
            View host = view.get();
            Handler handler = host == null ? null : host.getHandler();
            if (handler != null) handler.postAtTime(task, drawable, when);
        }

        @Override public void unscheduleDrawable(Drawable drawable, Runnable task) {
            View host = view.get();
            Handler handler = host == null ? null : host.getHandler();
            if (handler != null) handler.removeCallbacks(task, drawable);
        }
    }

    private static final class Effect {
        final SurfaceControl surface;
        final BackGestureAppearance options;
        final boolean dark;
        final Drawable drawable;
        final boolean scoped;
        final GestureDrawableCallback callback;
        BackGestureDiagnostics diagnostics;
        long nextCaptureAt;
        Runnable nextFrame;

        Effect(SurfaceControl surface, BackGestureAppearance options, boolean dark, Drawable drawable,
               boolean scoped, GestureDrawableCallback callback) {
            this.surface = surface;
            this.options = options;
            this.dark = dark;
            this.drawable = drawable;
            this.scoped = scoped;
            this.callback = callback;
        }
    }
    private record SamplingOffset(int x, int y, BackGestureDiagnostics diagnostics) { }
}
