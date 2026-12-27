package dev.howard.colorosenhance.controlcenter;

import android.app.KeyguardManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.os.PowerManager;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.NOTIFICATION_SHADE_MATERIAL;
import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.QS_SHADE_MATERIAL;

/** SystemUI's behind scrim only. Scope each override to the actual view, config and drawable. */
final class ShadeBackdrop {
    private static final String BLUR = "com.oplusos.systemui.common.blurability.";
    private final BooleanSupplier enabled;
    private final Field behind;
    private final Method scrimState, scrimView, proxyView, config, radius, mix, scaled, fullOpacity, alphaWithBlur;
    private final Class<?> shader;
    private final Method drawable, imageInfo, released, image, bitmap, matrix, params, drawnRadius, alpha;
    private volatile Pull pull;

    private final class Pull implements View.OnAttachStateChangeListener {
        final ShadeTransition motion = new ShadeTransition();
        final ShadeMaterial material = new ShadeMaterial();
        View view;
        Object scrim, config;
        Enum<?> state;
        volatile Object target;

        @Override public void onViewAttachedToWindow(View v) { }
        @Override public void onViewDetachedFromWindow(View v) {
            if (pull == this) reset();
        }
    }

    private ShadeBackdrop(ClassLoader loader, BooleanSupplier enabled)
            throws ReflectiveOperationException {
        this.enabled = enabled;
        Class<?> scrim = loader.loadClass("com.oplus.systemui.scrim.ScrimViewExImp");
        behind = scrim.getField("isBehind");
        if (behind.getType() != boolean.class) throw new NoSuchFieldException("behind scrim");
        scrimState = getter(scrim, "getScrimState", Enum.class);
        scrimView = getter(scrim, "getScrimView", View.class);
        Class<?> proxy = loader.loadClass(BLUR + "ViewBlurProxy");
        proxyView = getter(proxy, "getView", View.class);
        Class<?> blur = loader.loadClass(BLUR + "BlurConfig");
        config = getter(proxy, "getBlurConfig", blur);
        radius = getter(blur, "getBlurRadius", int.class);
        scaled = getter(blur, "getScaleBlurRadiusWithAmount", boolean.class);
        fullOpacity = getter(blur, "getPlatformBlurDrawableFullOpacity", boolean.class);
        mix = blur.getMethod("getPlatformMixConfig");
        shader = loader.loadClass(BLUR + "BlurMixConfig$BlurMixSingleWithShader");
        alphaWithBlur = getter(mix.getReturnType(), "getAlphaWithBlurAmount", boolean.class);
        Class<?> platform = loader.loadClass(BLUR + "platformblur.PlatformBlurDrawable");
        Class<?> blend = loader.loadClass("com.oplus.posteffect.drawable.BlendDrawable");
        drawable = getter(platform, "getBlurDrawable", blend);
        imageInfo = blend.getMethod("getDrawingImageInfo");
        Class<?> info = imageInfo.getReturnType();
        released = getter(info, "isRelease", boolean.class);
        image = info.getMethod("getImage");
        bitmap = getter(image.getReturnType(), "get", Bitmap.class);
        matrix = getter(blend, "getBitmapMatrix", Matrix.class);
        params = blend.getMethod("getDrawingParam");
        drawnRadius = getter(params.getReturnType(), "getBlurRadius", int.class);
        alpha = getter(blend, "getPaintAlpha", int.class);
    }

    private static Method getter(Class<?> type, String name, Class<?> result) throws NoSuchMethodException {
        Method method = type.getMethod(name);
        if (!result.isAssignableFrom(method.getReturnType())) throw new NoSuchMethodException(name);
        return method;
    }

