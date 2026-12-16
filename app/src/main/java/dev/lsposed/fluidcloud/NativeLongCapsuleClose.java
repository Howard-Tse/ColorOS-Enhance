package dev.lsposed.fluidcloud;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Retargets the first card's native scale and clip endpoints for a long capsule. */
final class NativeLongCapsuleClose {
    private static final float STOCK_SCALE = .4f;
    private static final float EDGE_REVEAL_FRACTION = .125f;
    private static final float MAX_EDGE_REVEAL_DP = 24f;
    private static final float CLOSE_WIDTH_FRACTION = 1f / 3f;
    private static final String CARD_ANIMATION = "com.oplus.systemui.plugins.seedling.card.animation.";
    private final Class<?> containerType;
    private final Method selectedCapsule, cardState, buildScale, buildSize;
    private final Field selectedKey, stateWidth, stateHeight, scaleVariant;
    private final Field scaleView, scaleFrom, scaleTo, scaleDuration, scaleCurve;
    private final Field sizeView, widthFrom, heightFrom, sizeDuration, sizeCurve, sizeMode, sizeAlpha;
    private final Constructor<?> scaleConstructor, sizeConstructor;
    private final CapsuleCardFade fade;
    private int reported;

    record Shape(float scale, float width, float height) { }
    record Target(View card, Shape shape, CapsuleCardFade.Transition fade) { }

    NativeLongCapsuleClose(Class<?> capsule, Class<?> container, Class<?> context, NativeCameraCard cards)
            throws ReflectiveOperationException {
        ClassLoader loader = capsule.getClassLoader();
        boolean flat = cards.flattened;
        String r8 = CapsulePluginContract.FLATTENED;
        fade = new CapsuleCardFade(cards::updateHandoffMaterial);
        containerType = container;
        selectedCapsule = Reflect.method(container, "f", capsule, String.class);
        selectedKey = Reflect.field(container, flat ? "m" : "l", String.class);
        Class<?> state = Reflect.type(loader, flat ? r8 + "c5" : "com.oplus.systemui.plugins.seedling.capsule.animation.c");
        cardState = Reflect.method(cards.cardType, "getAnimatorState", state);
        stateWidth = Reflect.field(state, "a", float.class);
        stateHeight = Reflect.field(state, "b", float.class);

        Class<?> scale = Reflect.type(loader, flat ? r8 + "c3" : CARD_ANIMATION + "b");
        buildScale = Reflect.signature(scale, Animator.class, context);
        scaleVariant = Reflect.field(scale, flat ? "e" : "d", flat ? byte.class : int.class);
        scaleView = Reflect.field(scale, flat ? "f" : "e", flat ? View.class : Object.class);
        scaleFrom = Reflect.field(scale, flat ? "g" : "f", float.class);
        scaleTo = Reflect.field(scale, flat ? "h" : "g", float.class);
        scaleDuration = Reflect.field(scale, flat ? "i" : "h", long.class);
        scaleCurve = Reflect.field(scale, flat ? "j" : "i", PathInterpolator.class);
        scaleConstructor = scale.getDeclaredConstructor(View.class, float.class, float.class,
                long.class, PathInterpolator.class, int.class);
        scaleConstructor.setAccessible(true);

        Class<?> size = flat ? FlattenedPlugin.find(loader, "jf1", "kf1", type ->
                type.getDeclaredField("e").getType() == View.class && PluginClasses.has(type, Animator.class, context))
                : Reflect.type(loader, CARD_ANIMATION + "J");
        buildSize = Reflect.signature(size, Animator.class, context);
        sizeView = Reflect.field(size, flat ? "e" : "d", View.class);
        widthFrom = Reflect.field(size, flat ? "f" : "e", float.class);
        heightFrom = Reflect.field(size, flat ? "h" : "g", float.class);
        sizeDuration = Reflect.field(size, flat ? "j" : "i", long.class);
        sizeCurve = Reflect.field(size, flat ? "k" : "j", PathInterpolator.class);
        sizeMode = Reflect.field(size, flat ? "l" : "k", int.class);
        sizeAlpha = Reflect.field(size, flat ? "m" : "l", int.class);
        sizeConstructor = size.getDeclaredConstructor(View.class, float.class, float.class, float.class,
                float.class, long.class, PathInterpolator.class, int.class, int.class);
        sizeConstructor.setAccessible(true);
    }

