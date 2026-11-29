package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/** Extends the beam image layer of the native flashlight animation. */
final class NativeFlashlightBeam {
    static final String SERVICE = "268451919";
    private static final String ART_VIEW = "com.oplus.ule.lite.components.CircleImageLottieView";
    private static final String LOTTIE = "com.airbnb.lottie.LottieDrawable";
    private static final float APERTURE = 72f / 168f;
    private static final float ART_ASPECT = 144f / 168f;

    private final HookEntry module;
    private final NativeCameraCard nativeCards;
    private final Field outlinePath;
    private final WeakHashMap<View, Binding> cards = new WeakHashMap<>();
    private final Map<Drawable, Watch> watches = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Class<?>, Animation> animations = new HashMap<>();
    private final Set<Class<?>> unsupported = new HashSet<>();
    private MaterialContour materialContour;
    private Watch drawing;

    NativeFlashlightBeam(HookEntry module, NativeCameraCard nativeCards) throws ReflectiveOperationException {
        this.module = module;
        this.nativeCards = nativeCards;
        outlinePath = Reflect.field(Outline.class, "mPath", Path.class);
        ClassLoader loader = nativeCards.cardType.getClassLoader();
        try {
            Class<?> tuple = Reflect.type(loader, "kotlin.Triple");
            Field profile = Reflect.uniqueField(nativeCards.outline.getDeclaringClass(),
                    field -> Reflect.instance(field) && field.getType() == tuple);
            Field mode = Reflect.field(tuple, "first", Object.class);
            Method path = PluginClasses.materialPath(name -> Reflect.type(loader, name), tuple);
            materialContour = new MaterialContour(profile, mode, path);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.info("Native flashlight material contour unavailable");
        }
    }

    private static final class Binding {
        final WeakReference<View> content;
        WeakReference<ImageView> image = new WeakReference<>(null);
        WeakReference<Drawable> watched = new WeakReference<>(null);
        Binding(View content) { this.content = new WeakReference<>(content); }
    }

    private record Animation(Method min, Method max, Method renderMode, List<XposedInterface.HookHandle> hooks) { }
    private record Pose(Method render, WeakReference<Object> layer, Matrix transform, int alpha) { }
    private record MaterialContour(Field profile, Field mode, Method path) { }

    private static final class Watch {
        final Binding binding;
        final WeakReference<View> card;
        final WeakReference<ImageView> image;
        final boolean extend;
        Pose pose;

        Watch(Binding binding, View card, ImageView image, boolean extend) {
            this.binding = binding;
            this.card = new WeakReference<>(card);
            this.image = new WeakReference<>(image);
            this.extend = extend;
        }

        boolean activeFor(Drawable drawable) {
            View owner = card.get();
            ImageView target = image.get();
            View content = binding.content.get();
            return owner != null && owner.isAttachedToWindow() && content != null && content.getParent() == owner
                    && target != null && target.getDrawable() == drawable && drawable.getCallback() == target;
        }
    }

    void bind(View card, View content, String service) {
        Binding current = cards.get(card);
        if (current != null && current.content.get() == content && SERVICE.equals(service)) return;
        restore(cards.remove(card));
        if (content != null && SERVICE.equals(service)) cards.put(card, new Binding(content));
    }

    boolean isBound(View card) { return cards.containsKey(card); }

    Frame prepare(View card, boolean cameraInset, Predicate<View> centered) {
        Binding binding = cards.get(card);
        if (binding == null) return null;
        View content = binding.content.get();
        if (content == null || content.getParent() != card || !card.isAttachedToWindow()
                || !cameraInset && !containsCentered(content, centered)) return clear(binding);
        ImageView image = binding.image.get();
        if (artwork(image) == null) {
            image = findImage(content);
            binding.image = new WeakReference<>(image);
        }
        Drawable art = artwork(image);
        if (art == null || unsupported.contains(art.getClass())) return clear(binding);
        Animation animation = animations.get(art.getClass());
        if (animation == null) {
            animation = install(art.getClass());
            if (animation == null) return clear(binding);
        }

        if (!supportedRange((float) Reflect.call(animation.min(), art), (float) Reflect.call(animation.max(), art))
                || !(Reflect.call(animation.renderMode(), art) instanceof Enum<?> mode)
                || !mode.name().equals("HARDWARE")) {
            // A new composition can replace the previous one asynchronously.
            // Observe invalidation even when the current drawable is left intact.
            watch(binding, card, image, art, false);
            return null;
        }
        Rect bounds = art.copyBounds();
        RectF placed = new RectF(bounds);
        if (placed.isEmpty() || !image.getImageMatrix().mapRect(placed)) return clear(binding);
        placed.offset(image.getPaddingLeft(), image.getPaddingTop());
        float alpha = 1f;
        for (View node = image; node != card;) {
            if (node.getVisibility() != View.VISIBLE || !(node.getParent() instanceof View parent)
                    || node.getRotation() != 0f || node.getScaleX() <= 0f || node.getScaleY() <= 0f
                    || !node.getMatrix().mapRect(placed)) return clear(binding);
            placed.offset(node.getLeft() - parent.getScrollX(), node.getTop() - parent.getScrollY());
            alpha *= node.getAlpha();
            node = parent;
        }
        ViewOutlineProvider provider = card.getOutlineProvider();
        if (alpha <= 0f || provider == null) return clear(binding);

        Path clip = cardContour(card, provider);
        if (clip.isEmpty()) return clear(binding);
        RectF visible = new RectF();
        clip.computeBounds(visible);
        RectF target = beamBounds(placed, visible.top);
        Watch watch = watch(binding, card, image, art, target != null);
        if (watch == null || target == null) return null;
        return new Frame(watch, bounds, target, clip, Math.round(alpha * 255));
    }

