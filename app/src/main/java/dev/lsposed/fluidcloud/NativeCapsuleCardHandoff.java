package dev.lsposed.fluidcloud;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.app.KeyguardManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Looper;
import android.view.Display;
import android.view.View;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/** Corrects capsule and leading-card geometry inside native handoff scenes. */
final class NativeCapsuleCardHandoff {
    private static final String SEEDLING = "com.oplus.systemui.plugins.seedling.";
    private static final String ENGINE = SEEDLING + "engine.animatorengine.";
    private static final String ANIMATION = SEEDLING + "capsule.animation.";
    private static final String CAPSULE_VIEWS = SEEDLING + "capsule.ui.view.";
    private final Class<?> capsuleType, containerType, contextType;
    private final boolean flattened;
    private final Method buildScene, playScene, legacyEntry, boundsAnimator, cameraEdges, setFrame;
    private final Field sceneName, capsule, cameraTop, cameraBottom;
    private final Field alpha, scale, translationX, translationY, left, top, right, bottom;
    private final Constructor<?> stateConstructor;
    private Scene scene;
    private NativeLongCapsuleClose.Target closingTarget;
    private boolean interruptedOpen;
    private boolean failed;
    private boolean adjusted;
    private int reportedFrameCorrections;
    private int reportedReversals;

    private enum Scene {
        OPEN, CLOSE, CLOSE_INTERRUPTED;

        static Scene named(String name) {
            if (name == null) return null;
            return switch (name) {
                case "CAPSULE_TO_CARD" -> OPEN;
                case "CARD_TO_CAPSULE" -> CLOSE;
                case "CARD_TO_CAPSULE_BY_INTERRUPT" -> CLOSE_INTERRUPTED;
                default -> null;
            };
        }
    }

    private record CameraBand(View view, View parent, int top, int bottom, int restTop, int restHeight,
                              int restWidth, int holeWidth) { }

    NativeCapsuleCardHandoff(ClassLoader loader, boolean flattened) throws ReflectiveOperationException {
        this.flattened = flattened;
        String r8 = CapsulePluginContract.FLATTENED;
        capsuleType = Reflect.type(loader, CAPSULE_VIEWS + "CapsuleView");
        containerType = Reflect.type(loader, CAPSULE_VIEWS + "CapsuleContainer");
        boolean original = ColorOs16Plugin.originalCapsule(containerType);
        boolean legacy = original || ColorOs16Plugin.capsule(containerType);
        String engine = original ? "r5." : "d5.";
        String animation = original ? "u4." : "g4.";
        Class<?> scene = Reflect.type(loader, legacy ? engine + "j" : flattened ? r8 + "z4" : ENGINE + "h");
        contextType = Reflect.type(loader, legacy ? engine + "t" : flattened ? r8 + "t11" : ENGINE + "o");
        // In both 16 layouts r(Object) enters through g/b, then v builds all fragments.
        legacyEntry = legacy ? Reflect.method(scene, original ? "g" : "b", Animator.class, contextType) : null;
        buildScene = legacy ? Reflect.method(scene, "v", Animator.class, contextType)
                : flattened ? Reflect.method(scene, "r", Animator.class, contextType)
                : Reflect.signature(scene, Animator.class, contextType);
        playScene = Reflect.method(scene, legacy ? "r" : flattened ? "q" : "s", void.class, Object.class);
        sceneName = legacy ? Reflect.field(scene, original ? "t" : "s", String.class)
                : flattened ? Reflect.field(scene, "j", String.class)
                : Reflect.uniqueField(scene, field -> Reflect.instance(field) && field.getType() == String.class);

        Class<?> pair = Reflect.type(loader, original ? "v8.h" : legacy ? "e7.h" : "kotlin.Pair");
        cameraEdges = Reflect.method(containerType, legacy ? "h" : "g", pair, int.class);
        cameraTop = Reflect.field(pair, original ? "m" : legacy ? "l" : "first", Object.class);
        cameraBottom = Reflect.field(pair, original ? "n" : legacy ? "m" : "second", Object.class);
        setFrame = Reflect.method(View.class, "setLeftTopRightBottom", void.class,
                int.class, int.class, int.class, int.class);

        Class<?> builder = Reflect.type(loader, legacy ? animation + "q" : flattened ? r8 + "dw0" : "com.heytap.log.collect.auto.d");
        Class<?> stateType = Reflect.type(loader, legacy ? animation + "s" : flattened ? r8 + "om" : ANIMATION + "q");
        Class<?> properties = Reflect.type(loader, legacy ? animation + "b" : flattened ? r8 + "w4" : ANIMATION + "b");
        boundsAnimator = Reflect.signature(builder, ValueAnimator.class, stateType, stateType, properties);
        capsule = legacy ? Reflect.field(builder, "b", capsuleType) : Reflect.field(builder, flattened ? "e" : "d", Object.class);
        if (legacy) {
            Reflect.field(builder, "a", containerType);
            Reflect.method(stateType, "a", void.class, capsuleType);
            if (!Reflect.instance(sceneName) || !Reflect.instance(capsule))
                throw new NoSuchFieldException("Native scene owner");
        }
        stateConstructor = stateType.getDeclaredConstructor(float.class, float.class, float.class, float.class,
                int.class, int.class, int.class, int.class);
        stateConstructor.setAccessible(true);
        alpha = Reflect.field(stateType, "a", float.class);
        scale = Reflect.field(stateType, "b", float.class);
        translationX = Reflect.field(stateType, "c", float.class);
        translationY = Reflect.field(stateType, "d", float.class);
        left = Reflect.field(stateType, "e", int.class);
        top = Reflect.field(stateType, "f", int.class);
        right = Reflect.field(stateType, "g", int.class);
        bottom = Reflect.field(stateType, "h", int.class);
    }