    View capsule(View node) {
        if (containerType.isInstance(node)) {
            String key = (String) Reflect.get(selectedKey, node);
            return key == null ? null : (View) Reflect.call(selectedCapsule, node, key);
        }
        if (node instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View selected = capsule(group.getChildAt(i));
            if (selected != null) return selected;
        }
        return null;
    }

    Target target(View card, int capsuleWidth, int capsuleHeight, boolean interrupted) {
        float initialWidth = card.getMeasuredWidth();
        float initialHeight = card.getMeasuredHeight();
        float initialScale = 1f;
        if (interrupted) {
            Object state = Reflect.call(cardState, card);
            if (state != null) {
                initialWidth = (float) Reflect.get(stateWidth, state);
                initialHeight = (float) Reflect.get(stateHeight, state);
            }
            initialScale = card.getScaleX();
        }
        Shape shape = shape(capsuleWidth, capsuleHeight, card.getMeasuredWidth(),
                card.getResources().getDisplayMetrics().density, initialScale, initialWidth, initialHeight);
        return shape == null ? null : new Target(card, shape, new CapsuleCardFade.Transition(card));
    }

    static Shape shape(int capsuleWidth, int capsuleHeight, int cardWidth, float density,
                       float initialScale, float initialWidth, float initialHeight) {
        float minimumWidth = STOCK_SCALE * cardWidth;
        if (cardWidth <= 0 || capsuleWidth <= minimumWidth || capsuleWidth >= cardWidth
                || capsuleHeight <= 0 || !(initialScale >= STOCK_SCALE) || !Float.isFinite(initialScale)) return null;
        // Keep the scale and vertical endpoint tied to the capsule. The narrower
        // centered clip lets the capsule's own content emerge on both sides.
        float scale = Math.min(initialScale, (float) Math.sqrt((float) capsuleWidth / cardWidth));
        float reveal = Math.min(capsuleWidth * EDGE_REVEAL_FRACTION, MAX_EDGE_REVEAL_DP * density);
        float closeWidth = Math.max(minimumWidth, capsuleWidth - 2f * reveal);
        float width = closeWidth * CLOSE_WIDTH_FRACTION / scale;
        float height = capsuleHeight / scale;
        if (!(width <= initialWidth && height <= initialHeight)) return null;
        return new Shape(scale, width, height);
    }

    void finishWith(Target target, Animator scene) { fade.finishWith(target.fade(), scene); }

    void install(HookEntry module, Supplier<Target> current, BooleanSupplier opening,
                 ArrayList<XposedInterface.HookHandle> hooks) {
        if (!module.deoptimize(buildScale) || !module.deoptimize(buildSize))
            throw new IllegalStateException("Native card collapse fragments could not be deoptimized");
        hooks.add(module.hook(buildScale).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Target target = current.get();
            Object fragment = chain.getThisObject();
            if (target == null || Reflect.get(scaleView, fragment) != target.card()
                    || scaleVariant.getInt(fragment) != 2
                    || (float) Reflect.get(scaleTo, fragment) != STOCK_SCALE) return chain.proceed();
            Object replacement = scaleConstructor.newInstance(target.card(), Reflect.get(scaleFrom, fragment),
                    target.shape().scale(), Reflect.get(scaleDuration, fragment), Reflect.get(scaleCurve, fragment), 0);
            return chain.proceedWith(replacement);
        }));
        hooks.add(module.hook(buildSize).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Target target = current.get();
            Object fragment = chain.getThisObject();
            if (target == null) {
                Object result = chain.proceed();
                if (opening.getAsBoolean() && result instanceof ValueAnimator clock)
                    fade.open((View) Reflect.get(sizeView, fragment), clock);
                return result;
            }
            if (Reflect.get(sizeView, fragment) != target.card()) return chain.proceed();
            Shape shape = target.shape();
            Object replacement = sizeConstructor.newInstance(target.card(), Reflect.get(widthFrom, fragment),
                    shape.width(), Reflect.get(heightFrom, fragment), shape.height(),
                    Reflect.get(sizeDuration, fragment), Reflect.get(sizeCurve, fragment), Reflect.get(sizeMode, fragment),
                    (int) Reflect.get(sizeAlpha, fragment) == 255 ? 512 : 0);
            Object result = chain.proceedWith(replacement);
            if (result instanceof ValueAnimator clock) fade.close(target.fade(), clock);
            if (reported++ < 3) module.info("Native long capsule close target "
                    + Math.round(shape.width() * shape.scale()) + "x" + Math.round(shape.height() * shape.scale()));
            return result;
        }));
    }
}
