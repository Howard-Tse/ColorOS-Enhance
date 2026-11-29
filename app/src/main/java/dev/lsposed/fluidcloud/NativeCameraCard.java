package dev.lsposed.fluidcloud;

import android.app.KeyguardManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/** Changes native measured geometry before its own appear/disappear scenes are built. */
final class NativeCameraCard {
    static final String VIEWS = "com.oplus.systemui.plugins.seedling.card.ui.view.";
    interface Lookup { Class<?> load(String name) throws ClassNotFoundException; }
    final Class<?> containerType, cardType, rootType;
    final Method layout, measure, cardLayout, intrinsicHeight, centers, detach, rootUpdate, windowAdd, blurBounds, outline, foreground, cardAlpha;
    final boolean legacy;
    final NativeCardSpacing spacing = new NativeCardSpacing();
    private final Field capsuleRect, content, outlineRect;
    final Field windowRoot;
    private final Method adapterPosition, layoutPosition;
    private final Method setFrame;
    private final Class<?> mediaBackgroundType;
    private final Class<?> pageBackgroundType;
    private final Class<?> blurBackgroundType;
    private final Method blurAlpha;
    private final java.util.function.BiFunction<ViewGroup, Float, Plan> geometryOverride;
    private final WeakHashMap<ViewGroup, Rect> testedAnchors = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Rect> openAnchors = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Position> positions = new WeakHashMap<>();
    private final WeakHashMap<View, Margin> margins = new WeakHashMap<>();
    private final WeakHashMap<View, Backdrop> backgrounds = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Clip> clips = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> stablePositions = new WeakHashMap<>();
    private final WeakHashMap<View, Rect> morphMasks = new WeakHashMap<>();
    private final WeakHashMap<View, Decorations> decorations = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> resizeMaterialHeights = new WeakHashMap<>();
    private final java.util.Set<View> sharedStrokeHosts = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private final WeakHashMap<View, java.lang.ref.WeakReference<CameraHeaderSurface>> headers = new WeakHashMap<>();
    private final WeakHashMap<View, java.lang.ref.WeakReference<CameraMaterialSurface>> materialSurfaces = new WeakHashMap<>();
    private final WeakHashMap<View, java.lang.ref.WeakReference<CameraCardForeground>> foregrounds = new WeakHashMap<>();
    private final WeakHashMap<View, External> external = new WeakHashMap<>();
    private Class<?> externalParentType;
    private final WeakHashMap<ViewGroup, android.view.ViewTreeObserver.OnPreDrawListener> ownershipChecks = new WeakHashMap<>();
    private final WeakHashMap<View, String> frameTraces = new WeakHashMap<>();
    java.util.function.Consumer<Throwable> onFailure = error -> { };
    private final NativeCardMaterial materials = new NativeCardMaterial();
    private final WeakHashMap<View, Elevation> elevations = new WeakHashMap<>();
    private final java.util.Set<View> mutedBlur = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private final WeakHashMap<View, Float> handoffDarkness = new WeakHashMap<>();
    private boolean handoffBlurAvailable = true;
    private boolean aligning;
    private record Position(float nativeY, float appliedY, int inset, boolean enabled) { }
    private record Margin(int nativeTop, int appliedTop) { }
    private record Clip(boolean children, boolean padding, boolean outline, boolean ownsOutline) { }
    private record Backdrop(Rect nativeBounds, Rect appliedBounds, boolean fillsParent) { }
    private record Elevation(float nativeValue, float appliedValue) { }
    private record Decorations(CardHeaderDrawable background, CardHeaderDrawable foreground) { }
    private record MaterialOutline(android.view.ViewOutlineProvider provider, Rect mask, int width, int height) { }
    private record External(int inset, Rect camera) { }
    final boolean alternateLegacy;
    record Plan(float translationY, int inset) { }
    record Morph(Rect mask, float translationY) { }

    NativeCameraCard(ClassLoader loader) throws ReflectiveOperationException {
        this(name -> Reflect.type(loader, name));
    }
    NativeCameraCard(Lookup lookup) throws ReflectiveOperationException {
        this(lookup, null);
    }
    NativeCameraCard(Lookup lookup, java.util.function.BiFunction<ViewGroup, Float, Plan> geometryOverride)
            throws ReflectiveOperationException {
        this.geometryOverride = geometryOverride;
        containerType = lookup.load(VIEWS + "CardContainer");
        cardType = lookup.load(VIEWS + "CardView");
        alternateLegacy = ColorOs16Plugin.cards(cardType);
        Class<?> root; boolean old;
        if (alternateLegacy) { root = lookup.load(ColorOs16Plugin.CARD_ROOT); old = true; }
        else try { root = lookup.load(VIEWS + "e"); old = false; }
        catch (ClassNotFoundException missing) { root = lookup.load("i5.d"); old = true; }
        legacy = old; rootType = root;
        if (!ViewGroup.class.isAssignableFrom(containerType) || !FrameLayout.class.isAssignableFrom(cardType)
                || !FrameLayout.class.isAssignableFrom(rootType)) throw new NoSuchMethodException("Card view types");
        capsuleRect = Reflect.field(rootType, alternateLegacy ? "r" : legacy ? "s" : "h", Rect.class);
        content = Reflect.field(cardType, alternateLegacy ? "r" : legacy ? "s" : "i", View.class);
        layout = Reflect.method(containerType, legacy ? "i" : "k", void.class);
        centers = Reflect.method(containerType, "getItemViewsCenter", List.class);
        Reflect.method(rootType, "getCardStartLocation", int.class);
        Reflect.method(rootType, "getCardContainer", containerType);
        adapterPosition = Reflect.method(containerType, "getChildAdapterPosition", int.class, View.class);
        layoutPosition = Reflect.method(containerType, "getChildLayoutPosition", int.class, View.class);
        setFrame = Reflect.method(View.class, "setLeftTopRightBottom", void.class, int.class, int.class, int.class, int.class);
        measure = Reflect.method(cardType, "onMeasure", void.class, int.class, int.class);
        cardLayout = Reflect.method(cardType, "onLayout", void.class, boolean.class, int.class, int.class, int.class, int.class);
        intrinsicHeight = Reflect.method(cardType, "getIntrinsicHeight", int.class);
        blurBounds = Reflect.method(cardType, "setLeftTopRightBottomForBlur", void.class, Rect.class);
        Class<?> outlineType = lookup.load(alternateLegacy ? ColorOs16Plugin.CARD_OUTLINE
                : legacy ? "j6.h" : "com.oplus.systemui.plugins.common.util.j");
        if (!android.view.ViewOutlineProvider.class.isAssignableFrom(outlineType)) outlineType = PluginClasses.outline(cardType);
        Field rect;
        try{rect=Reflect.field(outlineType,legacy?"c":"a",Rect.class);}
        catch(NoSuchFieldException missing){rect=Reflect.uniqueField(outlineType,field->Reflect.instance(field)&&field.getType()==Rect.class);}
        outlineRect=rect;
        outline = Reflect.method(outlineType, "getOutline", void.class, View.class, android.graphics.Outline.class);
        foreground = Reflect.method(cardType, "dispatchDraw", void.class, android.graphics.Canvas.class);
        cardAlpha = Reflect.method(cardType, "setAlpha", void.class, float.class);
        blurBackgroundType = lookup.load(VIEWS + "CardBackgroundView");
        blurAlpha = Reflect.method(blurBackgroundType, "setBlurRadiusFollowAlpha", void.class, float.class);
        detach = Reflect.method(containerType, "onDetachedFromWindow", void.class);
        Method update;
        try{update=Reflect.method(rootType,legacy?"e":"d",void.class);}
        catch(NoSuchMethodException changed){update=Reflect.signature(rootType,void.class,String.class);}
        rootUpdate=update;
        windowAdd = Reflect.method(lookup.load(alternateLegacy ? ColorOs16Plugin.CARD_WINDOW : legacy ? "l5.h"
                : "com.oplus.systemui.plugins.seedling.card.window.i"), "a", void.class, boolean.class);
        windowRoot = Reflect.field(windowAdd.getDeclaringClass(), legacy ? "f" : "g", rootType);
        Class<?> media;
        try { media = lookup.load("com.oplus.systemui.plugins.shared.template.component.media.view.MediaBackGroundView"); }
        catch (ClassNotFoundException missing) { media = null; }
        mediaBackgroundType = media != null && View.class.isAssignableFrom(media) ? media : null;
        Class<?> page;
        try { page = lookup.load("com.oplus.systemui.plugins.shared.template.page.view.PageBackgroundView"); }
        catch (ClassNotFoundException missing) { page = null; }
        pageBackgroundType = page != null && FrameLayout.class.isAssignableFrom(page) ? page : null;
    }