    static ShadeBackdrop install(XposedInterface module, ClassLoader loader, BooleanSupplier enabled) {
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            var backdrop = new ShadeBackdrop(loader, enabled);
            hooks.add(backdrop.hook(module, loader.loadClass("com.oplus.systemui.scrim.ScrimViewExImp"),
                    "setBlurAmount", void.class, float.class, String.class));
            hooks.add(backdrop.hook(module, loader.loadClass(BLUR + "ViewBlurProxy"),
                    "setBlurAmount", void.class, float.class));
            hooks.add(backdrop.hook(module, loader.loadClass(BLUR + "platformblur.PlatformBlurDrawable"),
                    "applyBlurConfig", backdrop.drawable.getReturnType(), loader.loadClass(BLUR + "BlurConfig"), float.class));
            hooks.add(backdrop.hook(module, loader.loadClass("com.oplus.posteffect.drawable.BlendDrawable"),
                    "onDrawContent", void.class, Canvas.class));
            report(DiagnosticPoint.State.INSTALLED, null);
            return backdrop;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            unavailable(error);
            return null;
        }
    }

    private XposedInterface.HookHandle hook(XposedInterface module, Class<?> owner, String name,
                                            Class<?> result, Class<?>... parameters) throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name, parameters);
        if (method.getReturnType() != result) throw new NoSuchMethodException(name);
        return module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object[] override = null;
            Pull current = pull;
            if (current != null && enabled.getAsBoolean()) {
                try {
                    Object host = chain.getThisObject();
                    if (name.equals("setBlurAmount")) {
                        if (parameters.length == 2 && behind.getBoolean(host))
                            blur(current, host, (float) chain.getArg(0));
                        else if (parameters.length == 1 && current.view != null && proxyView.invoke(host) == current.view)
                            current.config = config.invoke(host);
                    } else if (name.equals("applyBlurConfig")) {
                        Object candidate = chain.getArg(0);
                        if (candidate != null && candidate == current.config)
                            override = configure(current, host, candidate, (float) chain.getArg(1));
                    } else if (host == current.target && draw(current, host, (Canvas) chain.getArg(0))) return null;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    if (name.equals("onDrawContent")) {
                        if (current.view != null) current.view.post(() -> {
                            if (pull == current) reset();
                        });
                    } else reset();
                    report(DiagnosticPoint.State.FAILED, error);
                }
            }
            return override == null ? chain.proceed() : chain.proceed(override);
        });
    }

    private static boolean allowed(View view, Enum<?> state, boolean qs) {
        if (view == null || !view.isAttachedToWindow() || state == null) return false;
        var context = view.getContext();
        var power = context.getSystemService(PowerManager.class);
        var lock = context.getSystemService(KeyguardManager.class);
        if (power == null || !power.isInteractive() || lock == null) return false;
        return switch (state.name()) {
            case "UNLOCKED" -> !lock.isKeyguardLocked() && !lock.isDeviceLocked();
            case "KEYGUARD" -> qs && lock.isKeyguardLocked();
            default -> false;
        };
    }

    void panel(boolean qs, float fraction, boolean tracking) {
        if (!enabled.getAsBoolean()) return;
        Pull current = pull;
        // The launcher can forward a pull directly to the controller, bypassing both touch windows.
        // A stationary lock screen also reports a full notification panel without a pull.
        if (current == null) {
            if (!tracking || !(fraction > 0)) return;
            current = new Pull();
            pull = current;
        }
        if (!qs && current.state != null && "KEYGUARD".equals(current.state.name())) return;
        current.motion.panel(qs, fraction, tracking);
        if (!current.motion.active()) reset();
    }

    private void blur(Pull current, Object host, float amount) throws ReflectiveOperationException {
        View view = (View) scrimView.invoke(host);
        Enum<?> state = (Enum<?>) scrimState.invoke(host);
        float previous = current.motion.progress();
        if (!Float.isFinite(amount) || !allowed(view, state, current.motion.controls()) ||
                (current.view != null && (current.view != view || current.scrim != host || current.state != state))) {
            reset();
            return;
        }
        if (current.view == null) {
            current.view = view;
            current.scrim = host;
            current.state = state;
            view.addOnAttachStateChangeListener(current);
        }
        current.motion.blur(Math.max(0, Math.min(1, amount)));
        if (previous != current.motion.progress()) view.postInvalidateOnAnimation();
    }

    private Object[] configure(Pull current, Object host, Object candidate, float fraction)
            throws ReflectiveOperationException {
        if (!current.motion.active() || !(fraction > 0 && fraction <= 1) || current.motion.progress() <= 0 ||
                current.state != scrimState.invoke(current.scrim)) {
            current.target = null;
            return null;
        }
        Object layers = mix.invoke(candidate);
        if ((int) radius.invoke(candidate) != ShadeMaterial.STOCK_RADIUS || !shader.isInstance(layers) ||
                !(boolean) scaled.invoke(candidate) || (boolean) fullOpacity.invoke(candidate) ||
                (boolean) alphaWithBlur.invoke(layers)) {
            current.target = null;
            return null;
        }
        current.target = drawable.invoke(host);
        if (current.target == null) return null;
        return new Object[]{candidate, ShadeMaterial.request(current.motion.progress(),
                "UNLOCKED".equals(current.state.name()))};
    }

    private boolean draw(Pull current, Object target, Canvas canvas) throws ReflectiveOperationException {
        if (!canvas.isHardwareAccelerated() || !current.view.isAttachedToWindow() ||
                current.state != scrimState.invoke(current.scrim)) return false;
        Object info = imageInfo.invoke(target);
        if (info == null || (boolean) released.invoke(info) || (int) drawnRadius.invoke(params.invoke(target)) <= 0) return false;
        Object content = image.invoke(info);
        Bitmap source = content == null ? null : (Bitmap) bitmap.invoke(content);
        if (source == null || source.isRecycled()) return false;
        int src = (int) alpha.invoke(target);
        Matrix original = (Matrix) matrix.invoke(target);
        DiagnosticPoint point;
        synchronized (current.motion) {
            if (current != pull || target != current.target || !current.motion.active() || current.motion.progress() <= 0 ||
                    !current.material.fit(original, source.getWidth(), source.getHeight(), canvas.getWidth(), canvas.getHeight()))
                return false;
            int visible = current.material.draw(canvas, source, src, current.motion,
                    "UNLOCKED".equals(current.state.name()));
            if (current.motion.pending()) current.view.postInvalidateOnAnimation();
            point = visible == 0 ? null : current.motion.controls() ? QS_SHADE_MATERIAL : NOTIFICATION_SHADE_MATERIAL;
        }
        if (point != null) point.observed();
        return true;
    }

    void reset() {
        Pull previous = pull;
        pull = null;
        if (previous != null && previous.view != null) {
            previous.view.removeOnAttachStateChangeListener(previous);
            previous.view.postInvalidateOnAnimation();
        }
    }

    static void unavailable(Throwable error) { report(DiagnosticPoint.State.UNSUPPORTED, error); }

    private static void report(DiagnosticPoint.State state, Throwable error) {
        for (DiagnosticPoint point : new DiagnosticPoint[]{NOTIFICATION_SHADE_MATERIAL, QS_SHADE_MATERIAL}) {
            DiagnosticReporter.report(point, state);
            if (error != null) DiagnosticReporter.failure(point, error);
        }
    }
}