    void install(HookEntry module, NativeCameraCard cards, View capsuleRoot, BooleanSupplier enabled,
                 ArrayList<XposedInterface.HookHandle> hooks) throws ReflectiveOperationException {
        if (!module.deoptimize(playScene) || !module.deoptimize(buildScene)
                || legacyEntry != null && !module.deoptimize(legacyEntry))
            throw new IllegalStateException("Native capsule handoff scene could not be deoptimized");
        if (flattened) {
            Class<?> scene = buildScene.getDeclaringClass();
            Class<?> interruptContext = Reflect.type(scene.getClassLoader(), CapsulePluginContract.FLATTENED + "pu");
            if (!module.deoptimize(Reflect.method(scene, "e", Animator.class, contextType))
                    || !module.deoptimize(Reflect.method(scene, "g", Animator.class, interruptContext)))
                throw new IllegalStateException("Native capsule scene entry could not be deoptimized");
        }

        NativeLongCapsuleClose longClose = legacyEntry == null ? installLongClose(module, cards, hooks) : null;
        hooks.add(module.hook(buildScene).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (failed || Looper.myLooper() != Looper.getMainLooper() || !enabled.getAsBoolean())
                return chain.proceed();
            Scene current = Scene.named((String) Reflect.get(sceneName, chain.getThisObject()));
            if (current == null) return chain.proceed();
            Scene previous = scene;
            NativeLongCapsuleClose.Target previousTarget = closingTarget;
            scene = current;
            closingTarget = current == Scene.OPEN || longClose == null ? null
                    : closeTarget(module, longClose, cards, capsuleRoot, current == Scene.CLOSE_INTERRUPTED);
            try {
                Object result = chain.proceed();
                if (closingTarget != null && result instanceof Animator animator)
                    longClose.finishWith(closingTarget, animator);
                return result;
            }
            finally { scene = previous; closingTarget = previousTarget; }
        }));
        hooks.add(module.hook(boundsAnimator).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (scene == null || failed || Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
            Object builder = chain.getThisObject();
            Object from = chain.getArg(0);
            Object to = chain.getArg(1);
            Object timing = chain.getArg(2);
            CameraBand band = null;
            Object[] patched = null;
            try {
                band = cameraBand(builder);
                if (band != null) patched = adapt(band, from, to, timing);
                if (patched != null && !adjusted) {
                    adjusted = true;
                    android.util.Log.i("COSCameraHandoff", "Applied native optical height floor");
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                failed = true;
                module.error("Native camera capsule handoff failed; retaining native bounds", unavailable);
            }
            Object result = patched == null ? chain.proceed() : chain.proceed(patched);
            if (!failed && band != null && result instanceof ValueAnimator animator)
                protectRenderedFrames(animator, band, scene, interruptedOpen, enabled);
            return result;
        }));
        if (legacyEntry == null) try {
            installInterruptedOpen(module, hooks);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.error("Native interrupted capsule disappearance unavailable", unavailable);
        }
    }

    private NativeLongCapsuleClose installLongClose(HookEntry module, NativeCameraCard cards,
                                                    ArrayList<XposedInterface.HookHandle> hooks) {
        int start = hooks.size();
        try {
            var adapter = new NativeLongCapsuleClose(capsuleType, containerType, contextType, cards);
            adapter.install(module, () -> closingTarget, () -> scene == Scene.OPEN, hooks);
            return adapter;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            while (hooks.size() > start) hooks.removeLast().unhook();
            module.info("Native long capsule close geometry unavailable");
            return null;
        }
    }

    private NativeLongCapsuleClose.Target closeTarget(HookEntry module, NativeLongCapsuleClose adapter,
            NativeCameraCard cards, View capsuleRoot, boolean interrupted) {
        try {
            View card = cards.cameraAnchoredLeadingCard();
            if (card == null) return null;
            View view = adapter.capsule(capsuleRoot);
            if (view == null || !(view.getParent() instanceof View parent) || !canUseCameraShape(view, parent))
                return null;
            return adapter.target(card, view.getMeasuredWidth(), view.getMeasuredHeight(), interrupted);
        } catch (RuntimeException | LinkageError unavailable) {
            module.error("Native long capsule close geometry unavailable", unavailable);
            return null;
        }
    }

    private void installInterruptedOpen(HookEntry module, ArrayList<XposedInterface.HookHandle> hooks)
            throws ReflectiveOperationException {
        // This firmware shares the fragment class with two other transitions.
        // Variant 1 is DisappearByInterruptAnimatorFragment.
        String name = flattened ? CapsulePluginContract.FLATTENED + "rt" : ANIMATION + "s";
        Class<?> type = Reflect.type(capsuleType.getClassLoader(), name);
        Method build = Reflect.signature(type, Animator.class, contextType);
        Field variant = Reflect.field(type, flattened ? "e" : "d", flattened ? byte.class : int.class);
        Reflect.uniqueField(type, field -> Reflect.instance(field) && field.getType() == capsuleType);
        if (!module.deoptimize(build)) throw new IllegalStateException("Native interrupted fragment is inlined");
        hooks.add(module.hook(build).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (scene != Scene.OPEN || failed || Looper.myLooper() != Looper.getMainLooper()
                    || variant.getInt(chain.getThisObject()) != 1) return chain.proceed();
            boolean previous = interruptedOpen;
            interruptedOpen = true;
            try { return chain.proceed(); }
            finally { interruptedOpen = previous; }
        }));
    }

    private CameraBand cameraBand(Object builder) throws ReflectiveOperationException {
        Object owner = Reflect.get(capsule, builder);
        if (!(owner instanceof View view) || !capsuleType.isInstance(view)
                || !(view.getParent() instanceof View parent) || !containerType.isInstance(parent)) return null;
        if (!canUseCameraShape(view, parent)) return null;
        int height = view.getMeasuredHeight();
        Object edges = Reflect.call(cameraEdges, parent, height);
        int cameraY = (int) Reflect.get(cameraTop, edges);
        int cameraEnd = (int) Reflect.get(cameraBottom, edges);
        if (cameraY < 0 || cameraEnd <= cameraY || cameraEnd > parent.getHeight()
                || cameraEnd - cameraY > height) return null;

        return new CameraBand(view, parent, cameraY, cameraEnd, (parent.getMeasuredHeight() - height) / 2,
                height, view.getMeasuredWidth(), cameraEnd - cameraY);
    }

    private Object[] adapt(CameraBand band, Object from, Object to, Object timing) throws ReflectiveOperationException {
        Object nextFrom = correct(from, band.top(), band.bottom());
        Object nextTo = correct(to, band.top(), band.bottom());
        return nextFrom == from && nextTo == to ? null : new Object[]{nextFrom, nextTo, timing};
    }

    private void protectRenderedFrames(ValueAnimator animator, CameraBand band, Scene running, boolean reversal,
                                      BooleanSupplier enabled) {
        animator.addUpdateListener(frame -> {
            View view = band.view();
            if (failed || view.getParent() != band.parent() || view.getWidth() <= 0
                    || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f
                    || !enabled.getAsBoolean()) return;
            // The stock callback has applied the current scale and bounds. Check the
            // projected interval here because an interruption can reuse transient
            // scale and pivot values, and integer interpolation can round both edges.
            int y = view.getTop();
            int height = view.getHeight();
            float factor = view.getScaleY();
            float offset = view.getTranslationY();
            float pivot = view.isPivotSet() ? view.getPivotY() : Float.NaN;
            int minimumTop = band.top();
            int minimumBottom = band.bottom();
            if (reversal) {
                float width = view.getWidth() * view.getScaleX();
                float fraction = reversalHeightFraction(width, band.holeWidth(), band.restWidth());
                // On a reversal a nearly full-width capsule should keep its own
                // silhouette. Release that minimum as it narrows toward the hole.
                minimumTop -= Math.round(Math.max(0, band.top() - band.restTop()) * fraction);
                minimumBottom += Math.round(Math.max(0, band.restTop() + band.restHeight() - band.bottom()) * fraction);
            }
            Rect bounds = renderedVerticalBounds(y, height, minimumTop, minimumBottom, factor, offset, pivot);
            if (bounds == null) return;
            try {
                Reflect.call(setFrame, view, view.getLeft(), bounds.top, view.getRight(), bounds.bottom);
                if (reversal ? reportedReversals++ < 6 : reportedFrameCorrections++ < 6)
                    android.util.Log.i("COSCameraHandoff", "Corrected rendered capsule bounds in "
                            + (reversal ? "interrupted OPEN" : running) + ": " + y + ".." + (y + height) + " -> " + bounds.top + ".." + bounds.bottom
                            + " (camera " + band.top() + ".." + band.bottom() + ", scale " + factor + ")");
            } catch (RuntimeException | LinkageError unavailable) {
                failed = true;
                android.util.Log.w("COSCameraHandoff", "Rendered capsule bounds unavailable", unavailable);
            }
        });
    }

    static float reversalHeightFraction(float width, int holeWidth, int restingWidth) {
        if (holeWidth <= 0 || restingWidth <= holeWidth || !Float.isFinite(width)) return 0f;
        float fraction = Math.max(0f, Math.min(1f, (width - holeWidth) / (restingWidth - holeWidth)));
        return fraction * (2f - fraction);
    }

    static Rect renderedVerticalBounds(int top, int height, int cameraTop, int cameraBottom,
                                       float scale, float offset, float pivot) {
        if (height < 0 || cameraBottom <= cameraTop || !(scale >= .25f && scale <= 2f)
                || !Float.isFinite(offset)) return null;
        float center = Float.isFinite(pivot) ? pivot : height / 2f;
        float projectedTop = top + offset + center * (1f - scale);
        float projectedHeight = height * scale;
        if (projectedTop <= cameraTop && projectedTop + projectedHeight >= cameraBottom) return null;

        // Leave one local pixel for rounding back into the integer view frame.
        int minHeight = (int) Math.ceil((cameraBottom - cameraTop) / scale) + 1;
        int correctedHeight = Math.max(height, minHeight);
        float correctedPivot = Float.isFinite(pivot) ? pivot : correctedHeight / 2f;
        float transform = offset + correctedPivot * (1f - scale);
        float minTop = cameraBottom - correctedHeight * scale;
        float target = Math.max(minTop, Math.min(cameraTop, projectedTop - (correctedHeight * scale - projectedHeight) / 2f));
        int correctedTop = (int) Math.floor(target - transform);
        if (correctedTop + transform + correctedHeight * scale < cameraBottom) correctedTop++;
        return new Rect(0, correctedTop, 0, correctedTop + correctedHeight);
    }

    private static boolean canUseCameraShape(View capsule, View parent) {
        Display display = capsule.getDisplay();
        if (display == null || display.getDisplayId() != Display.DEFAULT_DISPLAY
                || capsule.getResources().getConfiguration().orientation != Configuration.ORIENTATION_PORTRAIT
                || !parent.isLaidOut() || capsule.getMeasuredWidth() <= 0 || capsule.getMeasuredHeight() <= 0)
            return false;
        KeyguardManager keyguard = capsule.getContext().getSystemService(KeyguardManager.class);
        var cutout = display.getCutout();
        if (keyguard == null || keyguard.isKeyguardLocked() || cutout == null) return false;
        Rect safeArea = cutout.getBoundingRectTop();
        int width = capsule.getResources().getDisplayMetrics().widthPixels;
        if (safeArea.isEmpty() || safeArea.left <= 0 || safeArea.right >= width
                || Math.abs(safeArea.exactCenterX() - width / 2f) > width * .15f) return false;
        int[] location = new int[2];
        parent.getLocationOnScreen(location);
        int measuredWidth = capsule.getMeasuredWidth();
        int restingLeft = location[0] + (parent.getWidth() - measuredWidth) / 2;
        int restingTop = location[1] + (parent.getHeight() - capsule.getMeasuredHeight()) / 2;
        return safeArea.centerX() >= restingLeft && safeArea.centerX() < restingLeft + measuredWidth
                && safeArea.bottom > restingTop && safeArea.top < restingTop + capsule.getMeasuredHeight();
    }

    private Object correct(Object original, int cameraY, int cameraEnd) throws ReflectiveOperationException {
        var bounds = new Rect(left.getInt(original), top.getInt(original), right.getInt(original), bottom.getInt(original));
        float factor = scale.getFloat(original);
        float y = translationY.getFloat(original);
        Rect fixed = handoffBounds(bounds, cameraY, cameraEnd, factor, y);
        if (fixed == bounds) return original;
        return stateConstructor.newInstance(alpha.getFloat(original), factor, translationX.getFloat(original), y,
                fixed.left, fixed.top, fixed.right, fixed.bottom);
    }

    static Rect handoffBounds(Rect bounds, int cameraY, int cameraEnd, float scale, float offsetY) {
        if (cameraEnd <= cameraY || !(scale >= .25f && scale <= 2f) || !Float.isFinite(offsetY)) return bounds;
        int minHeight = (int) Math.ceil((cameraEnd - cameraY) / scale);
        if (bounds.height() >= minHeight) return bounds;
        // Leave the native horizontal trajectory intact, including the zero-width hidden frame.
        int top = Math.round((cameraY + cameraEnd) / 2f - offsetY - minHeight / 2f);
        return new Rect(bounds.left, top, bounds.right, top + minHeight);
    }
}