    /** The header grows by the same amount the native container moves up: content stays clear. */
    static Plan plan(Rect capsule, Rect cutout, int width, int statusHeight,
                     float nativeY, int divider, boolean portrait, boolean unlocked) {
        if (!portrait || !unlocked || capsule == null || cutout == null || capsule.isEmpty()
                || cutout.isEmpty() || width <= 0 || statusHeight <= 0 || !Float.isFinite(nativeY)
                || divider < 0 || capsule.top < 0 || capsule.bottom > statusHeight * 2
                || capsule.height() > statusHeight || cutout.left <= 0 || cutout.right >= width
                || Math.abs(cutout.exactCenterX() - width / 2f) > width * .15f
                || !capsule.contains(cutout.centerX(), capsule.centerY())) return null;
        float nativeTop = nativeY + divider;
        int inset = Math.round(nativeTop - capsule.top);
        if (inset <= 0 || inset > statusHeight * 2 || capsule.top >= cutout.bottom) return null;
        return new Plan(nativeY - inset, inset);
    }

    private ViewGroup root(ViewGroup container) {
        ViewParent parent = container.getParent();
        return rootType.isInstance(parent) ? (ViewGroup) parent : null;
    }
    private Plan geometry(ViewGroup container, float nativeY) {
        return geometry(container, nativeY, -1);
    }
    Plan instantGeometry(ViewGroup container, float nativeY) { return geometry(container, nativeY, 0); }
    Rect cameraAnchor(ViewGroup container) {
        ViewGroup root = root(container);
        return root == null ? null : new Rect((Rect) Reflect.get(capsuleRect, root));
    }
    private Plan geometry(ViewGroup container, float nativeY, int dividerOverride) {
        if (geometryOverride != null) return geometryOverride.apply(container, nativeY);
        ViewGroup root = root(container);
        if (root == null || container.getDisplay() == null
                || container.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) return null;
        DisplayCutout cutout = container.getDisplay().getCutout();
        var resources = container.getResources();
        int dividerId = resources.getIdentifier("capsule_card_divider_height", "dimen", "com.oplus.systemui.plugins");
        int statusId = resources.getIdentifier("status_bar_height", "dimen", "android");
        if (dividerId == 0 || statusId == 0) return null;
        KeyguardManager keyguard = container.getContext().getSystemService(KeyguardManager.class);
        Rect current = (Rect) Reflect.get(capsuleRect, root);
        if (dividerOverride < 0) testedAnchors.computeIfAbsent(container, unused -> new Rect()).set(current);
        Rect anchor = dividerOverride < 0 && current.isEmpty() ? openAnchors.get(container) : current;
        Plan result = plan(anchor, cutout == null ? null : cutout.getBoundingRectTop(),
                resources.getDisplayMetrics().widthPixels, resources.getDimensionPixelSize(statusId),
                nativeY, dividerOverride < 0 ? resources.getDimensionPixelSize(dividerId) : dividerOverride,
                resources.getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT,
                keyguard != null && !keyguard.isKeyguardLocked());
        if (dividerOverride < 0) {
            if (result != null && !current.isEmpty() && !current.equals(openAnchors.get(container)))
                openAnchors.put(container, new Rect(current));
            else if (result == null) openAnchors.remove(container);
        }
        return result;
    }
    void afterNativeLayout(ViewGroup container, boolean enabled) {
        spacing.afterListLayout(container);
        // The original method has just written a fresh OEM value; never subtract twice.
        float nativeY = container.getTranslationY();
        Plan plan = enabled ? geometry(container, nativeY) : null;
        positions.put(container, new Position(nativeY, plan == null ? nativeY : plan.translationY(),
                plan == null ? 0 : plan.inset(), enabled));
        if (!enabled) openAnchors.remove(container);
        if (plan != null) container.setTranslationY(plan.translationY());
        updateChildren(container, enabled);
        if (!ownershipChecks.containsKey(container)) {
            android.view.ViewTreeObserver.OnPreDrawListener check = () -> {
                try { return reconcileOrder(container); }
                catch (RuntimeException | LinkageError error) {
                    try { restore(); } catch (RuntimeException | LinkageError cleanup) { error.addSuppressed(cleanup); }
                    try { onFailure.accept(error); } catch (RuntimeException | LinkageError ignored) { }
                    return true;
                }
            };
            ownershipChecks.put(container, check);
            container.getViewTreeObserver().addOnPreDrawListener(check);
        }
    }
    private boolean reconcileOrder(ViewGroup container) {
        Position position = positions.get(container);
        if (position == null) return true;
        // A rebind can populate the capsule rect after this container's layout.
        // Re-evaluate once the anchor is available, even when no new measure was requested.
        if (position.enabled() && position.inset() == 0 && !openAnchors.containsKey(container)) {
            ViewGroup root = root(container);
            Rect anchor = root == null ? null : (Rect) Reflect.get(capsuleRect, root);
            if (anchor != null && !anchor.isEmpty() && !anchor.equals(testedAnchors.get(container))) {
                Plan recovered = geometry(container, position.nativeY());
                if (recovered != null) {
                    position = new Position(position.nativeY(), recovered.translationY(), recovered.inset(), true);
                    positions.put(container, position);
                    container.setTranslationY(position.appliedY());
                }
            }
        }
        boolean changed = false;
        for (int i = 0; i < container.getChildCount(); i++) {
            View card = container.getChildAt(i);
            if (!cardType.isInstance(card)) continue;
            View body = (View) Reflect.get(content, card);
            int before = body != null && body.getLayoutParams() instanceof FrameLayout.LayoutParams p ? p.topMargin : 0;
            int inset = itemPosition(container, card) == 0 ? position.inset() : 0;
            adjustContent(card, inset);
            if (inset == 0) {
                morphMasks.remove(card);
                restoreSurface(card);
                if (!resizeMaterialHeights.containsKey(card)) restoreBackgrounds(card);
            }
            else {
                // Child-only invalidations can reuse CardView's display list,
                // bypassing its dispatchDraw. Reconcile before any RenderNode is
                // recorded, including SDK replacement, clipping and shader size.
                boolean pending = card.isLayoutRequested();
                beforeDraw(card, true);
                if (!pending && card.isLayoutRequested()) changed = true;
            }
            if (body != null && body.getLayoutParams() instanceof FrameLayout.LayoutParams p && before != p.topMargin) changed = true;
        }
        // RecyclerView can move an unchanged holder without measuring it. Do not
        // submit the old header on a later item while its new layout is pending.
        return !changed;
    }
    void beforeMeasure(View card, boolean enabled) {
        ViewParent parent = card.getParent();
        ViewGroup container = containerType.isInstance(parent) ? (ViewGroup) parent : null;
        if (container == null) {
            // A scrapped holder can be measured between detach/reattach. Absence of
            // its parent is not a confirmed move away from the first list slot.
            if (!enabled) adjustContent(card, 0);
            return;
        }
        Position position = positions.get(container);
        if (position != null) {
            Plan plan = enabled ? geometry(container, position.nativeY()) : null;
            position = new Position(position.nativeY(), plan == null ? position.nativeY() : plan.translationY(),
                    plan == null ? 0 : plan.inset(), enabled);
            positions.put(container, position);
            if (container.getTranslationY() != position.appliedY()) container.setTranslationY(position.appliedY());
        }
        int index = enabled ? itemPosition(container, card) : -1;
        adjustContent(card, enabled && position != null && index == 0 ? position.inset() : 0);
    }
    int intrinsicHeight(View card, int nativeHeight, boolean enabled) {
        if (!enabled || nativeHeight <= 0) return nativeHeight;
        return Math.addExact(nativeHeight, cameraContentInset(card));
    }
    int cameraContentInset(View card) {
        if (margins.isEmpty() || !cardType.isInstance(card)) return 0;
        View body = (View) Reflect.get(content, card);
        Margin margin = margins.get(body);
        if (body == null || margin == null || !(body.getLayoutParams() instanceof FrameLayout.LayoutParams params)
                || params.topMargin != margin.appliedTop()) return 0;
        return margin.appliedTop() - margin.nativeTop();
    }
    int cameraInsetOutsideMeasure(View measured, View owner) {
        if (cardType.isInstance(owner)) return cameraContentInset(owner);
        if (external.isEmpty()) return 0;
        // InstantContainer may wrap the measured SDK layout in a padded root.
        // If the measured layout itself owns the padding, its native measurement
        // has already included it. Only count padding on an ancestor here.
        for (View node = measured; node != owner && node.getParent() instanceof View parent; node = parent) {
            if (parent == owner) {
                External instant = external.get(node);
                return instant == null || node == measured ? 0 : instant.inset();
            }
        }
        return 0;
    }
    int itemPosition(Object container, View card) {
        int index = (int) Reflect.call(adapterPosition, container, card);
        if (index < 0) index = (int) Reflect.call(layoutPosition, container, card);
        if (index >= 0) { stablePositions.put(card, index); return index; }
        // DiffUtil invalidates adapter positions before the existing holder is laid
        // out or removed. Keep that holder's geometry until a real new slot is known.
        return stablePositions.getOrDefault(card, -1);
    }
    /** All native branches, including interruption scenes, share one camera-top anchor. */
    static Morph morph(Rect mask, Rect camera, float scaleX, float scaleY, float pivotY,
                       float containerY, int cardTop, int width, int height) {
        if (mask == null || mask.isEmpty() || camera == null || camera.isEmpty()
                || !Float.isFinite(scaleX) || !Float.isFinite(scaleY) || scaleX <= .01f || scaleY <= .01f
                || !Float.isFinite(pivotY) || !Float.isFinite(containerY) || width <= 0 || height <= 0) return null;
        int w = Math.min(width, Math.max(mask.width(), (int) Math.ceil(Math.max(camera.width(), camera.height()) / scaleX)));
        int h = Math.min(height, Math.max(mask.height(), (int) Math.ceil(camera.height() / scaleY)));
        int left = Math.max(0, Math.min(width - w, Math.round(mask.exactCenterX() - w / 2f)));
        int top = Math.max(0, Math.min(height - h, Math.round(mask.exactCenterY() - h / 2f)));
        Rect adjusted = new Rect(left, top, left + w, top + h);
        float translation = camera.top - containerY - cardTop - pivotY + (pivotY - top) * scaleY;
        return new Morph(adjusted, translation);
    }
    private Rect cameraFor(View card, boolean enabled) {
        External added = enabled ? external.get(card) : null;
        if (added != null) return new Rect(added.camera());
        if (!enabled || !cardType.isInstance(card) || !containerType.isInstance(card.getParent())) return null;
        ViewGroup container = (ViewGroup) card.getParent(); Position position = positions.get(container);
        if (position == null || position.inset() <= 0 || itemPosition(container, card) != 0) return null;
        Rect current = cameraAnchor(container);
        return current != null && !current.isEmpty() ? current : openAnchors.get(container);
    }
    View cameraAnchoredLeadingCard() {
        for (var entry : positions.entrySet()) {
            ViewGroup list = entry.getKey();
            if (list == null || entry.getValue().inset() <= 0 || !list.isAttachedToWindow()) continue;
            for (int i = 0; i < list.getChildCount(); i++) {
                View card = list.getChildAt(i);
                if (cardType.isInstance(card) && itemPosition(list, card) == 0 && card.getWidth() > 0)
                    return card;
            }
        }
        return null;
    }

