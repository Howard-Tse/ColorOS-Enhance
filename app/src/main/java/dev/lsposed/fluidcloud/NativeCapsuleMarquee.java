package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;

import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.method.SingleLineTransformationMethod;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/** Scrolls stock single-line labels in the text area or across a compatible capsule. */
final class NativeCapsuleMarquee {
    private static final String CAPSULE = NativeCapsuleAppearance.VIEWS + "CapsuleView";
    private static final String TAG = "COSCapsuleMarquee";
    private static final int MAX_TEXT_LENGTH = 5120;
    private static final long ICON_REBIND_MS = 600;
    private static final float MIN_FADE_OVERFLOW = 0.5f;
    private static final ThreadLocal<View> presentation = new ThreadLocal<>();

    // A provider that draws glyphs itself may supply a different string or paint to
    // Canvas. Only replace the standard TextView draw of plugin text components.
    static final ClassValue<Boolean> standardDraw = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if (type != TextView.class && !type.getName().startsWith("com.oplus.systemui.plugins.")
                    && !type.getName().equals("androidx.appcompat.widget.AppCompatTextView")) return false;
            for (Class<?> current = type; current != TextView.class; current = current.getSuperclass()) {
                try {
                    current.getDeclaredMethod("onDraw", Canvas.class);
                    return false;
                } catch (NoSuchMethodException ignored) { }
            }
            return true;
        }
    };

    private final HookEntry module;
    private final Handler handler;
    private final CapsuleMarqueeCutout cutout = new CapsuleMarqueeCutout();
    private final CapsuleMarqueeTransition transition = new CapsuleMarqueeTransition();
    private Function<View, String> floatingReturn;
    private final Runnable endFloatingReturn = this::cancelFloatingReturn;
    private ViewGroup outgoing;
    private RenderNode outgoingStrip;
    private final WeakHashMap<TextView, Line> lines = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Line> fullWidthLines = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Line> measuredLines = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Strip> ongoingStrips = new WeakHashMap<>();
    private final Set<ViewGroup> fullWidthCandidates = Collections.newSetFromMap(new WeakHashMap<>());
    private final WeakHashMap<ViewGroup, String> lastDecisions = new WeakHashMap<>();
    private CapsuleMarqueeOptions options = CapsuleMarqueeOptions.DEFAULTS;
    private final CapsuleMarqueeRedraw redraw = new CapsuleMarqueeRedraw();
    private XposedInterface.HookHandle drawing, effects;

    private record Strip(String key, WeakReference<View> payload, WeakReference<TextView> label,
                         CapsuleMarqueeIcon.Saved icon, Line line) { }

    NativeCapsuleMarquee(HookEntry module, Handler handler) {
        this.module = module;
        this.handler = handler;
    }

    boolean configure(CapsuleMarqueeOptions next) {
        if (options.equals(next)) return false;
        options = next;
        if (!next.enabled()) {
            stopHooks();
            clear();
            return true;
        }
        installHooks();
        clear();
        if (drawing != null && options.fullWidth()) installEffects();
        else stopEffects();
        return true;
    }

    private void installEffects() {
        if (effects != null) return;
        try {
            var setter = Reflect.method(View.class, "setRenderEffect", void.class, RenderEffect.class);
            effects = module.hook(setter).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        View payload = (View) chain.getThisObject();
                        if (Looper.myLooper() == handler.getLooper() && payload.getParent() instanceof ViewGroup capsule
                                && CAPSULE.equals(capsule.getClass().getName())) {
                            transition.effect(payload, (RenderEffect) chain.getArg(0));
                            if (fullWidthCandidates.contains(capsule)) {
                                capsule.invalidate();
                                invalidateOutput(fullWidthLines.get(capsule));
                            }
                        }
                        return result;
                    });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.error("Capsule content effect unavailable", unavailable);
        }
    }

    private void stopEffects() {
        if (effects != null) { effects.unhook(); effects = null; }
        transition.clear();
        releaseStrip(outgoing);
    }

    private void installHooks() {
        if (drawing != null) return;
        try {
            var drawChild = Reflect.method(ViewGroup.class, "drawChild", boolean.class, Canvas.class, View.class, long.class);
            drawing = module.hook(drawChild).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (Looper.myLooper() != handler.getLooper()) return chain.proceed();
                        ViewGroup parent = (ViewGroup) chain.getThisObject();
                        View child = (View) chain.getArg(1);
                        if (options.fullWidth() && CAPSULE.equals(parent.getClass().getName())) {
                            View payload = CapsuleMarqueeContent.visiblePayload(parent);
                            if (payload == null) {
                                candidate(parent);
                                leaveFullWidth(parent, "no single visible payload");
                                return chain.proceed();
                            }
                            if (payload != child) return chain.proceed();
                            var content = fullWidthContent(parent, payload, true);
                            if (content == null) return chain.proceed();
                            content.accept((Canvas) chain.getArg(0));
                            return false;
                        }
                        return child instanceof TextView text && draw(parent, text, (Canvas) chain.getArg(0))
                                ? false : chain.proceed();
                    });
            module.info("Capsule marquee drawing hooks installed");
            DiagnosticReporter.report(DiagnosticPoint.CAPSULE_MARQUEE, DiagnosticPoint.State.INSTALLED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            stopHooks();
            DiagnosticReporter.report(DiagnosticPoint.CAPSULE_MARQUEE, DiagnosticPoint.State.UNSUPPORTED);
            module.error("Capsule marquee unavailable", unavailable);
        }
    }

    private void stopHooks() {
        stopEffects();
        if (drawing != null) { drawing.unhook(); drawing = null; }
    }

    void refresh(View root) {
        if (CAPSULE.equals(root.getClass().getName())) {
            if (canFit(root)) root.requestLayout();
            root.invalidate();
            invalidateOutput(fullWidthLines.get(root));
        }
        if (root instanceof TextView text && (standardDraw.get(text.getClass())
                || CapsuleMarqueeContent.isSmartCaption(text))) {
            text.invalidate();
            if (text.getParent() instanceof View parent) parent.invalidate();
            invalidateOutput(lines.get(text));
        }
        if (root instanceof ViewGroup group) for (int index = 0; index < group.getChildCount(); index++) {
            refresh(group.getChildAt(index));
        }
    }

    private static void invalidateOutput(Line line) {
        View output = line == null ? null : line.output.get();
        if (output != null) output.invalidate();
    }

    Runnable beginFloatingReturn(Function<View, String> caption) {
        if (!options.enabled() || !options.fullWidth()) return null;
        cancelFloatingReturn();
        floatingReturn = caption;
        // Bound the lookup if the app stays in the background or the plugin
        // never shows the compact view. No delay is added to either animation.
        handler.postDelayed(endFloatingReturn, 1000);
        return () -> {
            if (floatingReturn == caption) cancelFloatingReturn();
        };
    }

    void cancelFloatingReturn() {
        floatingReturn = null;
        handler.removeCallbacks(endFloatingReturn);
    }

    private String returningCaption(View capsule) {
        return floatingReturn == null ? null : floatingReturn.apply(capsule);
    }

    void resumeAfterCard(View root) {
        if (!options.enabled()) return;
        if (CAPSULE.equals(root.getClass().getName())) {
            if (TextUtils.isEmpty(returningCaption(root))) hidden(root);
            refresh(root);
        } else if (root instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) resumeAfterCard(group.getChildAt(index));
        }
    }

    static View presenting(View target) {
        View previous = presentation.get();
        if (target == null) presentation.remove();
        else presentation.set(target);
        return previous;
    }

    private boolean draw(ViewGroup parent, TextView view, Canvas canvas) {
        if (!options.enabled()) return false;
        if (!(standardDraw.get(view.getClass()) || CapsuleMarqueeContent.isSmartCaption(view))) return false;
        if (!(capsuleOf(view) instanceof ViewGroup capsule)) {
            forget(view);
            return false;
        }
        View output = presentation.get();
        Layout nativeLayout = view.getLayout();
        CharSequence text = view.getText();
        if (TextUtils.isEmpty(text) || text.length() > MAX_TEXT_LENGTH) {
            forget(view);
            return false;
        }
        if (!(CapsuleMarqueeContent.isSmartCaption(view) || CapsuleMarqueeContent.supportsLabel(view))
                || capsule.getVisibility() != View.VISIBLE || capsule.getAlpha() <= 0
                || !CapsuleMarqueeContent.stableDrawing(view)
                || CapsuleMarqueeContent.captionSwitching(view, capsule)
                || !visible(view, output) || nativeLayout == null || nativeLayout.getLineCount() != 1) return false;

        var viewport = CapsuleMarqueeContent.visibleTextBounds(view, capsule, bodyBounds(capsule));
        if (viewport.isEmpty()) return false;
        Line line = lines.computeIfAbsent(view, key -> new Line(key));
        line.update(text, view);
        if (!line.prepare(viewport.width(), false)) {
            stationary(capsule, line);
            return false;
        }
        if (!options.fullWidth() && !line.measured && canFit(capsule)
                && module.config.capsuleSize().mode() != CapsuleSize.Mode.FIXED) {
            line.measured = true;
            capsule.post(capsule::requestLayout);
        }
        // Paint in the parent's coordinates so the native text scroll and its
        // original foreground cannot move the clipping or fade to the wrong edge.
        viewport.offset(view.getLeft(), view.getTop());
        if (!line.loggedTextArea && Log.isLoggable(TAG, Log.DEBUG)) {
            line.loggedTextArea = true;
            Log.d(TAG, options.mode().name() + ": text area, native scrollX=" + view.getScrollX());
        }
        redraw.drawn(parent, output);
        paint(canvas, line, view, null, parent, viewport, view.getTop() + view.getBaseline(), null, null, false, capsule);
        return true;
    }

    boolean canFit(View capsule) {
        return drawing != null && module.notificationCloud != null
                && (module.notificationCloud.isConvertedCapsule(capsule) || !TextUtils.isEmpty(returningCaption(capsule)));
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    int contentWidth(View view, int nativeWidth, int height, boolean probe) {
        if (!(view instanceof ViewGroup capsule) || !canFit(view) || view.getBackground() == null) return 0;
        int fitted = measureStrip(capsule, nativeWidth, height, module.notificationCloud.ongoingCapsuleKey(capsule), probe);
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "measure native=" + nativeWidth + " fitted=" + fitted + " height=" + height
                    + " visible=" + (capsule.getVisibility() == View.VISIBLE)
                    + " payload=" + (CapsuleMarqueeContent.visiblePayload(capsule) != null));
        }
        if (fitted > nativeWidth && module.notificationCloud.capsuleMaxDp() == 0) {
            // Zero selects the plugin ceiling. Its onMeasure applies this internally,
            // so the parent's incoming spec alone does not reflect that bound.
            var resources = view.getResources();
            int id = resources.getIdentifier("capsule_view_max_width", "dimen", "com.oplus.systemui.plugins");
            int limit = id == 0 ? nativeWidth : resources.getDimensionPixelOffset(id);
            return Math.min(fitted, Math.max(nativeWidth, limit));
        }
        return fitted;
    }

    int measureStrip(ViewGroup capsule, int nativeWidth, int height, String ongoingKey) {
        return measureStrip(capsule, nativeWidth, height, ongoingKey, false);
    }

    int measureStrip(ViewGroup capsule, int nativeWidth, int height, String ongoingKey, boolean probe) {
        // The detached template probe only computes a possible animation end.
        // It does not commit the new width to the capsule or its parent.
        if (!probe) measuredLines.remove(capsule);
        var saved = previous(capsule, ongoingKey);
        View payload = CapsuleMarqueeContent.measuredPayload(capsule);
        if (payload == null) return 0;
        var content = CapsuleMarqueeContent.findNotification(payload, null, () -> {},
                options.fullWidth() && ongoingKey == null, returningCaption(capsule));
        if (content == null && options.fullWidth()) content = CapsuleMarqueeContent.find(capsule);
        if (content == null || content.label.length() > MAX_TEXT_LENGTH) return 0;
        TextView label = content.label;
        var icon = resolveIcon(capsule, saved, content.icon, true);
        int iconWidth = icon == null ? 0 : icon.width();
        if ((icon != null && (iconWidth <= 0 || icon.height() <= 0 || icon.height() > height))
                || label.getLayout() == null || label.getLayout().getLineCount() != 1
                || CapsuleMarqueeContent.captionSwitching(label, capsule, payload)) return 0;
        int original = CapsuleMarqueeContent.measuredTextWidth(label, capsule);
        if (original <= 0) return 0;
        Line line = lines.computeIfAbsent(label, Line::new);
        line.update(label.getText(), label);
        if (!probe) {
            line.measured = true;
            line.measuredIcon = iconWidth;
            measuredLines.put(capsule, line);
        }
        if (!line.prepare(original, options.fullWidth() && icon != null && options.followIcon())
                || line.layout.getHeight() > height) return 0;
        if (!options.fullWidth()) {
            // The stock notification template divides extra space equally around
            // its fixed centre spacer. Only the right half grows the text slot.
            return nativeWidth + 2 * (int) Math.ceil(line.textWidth - original);
        }
        float density = capsule.getResources().getDisplayMetrics().density;
        int stripWidth = CapsuleMarqueeTrack.fittedWidth(height, density, iconWidth, line.textWidth, 0, 0);
        RectF hole = options.avoidCutout() ? cutout.measuredHole(capsule, options.cutoutWidthDp(), stripWidth,
                height, overflowY(capsule)) : null;
        if (hole == null) return stripWidth;
        int fixed = options.mode() == CapsuleMarqueeOptions.Mode.FIXED_ICON ? iconWidth : 0;
        return line.units(iconWidth, density).stationaryWidth(height, density, fixed, hole,
                capsule.getResources().getDisplayMetrics().widthPixels, line.rtl && fixed == 0);
    }

    private int overflowY(View capsule) {
        for (View v = capsule; v != null; v = v.getParent() instanceof View parent ? parent : null) {
            if ((NativeCapsuleAppearance.VIEWS + "CapsuleContainerRoot").equals(v.getClass().getName()))
                return module.capsuleOverflowY(v);
        }
        return 0;
    }

    Consumer<Canvas> fullWidthContent(ViewGroup capsule) {
        // NativeCapsuleSource.drawMorphContent owns the projected transition.
        return fullWidthContent(capsule, CapsuleMarqueeContent.visiblePayload(capsule), false);
    }

    // A same-item update reuses its TextView. Record only the outgoing strip,
    // without the shell or the plugin's animated scale, alpha and blur.
    void holdStrip(ViewGroup capsule) {
        if (!capsule.isHardwareAccelerated() || !fullWidthLines.containsKey(capsule)) return;
        var pixels = fullWidthContent(capsule);
        if (pixels == null) return;
        var node = new RenderNode("ColorOSEnhance-OutgoingStrip");
        node.setPosition(0, 0, capsule.getWidth(), capsule.getHeight());
        Canvas canvas = node.beginRecording();
        try { pixels.accept(canvas); }
        finally { node.endRecording(); }
        outgoingStrip = node;
        outgoing = capsule;
    }

    void releaseStrip(View capsule) {
        if (outgoing == null || outgoing != capsule) return;
        outgoingStrip = null;
        outgoing = null;
        capsule.invalidate();
    }

    private Consumer<Canvas> fullWidthContent(ViewGroup capsule, View payload, boolean nativeMotion) {
        if (drawing == null || !options.fullWidth() || !CAPSULE.equals(capsule.getClass().getName())
                || capsule.getVisibility() != View.VISIBLE || capsule.getAlpha() <= 0
                || !visible(capsule, presentation.get())) return null;
        if (payload == null) {
            candidate(capsule);
            return leaveFullWidth(capsule, "no single visible payload");
        }
        boolean converted = module.notificationCloud != null && module.notificationCloud.isConvertedCapsule(capsule);
        if (nativeMotion && converted && outgoing == capsule) {
            RenderNode node = outgoingStrip;
            var bounds = new RectF(0, 0, node.getWidth(), node.getHeight());
            return canvas -> {
                if (canvas.isHardwareAccelerated())
                    transition.draw(canvas, payload, bounds, target -> target.drawRenderNode(node));
            };
        }
        String ongoingKey = converted ? module.notificationCloud.ongoingCapsuleKey(capsule) : null;
        return layoutStrip(capsule, payload, converted, ongoingKey, nativeMotion);
    }

    Consumer<Canvas> layoutStrip(ViewGroup capsule, View payload, boolean converted, String ongoingKey) {
        return layoutStrip(capsule, payload, converted, ongoingKey, true);
    }

    Consumer<Canvas> layoutStrip(ViewGroup capsule, View payload, boolean converted, String ongoingKey,
                                 boolean nativeMotion) {
        Strip saved = previous(capsule, ongoingKey);
        boolean[] switching = {false};
        String returning = returningCaption(capsule);
        converted |= !TextUtils.isEmpty(returning);
        var content = converted
                ? CapsuleMarqueeContent.findNotification(payload, reason -> decision(capsule, "notification: " + reason),
                        () -> switching[0] = true, ongoingKey == null, returning)
                : null;
        if (content == null && switching[0]) {
            var retained = retainedStrip(capsule, payload, saved, nativeMotion);
            if (retained != null) return retained;
        }
        if (content == null) content = CapsuleMarqueeContent.find(capsule);
        if (converted || content != null) candidate(capsule);
        else if (fullWidthCandidates.remove(capsule)) redraw.remove(capsule);
        if (content == null) return converted ? leaveFullWidth(capsule) : leaveFullWidth(capsule, "template unmatched");
        if (capsule.getBackground() == null) return leaveFullWidth(capsule, "body background unavailable");
        TextView label = content.label;
        var nativeLayout = label.getLayout();
        if (label.length() > MAX_TEXT_LENGTH) return leaveFullWidth(capsule, "caption exceeds the drawing limit");
        if (nativeLayout == null || nativeLayout.getLineCount() != 1
                || CapsuleMarqueeContent.captionSwitching(label, capsule)) {
            var retained = retainedStrip(capsule, payload, saved, nativeMotion);
            if (retained != null) return retained;
            return leaveFullWidth(capsule, "caption is not a ready single line");
        }
        var bounds = bodyBounds(capsule);
        CapsuleMarqueeTransition.layout(capsule, nativeMotion ? payload : null, bounds);
        if (!TextUtils.isEmpty(returning) && TextUtils.equals(returning, label.getText())) {
            // The outer shell can still be as wide as the card. Use the measured
            // compact viewport so a clipped tail has a mask on the first draw.
            int width = capsule.getMeasuredWidth();
            if (width > 0 && width < bounds.width()) bounds.inset((bounds.width() - width) / 2f, 0);
        }
        if (bounds.isEmpty()) return leaveFullWidth(capsule, "body has no bounds");
        var original = CapsuleMarqueeContent.visibleTextBounds(label, capsule, bounds);
        var icon = resolveIcon(capsule, saved, content.icon, false);
        // The compact parent may no longer cover the old right-hand slot.
        float slot = original.isEmpty() && converted ? CapsuleMarqueeContent.measuredTextWidth(label, capsule)
                : original.width();
        if (slot <= 0 || icon != null && (icon.width() <= 0 || icon.height() <= 0
                || icon.height() > bounds.height())) {
            var retained = retainedStrip(capsule, payload, saved, nativeMotion);
            if (retained != null) return retained;
            return leaveFullWidth(capsule, "caption or icon has no usable bounds");
        }
        Line line = lines.computeIfAbsent(label, key -> new Line(key));
        line.update(label.getText(), label);
        int iconWidth = icon == null ? 0 : icon.width();
        if (converted && module.config.capsuleSize().mode() != CapsuleSize.Mode.FIXED)
            line.checkMeasurement(capsule, iconWidth);
        if (!line.prepare(slot, converted && icon != null && options.followIcon()) || line.layout.getHeight() > bounds.height()) {
            stationary(capsule, line);
            return leaveFullWidth(capsule, "caption does not need scrolling or does not fit the body height");
        }

        var strip = strip(capsule, bounds, label, icon, line, converted, nativeMotion ? payload : null);
        if (strip == null) return leaveFullWidth(capsule, "body is too narrow");
        if (ongoingKey != null) remember(capsule, ongoingKey, payload, label, icon, line, saved);
        return strip;
    }

    private void candidate(ViewGroup capsule) {
        fullWidthCandidates.add(capsule);
        redraw.drawn(capsule, presentation.get());
    }

    private Strip previous(ViewGroup capsule, String key) {
        Strip saved = ongoingStrips.get(capsule);
        if (saved == null || saved.key().equals(key)) return saved;
        ongoingStrips.remove(capsule);
        return null;
    }

    private void remember(ViewGroup capsule, String key, View payload, TextView label, CapsuleMarqueeIcon icon,
                          Line line, Strip previous) {
        var snapshot = previous == null ? null : previous.icon();
        if (icon == null || icon.image() != null && icon.image().getImageAlpha() == 0) snapshot = null;
        else if (icon.image() != null && (snapshot == null || !snapshot.matches(icon.image())))
            snapshot = new CapsuleMarqueeIcon.Saved(icon.image());
        if (previous == null || previous.payload().get() != payload || previous.label().get() != label
                || previous.icon() != snapshot || previous.line() != line)
            ongoingStrips.put(capsule, new Strip(key, new WeakReference<>(payload),
                    new WeakReference<>(label), snapshot, line));
    }

    private CapsuleMarqueeIcon resolveIcon(ViewGroup capsule, Strip saved, ImageView image, boolean measuring) {
        var live = CapsuleMarqueeIcon.live(image, measuring);
        if (saved == null || saved.icon() == null || saved.icon().fallback == null) return live;
        if (live != null && live.width() > 0 && live.height() > 0 && image.getImageAlpha() > 0) return live;
        var snapshot = saved.icon();
        long now = SystemClock.uptimeMillis();
        if (snapshot.expiresAt < 0) {
            // Start once at the first empty frame, even if the caption was stationary
            // for a long time. Repeated layout/draw passes must not extend the wait.
            long deadline = now + ICON_REBIND_MS;
            snapshot.expiresAt = deadline;
            handler.postAtTime(() -> {
                Strip current = ongoingStrips.get(capsule);
                if (current == null || current.icon() != snapshot || snapshot.expiresAt != deadline) return;
                capsule.requestLayout();
                capsule.invalidate();
                invalidateOutput(fullWidthLines.get(capsule));
            }, deadline);
        }
        return now < snapshot.expiresAt ? snapshot.fallback : null;
    }

    private Consumer<Canvas> retainedStrip(ViewGroup capsule, View payload, Strip saved, boolean nativeMotion) {
        if (saved == null || saved.payload().get() != payload) return null;
        TextView label = saved.label().get();
        if (label == null) return null;
        ImageView image = saved.icon() == null ? null : saved.icon().source();
        if (image != null && (image.getDrawable() == null || capsuleOf(image) != capsule
                || image.getVisibility() != View.VISIBLE || !CapsuleMarqueeContent.stableDrawing(image))) image = null;
        var icon = resolveIcon(capsule, saved, image, false);
        if (saved.icon() != null && (icon == null || icon.width() <= 0 || icon.height() <= 0)) return null;
        RectF bounds = bodyBounds(capsule);
        CapsuleMarqueeTransition.layout(capsule, nativeMotion ? payload : null, bounds);
        if (bounds.isEmpty() || saved.line().layout == null || saved.line().layout.getHeight() > bounds.height()
                || icon != null && icon.height() > bounds.height()) return null;
        // Title switchers temporarily draw two captions. Keep the same strip and icon
        // until the replacement is laid out instead of flashing back to the native icon slot.
        return strip(capsule, bounds, label, icon, saved.line(), true, nativeMotion ? payload : null);
    }

    private Consumer<Canvas> strip(ViewGroup capsule, RectF bounds, TextView label, CapsuleMarqueeIcon icon, Line line,
                                   boolean converted, View motion) {
        bounds.offset(capsule.getScrollX(), capsule.getScrollY());
        var viewport = new RectF(bounds);
        float density = capsule.getResources().getDisplayMetrics().density;
        viewport.inset(Math.min(CapsuleMarqueeTrack.inset(density), bounds.width() / 6f), 0);
        RectF hole = converted && options.avoidCutout()
                ? cutout.local(capsule, presentation.get(), viewport, options.cutoutWidthDp(),
                        CapsuleMarqueeTransition.scaling(motion)) : null;
        int iconWidth = icon == null ? 0 : icon.width();
        boolean fixed = options.mode() == CapsuleMarqueeOptions.Mode.FIXED_ICON && icon != null;
        // Project the camera against the centred body before reserving the caption margin.
        if (converted && module.config.capsuleSize().mode() != CapsuleSize.Mode.FIXED) {
            float extra = Math.min(CapsuleMarqueeTrack.captionGap(density), bounds.width() / 6f);
            if (line.rtl && !fixed) viewport.left += extra;
            else viewport.right -= extra;
        }
        if (fixed && hole != null && hole.left < viewport.left + iconWidth) viewport.left = hole.right;
        float left = viewport.left + (fixed ? CapsuleMarqueeTrack.iconExtent(iconWidth, density) : 0);
        var track = CapsuleMarqueeTrack.create(left, viewport.right, hole,
                hole == null ? null : line.units(iconWidth, density), density);
        if (track.width() <= 0) return null;
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            float run = line.textWidth + (fixed ? 0 : CapsuleMarqueeTrack.iconExtent(iconWidth, density));
            decision(capsule, (converted ? "notification strip" : "native strip") + (line.rtl ? ", RTL" : ", LTR")
                    + " body=" + bounds.width() + " icon=" + iconWidth + " text=" + line.textWidth
                    + " viewport=" + left + ".." + viewport.right + " hole=" + hole
                    + " track=" + track.width() + " travel=" + Math.max(0, run - track.width())
                    + (motion == null ? " projected" : " effect=" + transition.hasEffect(motion)
                            + " alpha=" + motion.getAlpha() + " scale=" + motion.getScaleX()));
        }
        float baseline = bounds.centerY() - line.layout.getHeight() / 2f + line.layout.getLineBaseline(0);
        Line previous = fullWidthLines.put(capsule, line);
        if (previous != null && previous != line) previous.stop();
        Consumer<Canvas> pixels = canvas -> paint(canvas, line, label, icon, capsule, viewport, baseline, bounds, track, converted, capsule);
        return motion == null ? pixels : canvas -> transition.draw(canvas, motion, bounds, pixels);
    }

    private Consumer<Canvas> leaveFullWidth(ViewGroup capsule, String reason) {
        decision(capsule, reason);
        return leaveFullWidth(capsule);
    }

    private void decision(ViewGroup capsule, String reason) {
        if (!Log.isLoggable(TAG, Log.DEBUG)) return;
        String state = options.mode().name() + ": " + reason;
        if (!state.equals(lastDecisions.put(capsule, state))) Log.d(TAG, state);
    }

    private Consumer<Canvas> leaveFullWidth(ViewGroup capsule) {
        ongoingStrips.remove(capsule);
        Line previous = fullWidthLines.remove(capsule);
        if (previous != null && previous.paintHost.get() == capsule) previous.cancelRedraw();
        return null;
    }

    private static RectF bodyBounds(View capsule) {
        var background = capsule.getBackground();
        RectF bounds = background == null ? new RectF() : new RectF(background.getBounds());
        if (bounds.isEmpty()) bounds.set(0, 0, capsule.getWidth(), capsule.getHeight());
        if (!bounds.intersect(0, 0, capsule.getWidth(), capsule.getHeight())) bounds.setEmpty();
        return bounds;
    }

    private void stationary(View capsule, Line line) {
        if (line.started < 0 || module.notificationCloud == null) return;
        var hide = module.notificationCloud.autoHide;
        var session = hide.timing(capsule);
        if (session != null && session.scrolling()) {
            line.stop();
            hide.frame(session, SystemClock.uptimeMillis(), false, false);
        }
    }

    private void paint(Canvas canvas, Line line, TextView label, CapsuleMarqueeIcon icon, View paintHost,
                       RectF viewport, float baseline, RectF capsuleBounds, CapsuleMarqueeTrack track, boolean converted,
                       View capsule) {
        long now = SystemClock.uptimeMillis();
        boolean rtl = line.rtl;
        float density = label.getResources().getDisplayMetrics().density;
        float iconExtent = icon == null ? 0 : CapsuleMarqueeTrack.iconExtent(icon.width(), density);
        boolean fixedIcon = icon != null && options.mode() == CapsuleMarqueeOptions.Mode.FIXED_ICON;
        if (track == null) track = CapsuleMarqueeTrack.create(viewport.left, viewport.right, null, null, density);
        float textLeft = track.left();
        float width = track.width();
        float scrollingIcon = fixedIcon ? 0 : iconExtent;
        float runWidth = line.textWidth + scrollingIcon;
        float gap = Math.min(16 * density, width / 2f);
        float period = runWidth + gap;
        float distance = runWidth - width;
        if (distance < .01f) {
            distance = 0;
            line.started = -1;
        } else if (line.started < 0) line.started = now;
        var hide = module.notificationCloud == null ? null : module.notificationCloud.autoHide;
        var session = hide == null ? null : hide.timing(capsule);
        long elapsed = session != null && distance > 0 ? session.scrollTime(now) : line.started < 0 ? 0 : now - line.started;
        var frame = options.frame(distance, period, density, elapsed, session == null ? 0 : hide.loopLimit());
        float start = rtl && !(fixedIcon && distance == 0) ? track.end() - runWidth + frame.offset() : textLeft - frame.offset();
        float nextStart = rtl ? start - period : start + period;
        boolean next = frame.offset() + width > period && distance > 0;
        float leftOverflow = overflowAtEdge(start, runWidth, textLeft, true);
        float rightOverflow = overflowAtEdge(start, runWidth, track.end(), false);
        if (next) {
            leftOverflow = Math.max(leftOverflow, overflowAtEdge(nextStart, runWidth, textLeft, true));
            rightOverflow = Math.max(rightOverflow, overflowAtEdge(nextStart, runWidth, track.end(), false));
        }
        boolean fade = leftOverflow > MIN_FADE_OVERFLOW || rightOverflow > MIN_FADE_OVERFLOW;
        int save = canvas.save();
        try {
            canvas.clipRect(viewport);
            if (capsuleBounds != null) {
                var style = module.config.corners().capsule();
                float radius = style.enabled() ? style.requested(density) : capsuleBounds.height() / 2f;
                CloudCorners.path(line.clip, capsuleBounds,
                        CloudCorners.Axes.capsule(radius, capsuleBounds.width(), capsuleBounds.height()), style.continuous());
                canvas.clipPath(line.clip);
            }
            Path circle = converted ? line.clip : null;
            if (fixedIcon) icon.draw(canvas, viewport.left, viewport.centerY() - icon.height() / 2f, circle);
            canvas.clipRect(textLeft, viewport.top, track.right(), viewport.bottom);
            if (fade) canvas.saveLayer(textLeft, viewport.top, track.right(), viewport.bottom, null);
            line.paint.setColor(label.getCurrentTextColor());
            if (label.getAlpha() < 1f) line.paint.setAlpha(Math.round(line.paint.getAlpha() * label.getAlpha()));
            line.paint.drawableState = label.getDrawableState();
            CapsuleMarqueeIcon movingIcon = fixedIcon ? null : icon;
            float y = baseline - line.layout.getLineBaseline(0);
            var split = track.shift() > 0 ? line.units : null;
            int iconUnit = split != null && rtl ? split.edges().length - 2 : 0;
            CapsuleMarqueeTrack.Strip copy = (first, limit) -> {
                if (movingIcon != null && first <= iconUnit && iconUnit < limit)
                    movingIcon.draw(canvas, rtl ? runWidth - movingIcon.width() : 0,
                            (line.layout.getHeight() - movingIcon.height()) / 2f, circle);
                if (split != null && split.glyphs() != null) split.glyphs().draw(canvas, first, limit);
                else drawText(canvas, line, scrollingIcon, rtl);
            };
            track.draw(canvas, viewport, start, y, split, copy);
            if (distance > 0) DiagnosticPoint.CAPSULE_MARQUEE.observed(split != null ? "cutout" : "continuous");
            if (next) track.draw(canvas, viewport, nextStart, y, split, copy);
            if (fade) line.fade(canvas, label, textLeft, track.right(), density, leftOverflow, rightOverflow);
        } finally { canvas.restoreToCount(save); }
        line.schedule(paintHost, presentation.get(), now, frame.delay());
        if (session != null) hide.frame(session, now, distance > 0, frame.delay() < 0);
    }

    static float overflowAtEdge(float start, float width, float edge, boolean leftEdge) {
        if (start >= edge || start + width <= edge) return 0;
        return leftEdge ? edge - start : start + width - edge;
    }

    static final class EdgeFade {
        private final Paint mask = new Paint();
        private final Matrix matrix = new Matrix();
        private final LinearGradient gradient = new LinearGradient(0, 0, 1, 0,
                Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP);

        EdgeFade() {
            mask.setShader(gradient);
            mask.setBlendMode(BlendMode.DST_IN);
        }

        void apply(Canvas canvas, float left, float right, float maxWidth, float leftOverflow, float rightOverflow) {
            float width = Math.min((right - left) / 2f, maxWidth);
            if (leftOverflow > MIN_FADE_OVERFLOW) maskEdge(canvas, left, Math.min(width, leftOverflow), true);
            if (rightOverflow > MIN_FADE_OVERFLOW) maskEdge(canvas, right, Math.min(width, rightOverflow), false);
        }

        private void maskEdge(Canvas canvas, float edge, float width, boolean leftEdge) {
            // Finish inside the clip so subpixel coverage at the very edge stays transparent.
            float ramp = width - Math.min(1f, width / 2f);
            matrix.setScale(leftEdge ? -ramp : ramp, 1);
            matrix.postTranslate(edge + (leftEdge ? width : -width), 0);
            gradient.setLocalMatrix(matrix);
            // A second rectangle can miss the outer column of the rounded layer bounds.
            canvas.drawPaint(mask);
        }
    }

    static float visibleLineWidth(Layout layout) {
        return layout.getLineRight(0) - layout.getLineLeft(0);
    }

    static StaticLayout completeSingleLine(CharSequence text, TextPaint paint, boolean rtl, boolean includePad) {
        return completeSingleLine(text, paint, rtl, includePad, Layout.getDesiredWidth(text, paint));
    }

    private static StaticLayout completeSingleLine(CharSequence text, TextPaint paint, boolean rtl, boolean includePad,
                                                   float naturalWidth) {
        final int maxWidth = 65_536;
        if (!(naturalWidth > 0) || naturalWidth >= maxWidth) return null;
        int width = Math.min(maxWidth, (int) Math.ceil(naturalWidth) + 2);
        StaticLayout layout = singleLine(text, paint, rtl, includePad, width);
        if (layout.getLineEnd(0) != text.length() && width < maxWidth)
            layout = singleLine(text, paint, rtl, includePad, maxWidth);
        return layout.getLineEnd(0) == text.length() ? layout : null;
    }

    private static StaticLayout singleLine(CharSequence text, TextPaint paint, boolean rtl, boolean includePad, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                // The strip direction matches the capsule. Bidi runs still use Android text shaping.
                .setTextDirection(rtl ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.LTR)
                .setIncludePad(includePad).setMaxLines(1).build();
    }

    private static void drawText(Canvas canvas, Line line, float iconExtent, boolean rtl) {
        int save = canvas.save();
        try {
            // StaticLayout may reserve more width than the glyphs, especially after
            // retrying a mixed-direction line. Center the loop on the text itself.
            canvas.translate((rtl ? 0 : iconExtent) - line.layoutLeft, 0);
            line.layout.draw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    static void drawIcon(Canvas canvas, ImageView icon, float x, float y, Path circle) {
        int save = canvas.save();
        try {
            canvas.translate(x, y);
            if (circle != null) NotificationCapsuleIcon.clip(canvas, icon, circle);
            icon.draw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    private static View capsuleOf(View view) {
        for (View current = view; current != null; current = current.getParent() instanceof View parent ? parent : null) {
            if (CAPSULE.equals(current.getClass().getName())) return current;
        }
        return null;
    }

    private static boolean visible(View view, View output) {
        if (!view.isAttachedToWindow()) return false;
        if (output == null) {
            if (view.getWindowVisibility() != View.VISIBLE || !view.isShown()) return false;
        } else if (!output.isShown()) return false;
        Display display = view.getDisplay();
        return display == null || display.getState() == Display.STATE_ON;
    }

    void hidden(View capsule) {
        releaseStrip(capsule);
        if (capsule instanceof ViewGroup group) {
            measuredLines.remove(group);
            for (int i = 0; i < group.getChildCount(); i++) transition.effect(group.getChildAt(i), null);
            invalidateOutput(fullWidthLines.get(group));
            fullWidthCandidates.remove(group);
            redraw.remove(group);
            leaveFullWidth(group);
        }
        lines.entrySet().removeIf(entry -> {
            if (capsuleOf(entry.getKey()) != capsule) return false;
            Line line = entry.getValue();
            View host = line.paintHost.get();
            if (host instanceof ViewGroup group) redraw.remove(group);
            line.stop();
            invalidateOutput(line);
            if (host != null) host.invalidate();
            entry.getKey().invalidate();
            return true;
        });
    }

    private void forget(TextView view) {
        Line line = lines.remove(view);
        if (line != null) line.stop();
    }

    private void clear() {
        cancelFloatingReturn();
        redraw.clear();
        for (ViewGroup capsule : fullWidthLines.keySet()) capsule.invalidate();
        fullWidthLines.clear();
        measuredLines.clear();
        ongoingStrips.clear();
        fullWidthCandidates.clear();
        lastDecisions.clear();
        lines.forEach((view, line) -> {
            View output = line.output.get();
            View host = line.paintHost.get();
            line.stop();
            view.invalidate();
            if (host != null) host.invalidate();
            if (output != null) output.invalidate();
        });
        lines.clear();
    }

    final class Line {
        final WeakReference<TextView> view;
        final TextPaint paint = new TextPaint();
        final Path clip = new Path();
        final EdgeFade edgeFade = new EdgeFade();
        WeakReference<View> output = new WeakReference<>(null);
        WeakReference<View> paintHost = new WeakReference<>(null);
        CharSequence label, fullLine;
        float desiredWidth, layoutLeft, textWidth;
        StaticLayout layout;
        boolean rtl, includePad, loggedTextArea, measured;
        int measuredIcon = -1, requestedIcon = -1;
        CapsuleMarqueeTrack.Units units;
        long started = -1, scheduled = -1;
        final Runnable redraw = this::redraw;

        Line(TextView view) { this.view = new WeakReference<>(view); }

        private boolean measuredFor(ViewGroup capsule, int width) {
            return measured && measuredIcon == width && measuredLines.get(capsule) == this;
        }

        void checkMeasurement(ViewGroup capsule, int width) {
            if (measuredFor(capsule, width)) {
                requestedIcon = -1;
                return;
            }
            if (requestedIcon == width) return;
            // A title or image can finish binding with only an invalidate. Coalesce
            // redraws, and don't let a late callback re-layout a recycled capsule.
            requestedIcon = width;
            capsule.post(() -> {
                if (requestedIcon == width && lines.get(view.get()) == this && !measuredFor(capsule, width))
                    capsule.requestLayout();
            });
        }

        void fade(Canvas canvas, TextView label, float left, float right, float density,
                  float leftOverflow, float rightOverflow) {
            var nativeFade = CapsuleMarqueeContent.trailingFade(label);
            int stockWidth = nativeFade == null ? label.getHorizontalFadingEdgeLength() : nativeFade.getIntrinsicWidth();
            edgeFade.apply(canvas, left, right, stockWidth > 0 ? stockWidth : 8 * density, leftOverflow, rightOverflow);
        }

        CapsuleMarqueeTrack.Units units(int iconWidth, float density) {
            int moving = options.mode() == CapsuleMarqueeOptions.Mode.SCROLL_ICON ? iconWidth : 0;
            if (units == null || units.iconWidth() != moving)
                units = CapsuleMarqueeTrack.Units.measure(layout, rtl, moving, density);
            return units;
        }

        boolean prepare(float width, boolean followIcon) {
            if (layout == null && (followIcon || desiredWidth > width + 1f)) {
                layout = completeSingleLine(fullLine, paint, rtl, includePad, desiredWidth);
                if (layout != null) {
                    layoutLeft = layout.getLineLeft(0);
                    textWidth = visibleLineWidth(layout);
                }
            }
            return layout != null && (followIcon || textWidth > width + 1f);
        }

        void update(CharSequence text, TextView textView) {
            boolean rtlView = textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            boolean sameText = label instanceof Spanned || text instanceof Spanned
                    ? java.util.Objects.equals(label, text) : TextUtils.equals(label, text);
            if (sameText && rtl == rtlView
                    && includePad == textView.getIncludeFontPadding() && paint.equalsForTextMeasurement(textView.getPaint())) return;
            stop();
            label = TextUtils.stringOrSpannedString(text);
            fullLine = SingleLineTransformationMethod.getInstance().getTransformation(label, textView);
            rtl = rtlView;
            includePad = textView.getIncludeFontPadding();
            paint.set(textView.getPaint());
            desiredWidth = Layout.getDesiredWidth(fullLine, paint);
            layout = null;
            measured = false;
            requestedIcon = -1;
            units = null;
        }

        void schedule(View host, View target, long now, long delay) {
            if (paintHost.get() != host) paintHost = new WeakReference<>(host);
            if (output.get() != target) output = new WeakReference<>(target);
            if (delay < 0) { cancelRedraw(); return; }
            // Motion can post for the next display frame; the handler sleeps during a pause.
            long when = delay <= 16 ? now : now + delay;
            if (scheduled >= 0 && scheduled <= when) return;
            if (scheduled >= 0) handler.removeCallbacks(redraw);
            scheduled = when;
            handler.postAtTime(redraw, when);
        }

        void redraw() {
            scheduled = -1;
            TextView labelView = view.get();
            View host = paintHost.get();
            View target = output.get();
            if (host == null || !visible(host, target)
                    || !(host instanceof ViewGroup group && fullWidthLines.get(group) == this)
                    && (labelView == null || !visible(labelView, target))) {
                started = -1;
                return;
            }
            host.postInvalidateOnAnimation();
            if (target != null) target.postInvalidateOnAnimation();
        }

        void cancelRedraw() {
            if (scheduled >= 0) handler.removeCallbacks(redraw);
            scheduled = -1;
        }

        void stop() {
            cancelRedraw();
            started = -1;
        }
    }
}