    private Path cardContour(View card, ViewOutlineProvider provider) {
        Path clip = new Path();
        MaterialContour material = materialContour;
        if (material != null && material.profile().getDeclaringClass().isInstance(provider)) {
            try {
                Object profile = Reflect.get(material.profile(), provider);
                if (profile != null && Reflect.get(material.mode(), profile) instanceof Number mode
                        && mode.intValue() == 2) {
                    // ColorOS stores G2 rounding in private outline metadata.
                    // Use the material's path helper with this frame's own profile and bounds.
                    Rect bounds = nativeCards.outlineBounds(provider);
                    if (bounds == null) bounds = new Rect(0, 0, card.getWidth(), card.getHeight());
                    Reflect.call(material.path(), null, clip, bounds.left, bounds.top, bounds.right, bounds.bottom, profile);
                    if (!clip.isEmpty()) return clip;
                }
            } catch (RuntimeException | LinkageError unavailable) {
                materialContour = null;
                clip.rewind();
                module.error("Could not resolve the native flashlight material contour", unavailable);
            }
        }

        Outline outline = new Outline();
        provider.getOutline(card, outline);
        Rect rect = new Rect();
        if (outline.getRect(rect)) {
            float radius = outline.getRadius();
            clip.addRoundRect(new RectF(rect), radius, radius, Path.Direction.CW);
        } else if (Reflect.get(outlinePath, outline) instanceof Path path) {
            clip.set(path);
        }
        return clip;
    }

    static boolean supportedRange(float first, float last) {
        // The stock UPK packages the same layers in separate open and close ranges.
        return first == 0f && last >= 14f && last <= 15f || first == 22f && last >= 36f && last <= 37f;
    }

    static RectF beamBounds(RectF artwork, float cardTop) {
        float added = artwork.top - cardTop;
        if (artwork.isEmpty() || !Float.isFinite(added) || added < 0.25f) return null;
        return new RectF(artwork.left, cardTop, artwork.right, artwork.top + artwork.height() * APERTURE);
    }

    private Watch watch(Binding binding, View card, ImageView image, Drawable art, boolean extend) {
        if (binding.watched.get() != art) restore(binding);
        Watch current = watches.get(art);
        if (art.getCallback() != image) {
            restore(binding);
            return null;
        }
        if (current != null && current.binding != binding && current.activeFor(art)) return null;
        if (current != null && current.binding == binding && current.image.get() == image && current.extend == extend)
            return current;
        Watch watch = new Watch(binding, card, image, extend);
        watches.put(art, watch);
        binding.watched = new WeakReference<>(art);
        if (extend || current != null && current.extend) image.invalidate();
        return watch;
    }