    private Morph morphFor(View card, Rect mask, boolean enabled) {
        Rect camera = cameraFor(card, enabled);
        if (camera == null) return null;
        View parent = (View) card.getParent();
        return morph(mask, camera, card.getScaleX(), card.getScaleY(), card.getPivotY(),
                parent.getTranslationY() - parent.getScrollY(), card.getTop(), card.getWidth(), card.getHeight());
    }
    void beforeBlurBounds(View card, Rect mask, boolean enabled) {
        prepareMorphBounds(card, mask, enabled, true);
    }
    private void prepareMorphBounds(View card, Rect mask, boolean enabled, boolean blur) {
        Morph morph = morphFor(card, mask, enabled);
        if (morph == null) { morphMasks.remove(card); return; }
        // Blur and outline are separate native Rects; adapt both at their own entry.
        boolean enlarged = !mask.equals(morph.mask());
        morphMasks.put(card, new Rect(morph.mask()));
        mask.set(morph.mask());
        // The native size fragment keeps blur one local pixel inside its outline.
        // Clamping both independently to the camera size must not erase that guard.
        if (blur && enlarged && card.getScaleX() != 1f && mask.width() > 2 && mask.height() > 2) mask.inset(1, 1);
    }
    void beforeOutline(Object provider, View card, boolean enabled) {
        Rect rect = (Rect) Reflect.get(outlineRect, provider);
        if (rect != null) prepareMorphBounds(card, rect, enabled, false);
    }
    Rect outlineBounds(Object provider) {
        Rect rect = (Rect) Reflect.get(outlineRect, provider);
        return rect == null ? null : new Rect(rect);
    }
    void restoreOutlineBounds(Object provider, Rect original) {
        Rect rect = (Rect) Reflect.get(outlineRect, provider);
        if (rect != null && original != null) rect.set(original);
    }
    private Rect activeMorphMask(View card) {
        Rect mask = morphMasks.get(card);
        if (external.containsKey(card) && (mask == null
                || outline.getDeclaringClass().isInstance(card.getOutlineProvider())
                && outlineBounds(card.getOutlineProvider()) == null)) {
            // An instant card can appear directly, without a preceding capsule
            // morph. Its scale/translation scene writes before SizeFragment, and
            // cleanup replaces the outline with an unbounded provider. Both use
            // the whole card: neither a missing nor a stale clip is the origin.
            return new Rect(0, 0, card.getWidth(), card.getHeight());
        }
        return mask;
    }
    float translation(View card, float nativeY, boolean enabled) {
        if (aligning) return nativeY;
        Morph morph = morphFor(card, activeMorphMask(card), enabled);
        if (morph != null && cardType.isInstance(card) && card.getScaleX() == 1f && card.getScaleY() == 1f
                && outline.getDeclaringClass().isInstance(card.getOutlineProvider())
                && outlineBounds(card.getOutlineProvider()) == null) {
            // COUI RecyclerView overscroll is a parent RenderNode translation,
            // not a changed child top. A reversed dismissal can leave it behind.
            // Compensate that scroll only; preserve real list layout/scrolling.
            return ((View) card.getParent()).getScrollY();
        }
        return morph == null ? nativeY : morph.translationY();
    }
    void align(View card, boolean enabled) {
        float y = translation(card, card.getTranslationY(), enabled);
        if (y != card.getTranslationY()) {
            aligning = true;
            try { card.setTranslationY(y); } finally { aligning = false; }
        }
        updateSurface(card, enabled);
    }
    static float surfaceBlend(Rect mask, Rect camera, float scaleX, float scaleY) {
        if (mask == null || camera == null || camera.isEmpty()) return 1;
        float diameter = Math.max(camera.width(), camera.height());
        float size = Math.max(mask.width() * scaleX, mask.height() * scaleY);
        float fraction = Math.max(0, Math.min(1, (size / diameter - 1)));
        return fraction * fraction * (3 - 2 * fraction);
    }
    private float surfaceBlend(View card, boolean enabled) {
        Rect camera = cameraFor(card, enabled);
        return camera == null ? 1 : surfaceBlend(activeMorphMask(card), camera, card.getScaleX(), card.getScaleY());
    }
    private View blurBackground(View card) {
        if (card instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            if (blurBackgroundType.isInstance(group.getChildAt(i))) return group.getChildAt(i);
        return null;
    }
    void updateHandoffMaterial(View card, double darkness) {
        if (darkness > 0 && headers.containsKey(card)) handoffDarkness.put(card, (float) darkness);
        else handoffDarkness.remove(card);
        float blend = materialBlend(card, surfaceBlend(card, true));
        updateHeader(card, blend);
        updateHandoffBlur(card, blend);
    }
    private float materialBlend(View card, float geometryBlend) {
        return Math.min(geometryBlend, 1f - handoffDarkness.getOrDefault(card, 0f));
    }
    private void updateHandoffBlur(View card, float blend) {
        if (!handoffBlurAvailable) return;
        View background = blurBackground(card);
        if (background == null) return;
        try {
            // The native background blur has its own alpha and radius, driven by
            // CardView.setAlpha. A render-node transition alpha alone misses it.
            Reflect.call(blurAlpha, background,
                    card.getAlpha() * card.getTransitionAlpha() * blend);
            if (blend < 1f) mutedBlur.add(card);
        } catch (RuntimeException | LinkageError unavailable) {
            handoffBlurAvailable = false;
            android.util.Log.w("COSCameraHandoff", "Native card blur opacity unavailable", unavailable);
        }
    }
    void updateSurface(View card, boolean enabled) {
        float blend = surfaceBlend(card, enabled);
        float material = materialBlend(card, blend);
        updateMaterialOutline(card);
        updateHeader(card, material);
        if (blend >= 1) restoreElevation(card);
        else {
            float current = card.getElevation(); Elevation previous = elevations.get(card);
            float nativeValue = previous != null && current == previous.appliedValue() ? previous.nativeValue() : current;
            float value = nativeValue * blend;
            elevations.put(card, new Elevation(nativeValue, value));
            if (current != value) card.setElevation(value);
        }
        if (handoffDarkness.containsKey(card)) { updateHandoffBlur(card, material); return; }
        if (blend >= 1) { restoreBlur(card); return; }
        View background = blurBackground(card);
        if (background != null) {
            mutedBlur.add(card);
            Reflect.call(blurAlpha, background, card.getAlpha() * blend);
        }
    }
    private void updateHeader(View card, float blend) {
        var reference = headers.get(card);
        CameraHeaderSurface header = reference == null ? null : reference.get();
        if (header != null) { sizePaintLayer(header, card); header.update(blend); }
    }
    void drawSurface(View card, android.graphics.Canvas canvas, boolean enabled) {
        float blend = materialBlend(card, surfaceBlend(card, enabled));
        if (blend < 1) canvas.drawColor(android.graphics.Color.argb(Math.round((1 - blend) * 255), 0, 0, 0));
        // At rest the native material owns the entire surface. A permanent
        // black header would split template highlights even below the OEM glow.
    }
    void beforeDraw(View card, boolean enabled) {
        if (!enabled) return;
        reconcileMorph(card);
        // Native page/holder replacement and size animations can reset decoration
        // bounds after the card's onLayout callback has already completed.
        afterLayout(card, true);
        for (var entry : backgrounds.entrySet()) {
            View background = entry.getKey();
            if (background != null && within(background, card)) updateMaterial(background, entry.getValue().appliedBounds());
        }
        if (android.util.Log.isLoggable("COSCameraCard", android.util.Log.DEBUG)) traceFrame(card);
    }
    private void reconcileMorph(View card) {
        var provider = card.getOutlineProvider();
        if (!outline.getDeclaringClass().isInstance(provider) || cameraFor(card, true) == null) return;
        Rect nativeMask = outlineBounds(provider);
        if (nativeMask == null) {
            // OEM cleanup replaces the animated provider with an unbounded one.
            // A cached inset from the last frame is not the next scene's origin.
            if (card.getScaleX() != 1f || card.getScaleY() != 1f) return;
            nativeMask = new Rect(0, 0, card.getWidth(), card.getHeight());
        }
        prepareMorphBounds(card, nativeMask, true, false);
        align(card, true);
    }
    private void traceFrame(View card) {
        StringBuilder trace = new StringBuilder("mask=").append(morphMasks.get(card))
                .append(" camera=").append(cameraFor(card, true));
        if (card.getParent() instanceof ViewGroup container) trace.append(" position=").append(positions.get(container));
        android.view.ViewOutlineProvider provider = card.getOutlineProvider();
        if (outline.getDeclaringClass().isInstance(provider)) trace.append(" outline=").append(Reflect.get(outlineRect, provider));
        traceNode(card, trace);
        if (card.getParent() instanceof View parent) traceNode(parent, trace);
        View background = blurBackground(card);
        if (background != null) traceNode(background, trace);
        View body = (View) Reflect.get(content, card);
        if (body != null) {
            traceNode(body, trace);
            if (body instanceof ViewGroup group) for (int i = 0; i < Math.min(group.getChildCount(), 4); i++)
                traceNode(group.getChildAt(i), trace);
        }
        for (View view : backgrounds.keySet()) if (view != null && within(view, card)) traceNode(view, trace);
        String value = trace.toString();
        if (!value.equals(frameTraces.put(card, value))) android.util.Log.i("COSCameraFrame", value);
    }
    private static void traceNode(View view, StringBuilder trace) {
        android.graphics.Matrix matrix = new android.graphics.Matrix(); view.transformMatrixToGlobal(matrix);
        float[] origin = {0,0}; matrix.mapPoints(origin);
        trace.append(" | ").append(view.getClass().getSimpleName()).append('#').append(System.identityHashCode(view))
                .append(' ').append(view.getLeft()).append(',').append(view.getTop()).append('-').append(view.getRight()).append(',').append(view.getBottom())
                .append(" screen=").append(origin[0]).append(',').append(origin[1])
                .append(" s=").append(view.getScaleX()).append(',').append(view.getScaleY())
                .append(" t=").append(view.getTranslationX()).append(',').append(view.getTranslationY())
                .append(" scroll=").append(view.getScrollX()).append(',').append(view.getScrollY())
                .append(" a=").append(view.getAlpha()).append(" clip=").append(view.getClipToOutline()).append('/').append(view.getClipBounds());
    }
    private void updateMaterial(View background, Rect bounds) {
        materials.resize(background.getBackground(), bounds.width(), bounds.height());
        materials.resize(background.getForeground(), bounds.width(), bounds.height());
    }
    private void restoreSurface(View card) {
        handoffDarkness.remove(card);
        restoreElevation(card);
        restoreBlur(card);
    }
    private void restoreElevation(View card) {
        Elevation elevation = elevations.remove(card);
        if (elevation != null && card.getElevation() == elevation.appliedValue()) card.setElevation(elevation.nativeValue());
    }
    private void restoreBlur(View card) {
        if (mutedBlur.remove(card)) {
            View background = blurBackground(card);
            if (background != null) Reflect.call(blurAlpha, background, card.getAlpha());
        }
    }
    private void restoreSurfaces(View ancestor) {
        var cards = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<View, Boolean>());
        cards.addAll(elevations.keySet()); cards.addAll(mutedBlur); cards.addAll(handoffDarkness.keySet());
        for (View card : cards) if (card != null && (ancestor == null || within(card, ancestor))) restoreSurface(card);
    }
    private void updateChildren(ViewGroup container, boolean enabled) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View card = container.getChildAt(i);
            if (cardType.isInstance(card)) beforeMeasure(card, enabled);
        }
    }
    private void adjustContent(View card, int inset) {
        View child = (View) Reflect.get(content, card);
        if (child == null || !(child.getLayoutParams() instanceof FrameLayout.LayoutParams params)) return;
        if (inset == 0) {
            var expanded = NotificationPagerMount.Expanded.find(card, child);
            if (expanded != null) {
                expanded.keepCameraGap(0, null);
                expanded.restoreMaterial();
            }
        }
        Margin previous = margins.get(child);
        int nativeTop = previous != null && params.topMargin == previous.appliedTop()
                ? previous.nativeTop() : params.topMargin;
        int top = nativeTop + inset;
        if (params.topMargin != top) {
            params.topMargin = top;
            child.setLayoutParams(params);
        }
        if (inset == 0) margins.remove(child);
        else margins.put(child, new Margin(nativeTop, top));
    }
    void measureSpacing(View card) {
        if (spacing.hasPadding() && containerType.isInstance(card.getParent()))
            spacing.template((View) Reflect.get(content, card));
    }
    void afterLayout(View card, boolean enabled) {
        ViewParent parent = card.getParent();
        if (enabled && !containerType.isInstance(parent) && stablePositions.containsKey(card)) return;
        Position position = parent instanceof ViewGroup group ? positions.get(group) : null;
        int inset = enabled && position != null && itemPosition(parent, card) == 0
                ? position.inset() : 0;
        View child = (View) Reflect.get(content, card);
        if (inset <= 0) {
            if (!resizeMaterialHeights.containsKey(card)) restoreBackgrounds(card);
            removeHeader(card);
            return;
        }
        reconcileBodyFrame(card, child);
        var expanded = NotificationPagerMount.Expanded.find(card, child);
        if (expanded != null) expanded.keepCameraGap(inset, activeMorphMask(card));
        ArrayList<View> layers = new ArrayList<>();
        findDecorativeBackgrounds(child, child, layers);
        for (View background : layers) {
            extendBackground(card, background, inset);
            decorateLayer(background, card, 0, true);
        }
        extendContainerDecorations(child, child, card, inset);
        syncMaterials((ViewGroup) card, child);
        syncForeground(card);
        ensureHeader((ViewGroup) card);
    }
    private void reconcileBodyFrame(View card, View child) {
        Margin margin = margins.get(child);
        if (margin == null || child.getParent() != card || !child.isLaidOut()
                || !(child.getLayoutParams() instanceof FrameLayout.LayoutParams params)
                || params.topMargin != margin.appliedTop()) return;
        int gravity = params.gravity < 0 ? android.view.Gravity.TOP : params.gravity & android.view.Gravity.VERTICAL_GRAVITY_MASK;
        if (gravity != android.view.Gravity.TOP && gravity != 0) return;
        // The SDK can lay the same view out at its unpadded origin after the
        // parent layout. Restore only our inset, preserving translation and size.
        if (child.getTop() == card.getPaddingTop() + margin.nativeTop())
            child.offsetTopAndBottom(margin.appliedTop() - margin.nativeTop());
    }
    boolean handles(View card) {
        if (cardType.isInstance(card)) return true;
        return !external.isEmpty() && card.getParent() != null
                && card.getParent().getClass() == externalParentType && external.containsKey(card);
    }
    void prepareInstant(FrameLayout card, int inset, Rect camera) {
        if (card.getParent() == null) return;
        externalParentType = card.getParent().getClass();
        external.put(card, new External(inset, new Rect(camera)));
        // The OEM root blur already spans the padded root. Extend only known
        // decoration inside its content; text and button hit targets stay native.
        ArrayList<View> layers = new ArrayList<>();
        for (int i = 0; i < card.getChildCount(); i++) {
            View body = card.getChildAt(i);
            if (body instanceof CameraHeaderSurface) continue;
            findDecorativeBackgrounds(body, body, layers);
            extendContainerDecorations(body, body, card, inset);
        }
        for (View background : layers) { extendBackground(card, background, inset); decorateLayer(background, card, 0, true); }
        syncMaterials(card, null);
        syncForeground(card);
        ensureHeader(card);
    }
    private void syncForeground(View card) {
        var reference = foregrounds.get(card);
        CameraCardForeground previous = reference == null ? null : reference.get();
        var current = card.getForeground();
        if (previous != null && current == previous) { previous.bind(); return; }
        if (previous != null) previous.release();
        foregrounds.remove(card);
        // Only the exact black cover constructed by the OEM scene builders.
        // Gradients, ripple/spotlight effects and SDK custom foregrounds remain.
        if (current == null || current.getClass() != android.graphics.drawable.ColorDrawable.class
                || (((android.graphics.drawable.ColorDrawable) current).getColor() & 0x00ffffff) != 0) return;
        var proxy = new CameraCardForeground(current);
        card.setForeground(proxy); proxy.bind();
        foregrounds.put(card, new java.lang.ref.WeakReference<>(proxy));
    }
    private void syncMaterials(ViewGroup card, View body) {
        var paints = new ArrayList<CameraMaterialSurface.Paint>();
        var expanded = body == null ? null : NotificationPagerMount.Expanded.find(card, body);
        boolean paged = expanded != null && expanded.showing() && cameraContentInset(card) > 0;
        for (int i = 0; i < card.getChildCount(); i++) {
            View child = card.getChildAt(i);
            if (!paged || !expanded.owns(child)) collectMaterials(child, body, paints, paged && child == body);
        }
        if (paged && !paints.isEmpty()) expanded.useSharedMaterial(pageBackgroundType, sharedStrokeHosts);
        else if (expanded != null) expanded.restoreMaterial();
        var reference = materialSurfaces.get(card);
        CameraMaterialSurface surface = reference == null ? null : reference.get();
        if (paints.isEmpty()) { removeMaterialSurface(card); return; }
        if (surface == null) {
            surface = new CameraMaterialSurface(card.getContext(), card);
            materialSurfaces.put(card, new java.lang.ref.WeakReference<>(surface));
        }
        // Native blur stays underneath; SDK content and the card's own spotlight
        // stay above. Zero layout size keeps instant WRAP_CONTENT measurement native.
        int index = body == null ? 0 : card.indexOfChild(body);
        if (surface.getParent() == null) card.addView(surface, Math.max(0, index), new FrameLayout.LayoutParams(0, 0));
        surface.update(paints);
        updateMaterialOutline(card);
    }

    boolean sharedTemplateTransition(View card) {
        return pageBackgroundType != null && Reflect.get(content, card) instanceof ViewGroup body
                && body.getChildCount() > 1;
    }

    void resizeSharedMaterials(ViewGroup card, int height) {
        if (!(Reflect.get(content, card) instanceof ViewGroup body)) return;
        resizeMaterialHeights.put(card, height);
        collectResizingMaterials(body, card);
        syncMaterials(card, body);
    }

    private void collectResizingMaterials(View view, ViewGroup card) {
        if (pageBackgroundType.isInstance(view) || mediaBackgroundType != null && mediaBackgroundType.isInstance(view)) {
            decorateLayer(view, card, 0, true);
        } else if (sharedStrokeHosts.contains(view)) {
            decorateLayer(view, card, 0, false);
        }
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectResizingMaterials(group.getChildAt(i), card);
    }

    void finishSharedMaterialResize(View card) {
        if (resizeMaterialHeights.remove(card) == null) return;
        restoreBackgrounds(card);
        if (cameraContentInset(card) > 0) afterLayout(card, true);
    }

    private void updateMaterialOutline(View card) {
        var reference = materialSurfaces.get(card);
        CameraMaterialSurface surface = reference == null ? null : reference.get();
        if (surface == null) return;
        sizePaintLayer(surface, card);
        // Native scale/size fragments can reuse the parent's recorded display
        // list. Its material child has an independent RenderNode outline: keep
        // that clip in the same frame, rather than waiting for dispatchDraw at
        // the end of the scene to reveal the full contour.
        Rect mask = activeMorphMask(card);
        // Instant cards need their contour at the morph edge for the first appear.
        // For regular cards the animated clip must cut away the full card's contour.
        Integer resized = resizeMaterialHeights.get(card);
        Rect material = resized != null ? new Rect(0, 0, card.getWidth(), resized) : mask != null && external.containsKey(card)
                ? mask : new Rect(0, 0, card.getWidth(), card.getHeight());
        surface.updateOutline(new MaterialOutline(card.getOutlineProvider(), mask == null ? null : new Rect(mask),
                card.getWidth(), card.getHeight()), material);
    }
    private void collectMaterials(View view, View body, List<CameraMaterialSurface.Paint> paints, boolean retainBody) {
        if (view instanceof CameraMaterialSurface || view instanceof CameraHeaderSurface
                || !retainBody && view.getVisibility() != View.VISIBLE) return;
        Decorations pair = decorations.get(view);
        // The body's blur/alpha animates the controls, not the independently sized
        // card material. Preserve a decorative layer's own SDK crossfade alpha.
        float alpha = view == body ? 1f : Math.max(0f, Math.min(1f, view.getAlpha()));
        if (pair != null && pair.background() != null) paints.add(new CameraMaterialSurface.Paint(pair.background(), alpha));
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            collectMaterials(group.getChildAt(i), body, paints, false);
        // The shared page's fallback stroke is a separate foreground on the content
        // root. Its original bounds start below the camera inset, just like the body.
        // Other content-bearing foregrounds can be spotlights and stay in place.
        if (pair != null && pair.foreground() != null && (backgrounds.containsKey(view)
                || sharedStrokeHosts.contains(view) && pair.foreground().nativeDrawable instanceof GradientDrawable))
            paints.add(new CameraMaterialSurface.Paint(pair.foreground(), alpha));
    }

    void registerSharedStroke(View view) { sharedStrokeHosts.add(view); }
    boolean isSharedStrokeHost(View view) { return sharedStrokeHosts.contains(view); }

    void exposeSharedStroke(View view) {
        // The native color updater checks instanceof GradientDrawable and then sets
        // the stroke color. Let it update the original before the next pre-draw.
        Decorations pair = decorations.get(view);
        CardHeaderDrawable stroke = pair == null ? null : pair.foreground();
        if (stroke == null || view.getForeground() != stroke
                || !(stroke.nativeDrawable instanceof GradientDrawable gradient)) return;
        stroke.release();
        if (pair.background() == null) decorations.remove(view);
        else decorations.put(view, new Decorations(pair.background(), null));
        view.setForeground(gradient);
    }
    private void removeMaterialSurface(View card) {
        var reference = materialSurfaces.remove(card);
        CameraMaterialSurface surface = reference == null ? null : reference.get();
        if (surface != null) {
            surface.release();
            if (surface.getParent() instanceof ViewGroup parent) parent.removeView(surface);
        }
    }
    void releaseInstant(View card) {
        external.remove(card); morphMasks.remove(card); restoreSurface(card); restoreBackgrounds(card);
    }
    Rect instantTouchBounds(View card) {
        if (!external.containsKey(card) || card.getWidth() <= 0 || card.getHeight() <= 0) return null;
        Rect mask = activeMorphMask(card);
        var bounds = new android.graphics.RectF(mask == null ? new Rect(0, 0, card.getWidth(), card.getHeight()) : mask);
        var matrix = new android.graphics.Matrix();
        card.transformMatrixToGlobal(matrix); matrix.mapRect(bounds);
        int[] window = new int[2]; card.getRootView().getLocationOnScreen(window);
        bounds.offset(-window[0], -window[1]);
        if (!Float.isFinite(bounds.left) || !Float.isFinite(bounds.top)
                || !Float.isFinite(bounds.right) || !Float.isFinite(bounds.bottom)) return null;
        Rect result = new Rect(); bounds.roundOut(result);
        View root = card.getRootView();
        return result.isEmpty() || !result.intersect(0, 0, root.getWidth(), root.getHeight()) ? null : result;
    }
    private void ensureHeader(ViewGroup card) {
        var reference = headers.get(card);
        CameraHeaderSurface header = reference == null ? null : reference.get();
        if (header == null) {
            var owner = new java.lang.ref.WeakReference<View>(card);
            header = new CameraHeaderSurface(card.getContext(), canvas -> {
                View view = owner.get();
                if (view != null) drawSurface(view, canvas, true);
            });
            headers.put(card, new java.lang.ref.WeakReference<>(header));
        }
        // Ordinary CardView measures its body explicitly, but instant templates
        // use FrameLayout's WRAP_CONTENT measurement. A MATCH_PARENT default View
        // consumes the full AT_MOST screen height and stretches those cards.
        // Keep this paint-only child out of measurement; size it from the owner
        // immediately before drawing instead.
        if (header.getParent() == null) card.addView(header, new FrameLayout.LayoutParams(0, 0));
        if (header.getParent() != card) return;
        if (card.indexOfChild(header) != card.getChildCount() - 1) header.bringToFront();
        sizePaintLayer(header, card);
        header.update(materialBlend(card, surfaceBlend(card, true)));
    }
    private static void sizePaintLayer(View layer, View card) {
        if (layer.getWidth() != card.getWidth() || layer.getHeight() != card.getHeight())
            layer.measure(View.MeasureSpec.makeMeasureSpec(card.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(card.getHeight(), View.MeasureSpec.EXACTLY));
        // A layout-only pass can apply the SDK root's content padding without
        // changing our prepared size. These paint planes belong at the card's
        // origin, including while its recorded display list is being reused.
        if (layer.getLeft() != 0 || layer.getTop() != 0
                || layer.getRight() != card.getWidth() || layer.getBottom() != card.getHeight())
            layer.layout(0, 0, card.getWidth(), card.getHeight());
    }
    private void removeHeader(View card) {
        var reference = headers.remove(card);
        CameraHeaderSurface header = reference == null ? null : reference.get();
        if (header != null && header.getParent() instanceof ViewGroup parent) parent.removeView(header);
    }
    private void extendContainerDecorations(View view, View body, View card, int inset) {
        if (view == null) return;
        boolean container = view instanceof FrameLayout group && view.getClass() == FrameLayout.class
                && group.getChildCount() > 0 && fullPageBounds(view, body)
                && !view.isClickable() && !view.isLongClickable() && !view.isFocusable();
        if (container || sharedStrokeHosts.contains(view) && fullPageBounds(view, body))
            decorateLayer(view, card, inset, container);
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            extendContainerDecorations(group.getChildAt(i), body, card, inset);
    }
    private void decorateLayer(View view, View card, int inset, boolean includeBackground) {
        Decorations previous = decorations.get(view);
        var background = view.getBackground();
        var foreground = view.getForeground();
        if (!includeBackground && foreground instanceof CardHeaderDrawable wrapper
                && !(wrapper.nativeDrawable instanceof GradientDrawable)) return;
        if (!includeBackground && !(foreground instanceof GradientDrawable || foreground instanceof CardHeaderDrawable))
            foreground = null;
        CardHeaderDrawable bg = includeBackground ? decorate(background, previous == null ? null : previous.background(), inset)
                : previous == null ? null : previous.background();
        CardHeaderDrawable fg = decorate(foreground, previous == null ? null : previous.foreground(), inset);
        if (bg != null || fg != null) {
            decorations.put(view, new Decorations(bg, fg));
            if (bg != null && view.getBackground() != bg) view.setBackground(bg);
            if (fg != null && view.getForeground() != fg) view.setForeground(fg);
            // View's setters clear the old drawable callback after wrapper creation.
            if (bg != null) bg.bind();
            if (fg != null) fg.bind();
            unclip(view, card);
        } else decorations.remove(view);
    }
    private CardHeaderDrawable decorate(android.graphics.drawable.Drawable current, CardHeaderDrawable previous, int inset) {
        if (current == previous && previous != null) { previous.inset(inset); return previous; }
        if (previous != null) previous.release();
        return current == null ? null : new CardHeaderDrawable(current, inset, materials);
    }
    private boolean fullPageBounds(View view, View body) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0) return false;
        for (View current = view; current != body;) {
            if (current.getLeft() != 0 || current.getTop() != 0 || current.getWidth() != body.getWidth()
                    || current.getHeight() != body.getHeight() || !(current.getParent() instanceof View ancestor)) return false;
            current = ancestor;
        }
        return true;
    }
    private void unclip(View view, View card) {
        for (View current = view; current != null; current = current.getParent() instanceof View parent ? parent : null) {
            if (current == null) break;
            if (current instanceof ViewGroup group) {
                clips.putIfAbsent(group, new Clip(group.getClipChildren(), group.getClipToPadding(), group.getClipToOutline(), current != card));
                if (group.getClipChildren()) group.setClipChildren(false);
                if (group.getClipToPadding()) group.setClipToPadding(false);
                if (current != card && group.getClipToOutline()) group.setClipToOutline(false);
            }
            if (current == card) break;
        }
    }
    private void extendBackground(View card, View background, int inset) {
        // Extend only the native decorative layer, never its text or touch targets.
        Rect bounds = new Rect(background.getLeft(), background.getTop(), background.getRight(), background.getBottom());
        Backdrop previous = backgrounds.get(background);
        View parent = background.getParent() instanceof View view ? view : null;
        boolean fillsParent = previous != null ? previous.fillsParent()
                : parent != null && bounds.left == 0 && bounds.top == 0
                && bounds.width() == parent.getWidth() && bounds.height() == parent.getHeight();
        if (fillsParent && parent != null && parent.getWidth() > 0 && parent.getHeight() > 0)
            bounds = new Rect(0, 0, parent.getWidth(), parent.getHeight());
        else if (previous != null && bounds.equals(previous.appliedBounds())) bounds = previous.nativeBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) return;
        backgrounds.put(background, new Backdrop(new Rect(bounds),
                new Rect(bounds.left, bounds.top - inset, bounds.right, bounds.bottom), fillsParent));
        unclip(background, card);
        int height = bounds.height() + inset;
        if (background.getMeasuredWidth() != bounds.width() || background.getMeasuredHeight() != height)
            background.measure(View.MeasureSpec.makeMeasureSpec(bounds.width(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        // SDK LayoutTransition animates top/bottom during a content update. Its
        // negative intermediate top is not a new native baseline. Use the same
        // frame setter as the OEM blur layer: do not start another layout tween
        // merely by extending an empty decorative view into the camera header.
        Reflect.call(setFrame, background, bounds.left, bounds.top - inset, bounds.right, bounds.bottom);
        updateMaterial(background, backgrounds.get(background).appliedBounds());
    }
    private void findDecorativeBackgrounds(View view, View body, List<View> result) {
        if (view == null) return;
        if (mediaBackgroundType != null && mediaBackgroundType.isInstance(view)
                || isFullPageDecoration(view, body)) { result.add(view); return; }
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            findDecorativeBackgrounds(group.getChildAt(i), body, result);
    }
    private boolean isFullPageDecoration(View view, View body) {
        // A shared renderer can change its class names independently of SystemUI.
        // Only empty layout layers are generic candidates: never text, images,
        // custom-drawn content or interactive children that happen to fill a page.
        if (view == body || !(view instanceof FrameLayout group)
                || view.getClass() != FrameLayout.class && (pageBackgroundType == null || !pageBackgroundType.isInstance(view))
                || group.getChildCount() != 0
                || view.isClickable() || view.isLongClickable() || view.isFocusable()
                || view.hasOnClickListeners() || view.hasFocusable()
                || view.getBackground() == null && view.getForeground() == null) return false;
        Rect bounds = new Rect(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
        Backdrop previous = backgrounds.get(view);
        if (previous != null && previous.fillsParent() && view.getParent() instanceof View parent)
            bounds = new Rect(0, 0, parent.getWidth(), parent.getHeight());
        else if (previous != null && bounds.equals(previous.appliedBounds())) bounds = previous.nativeBounds();
        if (!(view.getParent() instanceof View parent) || bounds.left != 0 || bounds.top != 0
                || bounds.width() <= 0 || bounds.height() <= 0
                || bounds.width() != parent.getWidth() || bounds.height() != parent.getHeight()) return false;
        for (View current = parent; current != body;) {
            if (current.getLeft() != 0 || current.getTop() != 0 || current.getWidth() != body.getWidth()
                    || current.getHeight() != body.getHeight()
                    || !(current.getParent() instanceof View ancestor)) return false;
            current = ancestor;
        }
        return true;
    }
    private View findMediaBackground(View view) {
        if (view == null || mediaBackgroundType == null) return null;
        if (mediaBackgroundType.isInstance(view)) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = findMediaBackground(group.getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
    private static boolean within(View view, View ancestor) {
        for (View current = view; current != null; current = current.getParent() instanceof View p ? p : null)
            if (current == ancestor) return true;
        return false;
    }
    private void restoreBackgrounds(View card) {
        for (View owner : new ArrayList<>(materialSurfaces.keySet()))
            if (owner != null && (card == null || within(owner, card))) removeMaterialSurface(owner);
        for (View owner : new ArrayList<>(foregrounds.keySet())) {
            if (owner == null || card != null && !within(owner, card)) continue;
            var reference = foregrounds.remove(owner);
            CameraCardForeground proxy = reference == null ? null : reference.get();
            if (proxy != null) {
                proxy.release();
                if (owner.getForeground() == proxy) owner.setForeground(proxy.getDrawable());
            }
        }
        for (View owner : new ArrayList<>(headers.keySet()))
            if (owner != null && (card == null || within(owner, card))) removeHeader(owner);
        for (var entry : new ArrayList<>(decorations.entrySet())) {
            View view = entry.getKey(); Decorations pair = entry.getValue();
            if (view == null || card != null && !within(view, card)) continue;
            if (pair.background() != null) {
                pair.background().release();
                if (view.getBackground() == pair.background()) view.setBackground(pair.background().nativeDrawable);
            }
            if (pair.foreground() != null) {
                pair.foreground().release();
                if (view.getForeground() == pair.foreground()) view.setForeground(pair.foreground().nativeDrawable);
            }
            decorations.remove(view);
        }
        for (var entry : new ArrayList<>(backgrounds.entrySet())) {
            View background = entry.getKey(); Backdrop backdrop = entry.getValue();
            if (background == null || card != null && !within(background, card)) continue;
            materials.restore(background.getBackground());materials.restore(background.getForeground());
            Rect current = new Rect(background.getLeft(), background.getTop(), background.getRight(), background.getBottom());
            Rect bounds = backdrop.nativeBounds();
            if (current.equals(backdrop.appliedBounds())) {
                background.measure(View.MeasureSpec.makeMeasureSpec(bounds.width(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(bounds.height(), View.MeasureSpec.EXACTLY));
                background.layout(bounds.left, bounds.top, bounds.right, bounds.bottom);
            }
            backgrounds.remove(background);
        }
        for (var entry : new ArrayList<>(clips.entrySet())) {
            ViewGroup group = entry.getKey(); Clip clip = entry.getValue();
            if (group == null || card != null && !within(group, card)) continue;
            if (!group.getClipChildren()) group.setClipChildren(clip.children());
            if (!group.getClipToPadding()) group.setClipToPadding(clip.padding());
            if (clip.ownsOutline() && !group.getClipToOutline()) group.setClipToOutline(clip.outline());
            clips.remove(group);
        }
    }
    void refresh(boolean enabled) {
        for (ViewGroup container : new ArrayList<>(positions.keySet())) {
            if (container == null) continue;
            // Re-enter the OEM updater; its hook will obtain a fresh native baseline.
            Reflect.call(layout, container);
            container.requestLayout();
        }
        if (!enabled) { restoreSurfaces(null); restoreBackgrounds(null); restoreMargins(); }
    }
    void refreshContentSpacing() {
        if (!spacing.hasPadding()) return;
        for (ViewGroup container : new ArrayList<>(positions.keySet())) {
            if (container == null) continue;
            for (int i = 0; i < container.getChildCount(); i++) {
                View row = container.getChildAt(i);
                if (cardType.isInstance(row)) measureSpacing(row);
            }
        }
    }
    void detached(ViewGroup container) {
        var check = ownershipChecks.remove(container);
        if (check != null && container.getViewTreeObserver().isAlive()) container.getViewTreeObserver().removeOnPreDrawListener(check);
        testedAnchors.remove(container);
        openAnchors.remove(container);
        Position previous = positions.remove(container);
        if (previous != null && container.getTranslationY() == previous.appliedY())
            container.setTranslationY(previous.nativeY());
        updateChildren(container, false);
        restoreSurfaces(container);
        for (int i = 0; i < container.getChildCount(); i++) {
            stablePositions.remove(container.getChildAt(i)); morphMasks.remove(container.getChildAt(i));
        }
        restoreBackgrounds(container);
    }
    void restore() {
        for (ViewGroup container : new ArrayList<>(positions.keySet())) if (container != null) detached(container);
        restoreMargins();
        restoreBackgrounds(null);
        materials.restore();
        stablePositions.clear();
        morphMasks.clear();
        frameTraces.clear();
        external.clear();
        resizeMaterialHeights.clear();
        restoreSurfaces(null);
    }
    String describe(Object owner) {
        if (owner instanceof ViewGroup group && group.getClass() == externalParentType) {
            StringBuilder result = new StringBuilder("instant");
            describeTree(group, result, 0, new int[]{60});
            return result.toString();
        }
        View card = cardType.isInstance(owner) ? (View) owner : null;
        ViewGroup container = containerType.isInstance(owner) ? (ViewGroup) owner
                : card != null && containerType.isInstance(card.getParent()) ? (ViewGroup) card.getParent() : null;
        if (container == null) return "detached";
        Position position = positions.get(container);
        ViewGroup root = root(container);
        StringBuilder result = new StringBuilder("listY=").append(container.getTranslationY())
                .append(" stored=").append(position).append(" layoutPending=").append(container.isLayoutRequested())
                .append(" anchor=").append(root == null ? null : Reflect.get(capsuleRect, root));
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i); if (!cardType.isInstance(child)) continue;
            View body = (View) Reflect.get(content, child);
            result.append(" card[").append(i).append("] pos=").append(Reflect.call(adapterPosition, container, child))
                    .append('/').append(Reflect.call(layoutPosition, container, child))
                    .append(" top=").append(child.getTop()).append(" h=").append(child.getHeight())
                    .append('/').append(child.getMeasuredHeight()).append(" ty=").append(child.getTranslationY())
                    .append(" scale=").append(child.getScaleY())
                    .append(" margin=").append(body != null && body.getLayoutParams() instanceof FrameLayout.LayoutParams p ? p.topMargin : -1);
            describeTree(body, result, 0, new int[]{60});
        }
        return result.toString();
    }
    String describeInstantFrame(View view) {
        var reference = materialSurfaces.get(view);
        var surface = reference == null ? null : reference.get();
        return "size=" + view.getWidth() + "x" + view.getHeight() + " scale=" + view.getScaleY()
                + " alpha=" + view.getAlpha() + " mask=" + activeMorphMask(view)
                + " material=" + (surface == null ? "null" : surface.describe());
    }
    private static void describeTree(View view, StringBuilder result, int depth, int[] remaining) {
        if (view == null || depth > 6 || remaining[0]-- <= 0) return;
        result.append(" {d=").append(depth).append(' ').append(view.getClass().getName())
                .append(' ').append(view.getLeft()).append(',').append(view.getTop()).append('-')
                .append(view.getRight()).append(',').append(view.getBottom()).append(" pad=").append(view.getPaddingTop())
                .append(" bg=").append(view.getBackground() == null ? "null" : view.getBackground().getClass().getName())
                .append(" fg=").append(view.getForeground() == null ? "null" : view.getForeground().getClass().getName()).append('}');
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            describeTree(group.getChildAt(i), result, depth + 1, remaining);
    }
    private void restoreMargins() {
        for (var entry : new ArrayList<>(margins.entrySet())) {
            View child = entry.getKey(); Margin margin = entry.getValue();
            if (child != null && child.getLayoutParams() instanceof FrameLayout.LayoutParams params
                    && params.topMargin == margin.appliedTop()) {
                params.topMargin = margin.nativeTop(); child.setLayoutParams(params);
            }
        }
        margins.clear();
    }
}