    private Animation install(Class<?> type) {
        var hooks = new ArrayList<XposedInterface.HookHandle>(3);
        try {
            Method draw = Reflect.method(type, "draw", void.class, Canvas.class);
            Method invalidate = type.getDeclaredMethod("invalidateSelf");
            Method min = Reflect.method(type, "getMinFrame", float.class);
            Method max = Reflect.method(type, "getMaxFrame", float.class);
            ClassLoader loader = type.getClassLoader();
            Method renderMode = Reflect.method(type, "getRenderMode", Reflect.type(loader, "com.airbnb.lottie.RenderMode"));
            Class<?> imageLayer = Reflect.type(loader, "y0.d");
            Class<?> model = Reflect.type(loader, "y0.e");
            imageLayer.getDeclaredConstructor(type, model);
            Field layerModel = Reflect.uniqueField(imageLayer, field -> Reflect.instance(field) && field.getType() == model);
            Method imageId = Reflect.method(model, "n", String.class);
            Method layerDraw = Reflect.signature(imageLayer, void.class, Canvas.class, Matrix.class, int.class);
            hooks.add(module.hook(layerDraw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Watch watch = drawing;
                if (watch == null || Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
                Object layer = chain.getThisObject();
                if (!"image_0".equals(Reflect.call(imageId, Reflect.get(layerModel, layer)))) return chain.proceed();
                int alpha = (int) chain.getArg(2);
                // Preserve the image layer's native transform and opacity.
                // Only the beam is redrawn outside the old Lottie viewport.
                if (alpha > 0) watch.pose = new Pose(layerDraw, new WeakReference<>(layer),
                        new Matrix((Matrix) chain.getArg(1)), alpha);
                return null;
            }));
            hooks.add(module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                var art = (Drawable) chain.getThisObject();
                if (Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
                Watch watch = watches.get(art);
                Watch previous = drawing;
                drawing = watch != null && watch.extend && watch.activeFor(art) ? watch : null;
                if (drawing != null) drawing.pose = null;
                try {
                    return chain.proceed();
                } finally { drawing = previous; }
            }));
            // Keep the native drawable callback. Lottie uses it to resolve its assets.
            hooks.add(module.hook(invalidate).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                Watch watch = watches.get((Drawable) chain.getThisObject());
                View card = watch == null ? null : watch.card.get();
                if (card != null && card.isAttachedToWindow()) card.postInvalidateOnAnimation();
                return result;
            }));
            var animation = new Animation(min, max, renderMode, hooks);
            animations.put(type, animation);
            return animation;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            for (var hook : hooks) hook.unhook();
            unsupported.add(type);
            module.info("Native flashlight animation adapter unavailable");
            return null;
        }
    }

    record Frame(Watch watch, Rect bounds, RectF target, Path clip, int alpha) { }

    void draw(Frame frame, Canvas canvas) {
        Pose pose = frame.watch().pose;
        Object layer = pose == null ? null : pose.layer().get();
        if (layer == null) return;

        int save = canvas.save();
        try {
            if (!clipToViewport(canvas, frame.clip(), frame.target())) return;
            if (frame.alpha() < 255) canvas.saveLayerAlpha(frame.target(), frame.alpha());
            canvas.translate(frame.target().left, frame.target().top);
            canvas.scale(frame.target().width() / frame.bounds().width(),
                    frame.target().height() / (frame.bounds().height() * APERTURE));
            canvas.translate(-frame.bounds().left, -frame.bounds().top);
            Reflect.call(pose.render(), layer, canvas, pose.transform(), pose.alpha());
        } finally {
            canvas.restoreToCount(save);
        }
    }

    static boolean clipToViewport(Canvas canvas, Path outline, RectF target) {
        // Keep the native beam and its brightness right up to the card outline.
        return canvas.clipPath(outline) && canvas.clipRect(target);
    }

    private static boolean containsCentered(View view, Predicate<View> centered) {
        if (centered.test(view)) return true;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            if (containsCentered(group.getChildAt(i), centered)) return true;
        return false;
    }

    private static Drawable artwork(ImageView image) {
        if (image == null || image.getHeight() == 0 || !ART_VIEW.equals(image.getClass().getName())
                || Math.abs(image.getWidth() / (float) image.getHeight() - ART_ASPECT) > .04f) return null;
        Drawable art = image.getDrawable();
        return art != null && LOTTIE.equals(art.getClass().getName()) ? art : null;
    }

    private static ImageView findImage(View view) {
        if (view instanceof ImageView image && artwork(image) != null) return image;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            ImageView image = findImage(group.getChildAt(i));
            if (image != null) return image;
        }
        return null;
    }

    private Frame clear(Binding binding) {
        restore(binding);
        return null;
    }

    void reset(View card) { restore(cards.get(card)); }

    private void restore(Binding binding) {
        if (binding == null) return;
        Drawable art = binding.watched.get();
        binding.watched.clear();
        if (art == null) return;
        Watch watch = watches.get(art);
        if (watch == null || watch.binding != binding || !watches.remove(art, watch)) return;
        ImageView image = watch.image.get();
        if (image != null && watch.extend) image.invalidate();
    }

    void close() {
        for (Binding binding : cards.values()) restore(binding);
        cards.clear();
        for (Animation animation : animations.values()) for (var hook : animation.hooks()) hook.unhook();
        animations.clear();
    }
}
