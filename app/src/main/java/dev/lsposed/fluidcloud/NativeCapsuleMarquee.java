package dev.lsposed.fluidcloud;

import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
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

/** Scrolls stock single-line labels in the text area or across a compatible capsule. */
final class NativeCapsuleMarquee {
    private static final String CAPSULE = NativeCapsuleAppearance.VIEWS + "CapsuleView";
    private static final String TAG = "COSCapsuleMarquee";
    private static final int MAX_TEXT_LENGTH = 5120;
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
    private final WeakHashMap<TextView, Line> lines = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Line> fullWidthLines = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Strip> ongoingStrips = new WeakHashMap<>();
    private final Set<ViewGroup> fullWidthCandidates = Collections.newSetFromMap(new WeakHashMap<>());
    private final WeakHashMap<ViewGroup, String> lastDecisions = new WeakHashMap<>();
    private CapsuleMarqueeOptions options = CapsuleMarqueeOptions.DEFAULTS;
    private XposedInterface.HookHandle drawing, invalidation;

    private record Strip(String key, WeakReference<View> payload, WeakReference<TextView> label,
                         WeakReference<ImageView> icon, boolean hadIcon, Line line) { }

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
        return true;
    }

    private void installHooks() {
        if (drawing != null) return;
        try {
            var invalidated = Reflect.method(ViewGroup.class, "onDescendantInvalidated", void.class, View.class, View.class);
            invalidation = module.hook(invalidated).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (Looper.myLooper() != handler.getLooper()) return result;
                        ViewGroup parent = (ViewGroup) chain.getThisObject();
                        Line line = CAPSULE.equals(parent.getClass().getName()) ? fullWidthLines.get(parent) : null;
                        if (line == null && chain.getArg(1) instanceof TextView text) line = lines.get(text);
                        // The cached rendering belongs to the drawing parent when drawChild is replaced.
                        if (line != null && line.paintHost.get() == parent) {
                            parent.invalidate();
                            View target = line.output.get();
                            if (target != null) target.invalidate();
                        } else if (fullWidthCandidates.contains(parent) && parent.isShown()) {
                            // A measurement or content switch can make the whole capsule drawable
                            // after its child has already fallen back to the narrow display list.
                            parent.postInvalidateOnAnimation();
                        }
                        return result;
                    });
            var drawChild = Reflect.method(ViewGroup.class, "drawChild", boolean.class, Canvas.class, View.class, long.class);
            drawing = module.hook(drawChild).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (Looper.myLooper() != handler.getLooper()) return chain.proceed();
                        ViewGroup parent = (ViewGroup) chain.getThisObject();
                        View child = (View) chain.getArg(1);
                        if (options.fullWidth() && CAPSULE.equals(parent.getClass().getName())) {
                            View payload = CapsuleMarqueeContent.visiblePayload(parent);
                            if (payload == null) {
                                fullWidthCandidates.add(parent);
                                leaveFullWidth(parent, "no single visible payload");
                                return chain.proceed();
                            }
                            if (payload != child) return chain.proceed();
                            var content = fullWidthContent(parent, payload);
                            if (content == null) return chain.proceed();
                            content.accept((Canvas) chain.getArg(0));
                            return false;
                        }
                        return child instanceof TextView text && draw(parent, text, (Canvas) chain.getArg(0))
                                ? false : chain.proceed();
                    });
            module.info("Capsule marquee drawing hooks installed");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            stopHooks();
            module.error("Capsule marquee unavailable", unavailable);
        }
    }

    private void stopHooks() {
        if (drawing != null) { drawing.unhook(); drawing = null; }
        if (invalidation != null) { invalidation.unhook(); invalidation = null; }
    }

    void refresh(View root) {
        if (CAPSULE.equals(root.getClass().getName())) {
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

    void resumeAfterCard(View root) {
        if (!options.enabled()) return;
        if (CAPSULE.equals(root.getClass().getName())) {
            hidden(root);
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
        View output = presentation.get();
        Layout nativeLayout = view.getLayout();
        CharSequence text = view.getText();
        if (!(capsuleOf(view) instanceof ViewGroup capsule) || TextUtils.isEmpty(text) || text.length() > MAX_TEXT_LENGTH) {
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
        if (!line.overflows(viewport.width())) return false;
        // Paint in the parent's coordinates so the native text scroll and its
        // original foreground cannot move the clipping or fade to the wrong edge.
        viewport.offset(view.getLeft(), view.getTop());
        if (!line.loggedTextArea && Log.isLoggable(TAG, Log.DEBUG)) {
            line.loggedTextArea = true;
            Log.d(TAG, options.mode().name() + ": text area, native scrollX=" + view.getScrollX());
        }
        paint(canvas, line, view, null, parent, viewport, view.getTop() + view.getBaseline(), null);
        return true;
    }

    Consumer<Canvas> fullWidthContent(ViewGroup capsule) {
        return fullWidthContent(capsule, CapsuleMarqueeContent.visiblePayload(capsule));
    }

    private Consumer<Canvas> fullWidthContent(ViewGroup capsule, View payload) {
        if (drawing == null || !options.fullWidth() || !CAPSULE.equals(capsule.getClass().getName())
                || capsule.getVisibility() != View.VISIBLE || capsule.getAlpha() <= 0
                || !visible(capsule, presentation.get())) return null;
        if (payload == null) {
            fullWidthCandidates.add(capsule);
            return leaveFullWidth(capsule, "no single visible payload");
        }
        boolean converted = module.notificationCloud != null && module.notificationCloud.isConvertedCapsule(capsule);
        String ongoingKey = converted ? module.notificationCloud.ongoingCapsuleKey(capsule) : null;
        boolean[] switching = {false};
        var content = converted
                ? CapsuleMarqueeContent.findNotification(payload, reason -> decision(capsule, "notification: " + reason),
                        () -> switching[0] = true)
                : null;
        if (content == null && switching[0]) {
            var retained = retainedStrip(capsule, payload, ongoingKey);
            if (retained != null) return retained;
        }
        if (content == null) content = CapsuleMarqueeContent.find(capsule);
        if (converted || content != null) fullWidthCandidates.add(capsule);
        else fullWidthCandidates.remove(capsule);
        if (content == null) return converted ? leaveFullWidth(capsule) : leaveFullWidth(capsule, "template unmatched");
        if (capsule.getBackground() == null) return leaveFullWidth(capsule, "body background unavailable");
        TextView label = content.label;
        var nativeLayout = label.getLayout();
        if (label.length() > MAX_TEXT_LENGTH) return leaveFullWidth(capsule, "caption exceeds the drawing limit");
        if (nativeLayout == null || nativeLayout.getLineCount() != 1
                || CapsuleMarqueeContent.captionSwitching(label, capsule)) {
            var retained = retainedStrip(capsule, payload, ongoingKey);
            if (retained != null) return retained;
            return leaveFullWidth(capsule, "caption is not a ready single line");
        }
        var bounds = bodyBounds(capsule);
        if (bounds.isEmpty()) return leaveFullWidth(capsule, "body has no bounds");
        var original = CapsuleMarqueeContent.visibleTextBounds(label, capsule, bounds);
        ImageView icon = content.icon;
        if (original.isEmpty() || icon != null && (icon.getWidth() <= 0 || icon.getHeight() <= 0
                || icon.getHeight() > bounds.height())) {
            var retained = retainedStrip(capsule, payload, ongoingKey);
            if (retained != null) return retained;
            return leaveFullWidth(capsule, "caption or icon has no usable bounds");
        }
        Line line = lines.computeIfAbsent(label, key -> new Line(key));
        line.update(label.getText(), label);
        if (!line.overflows(original.width()) || line.layout.getHeight() > bounds.height())
            return leaveFullWidth(capsule, "caption does not need scrolling or does not fit the body height");

        var strip = strip(capsule, bounds, label, icon, line);
        if (strip == null) return leaveFullWidth(capsule, "body is too narrow");
        if (ongoingKey == null) ongoingStrips.remove(capsule);
        else {
            var saved = ongoingStrips.get(capsule);
            if (saved == null || !saved.key().equals(ongoingKey) || saved.payload().get() != payload
                    || saved.label().get() != label || saved.icon().get() != icon)
                ongoingStrips.put(capsule, new Strip(ongoingKey, new WeakReference<>(payload),
                        new WeakReference<>(label), new WeakReference<>(icon), icon != null, line));
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            decision(capsule, (converted ? "notification strip" : "native strip")
                    + (line.rtl ? ", RTL" : ", LTR"));
        }
        return strip;
    }

    private Consumer<Canvas> retainedStrip(ViewGroup capsule, View payload, String ongoingKey) {
        Strip saved = ongoingKey == null ? null : ongoingStrips.get(capsule);
        if (saved == null || !saved.key().equals(ongoingKey) || saved.payload().get() != payload) return null;
        TextView label = saved.label().get();
        ImageView icon = saved.icon().get();
        if (label == null || saved.hadIcon() && (icon == null || icon.getDrawable() == null
                || icon.getWidth() <= 0 || capsuleOf(icon) != capsule)) return null;
        RectF bounds = bodyBounds(capsule);
        if (bounds.isEmpty() || saved.line().layout == null || saved.line().layout.getHeight() > bounds.height()
                || icon != null && icon.getHeight() > bounds.height()) return null;
        // Title switchers temporarily draw two captions. Keep the same strip and icon
        // until the replacement is laid out instead of flashing back to the native icon slot.
        return strip(capsule, bounds, label, icon, saved.line());
    }

    private Consumer<Canvas> strip(ViewGroup capsule, RectF bounds, TextView label, ImageView icon, Line line) {
        bounds.offset(capsule.getScrollX(), capsule.getScrollY());
        var viewport = new RectF(bounds);
        float density = capsule.getResources().getDisplayMetrics().density;
        viewport.inset(Math.min(5 * density, bounds.width() / 6f), 0);
        if (options.mode() == CapsuleMarqueeOptions.Mode.FIXED_ICON && icon != null
                && viewport.width() <= icon.getWidth() + 4 * density) return null;
        float baseline = bounds.centerY() - line.layout.getHeight() / 2f + line.layout.getLineBaseline(0);
        Line previous = fullWidthLines.put(capsule, line);
        if (previous != null && previous != line) previous.stop();
        return canvas -> paint(canvas, line, label, icon, capsule, viewport, baseline, bounds);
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

    private void paint(Canvas canvas, Line line, TextView label, ImageView icon, View paintHost,
                       RectF viewport, float baseline, RectF capsuleBounds) {
        long now = SystemClock.uptimeMillis();
        if (line.started < 0) line.started = now;
        boolean rtl = line.rtl;
        float density = label.getResources().getDisplayMetrics().density;
        float iconExtent = icon == null ? 0 : icon.getWidth() + 4 * density;
        boolean fixedIcon = icon != null && options.mode() == CapsuleMarqueeOptions.Mode.FIXED_ICON;
        float textLeft = viewport.left + (fixedIcon ? iconExtent : 0);
        float width = viewport.right - textLeft;
        float scrollingIcon = fixedIcon ? 0 : iconExtent;
        float runWidth = line.textWidth + scrollingIcon;
        float gap = Math.min(16 * density, width / 2f);
        float period = runWidth + gap;
        float distance = runWidth - width;
        var frame = options.frame(distance, period, density, now - line.started);
        float start = rtl ? viewport.right - runWidth + frame.offset() : textLeft - frame.offset();
        float nextStart = rtl ? start - period : start + period;
        boolean next = frame.offset() + width > period && distance > 0;
        float leftOverflow = overflowAtEdge(start, runWidth, textLeft, true);
        float rightOverflow = overflowAtEdge(start, runWidth, viewport.right, false);
        if (next) {
            leftOverflow = Math.max(leftOverflow, overflowAtEdge(nextStart, runWidth, textLeft, true));
            rightOverflow = Math.max(rightOverflow, overflowAtEdge(nextStart, runWidth, viewport.right, false));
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
            if (fixedIcon) {
                drawIcon(canvas, icon, viewport.left, viewport.centerY() - icon.getHeight() / 2f);
                canvas.clipRect(textLeft, viewport.top, viewport.right, viewport.bottom);
            }
            if (fade) canvas.saveLayer(textLeft, viewport.top, viewport.right, viewport.bottom, null);
            int position = canvas.save();
            line.paint.setColor(label.getCurrentTextColor());
            line.paint.drawableState = label.getDrawableState();
            ImageView movingIcon = fixedIcon ? null : icon;
            try {
                canvas.translate(start, baseline - line.layout.getLineBaseline(0));
                drawCopy(canvas, line, movingIcon, scrollingIcon, rtl);
                // At the end of the period the entering copy occupies the original position.
                if (next) {
                    canvas.translate(nextStart - start, 0f);
                    drawCopy(canvas, line, movingIcon, scrollingIcon, rtl);
                }
            } finally { canvas.restoreToCount(position); }
            if (fade) line.fade(canvas, label, textLeft, viewport.right, density, leftOverflow, rightOverflow);
        } finally { canvas.restoreToCount(save); }
        line.schedule(paintHost, presentation.get(), now, frame.delay());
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

    private static void drawCopy(Canvas canvas, Line line, ImageView icon, float iconExtent, boolean rtl) {
        if (icon != null)
            drawIcon(canvas, icon, rtl ? line.textWidth + iconExtent - icon.getWidth() : 0,
                    (line.layout.getHeight() - icon.getHeight()) / 2f);
        int save = canvas.save();
        try {
            // StaticLayout may reserve more width than the glyphs, especially after
            // retrying a mixed-direction line. Center the loop on the text itself.
            canvas.translate((rtl ? 0 : iconExtent) - line.layoutLeft, 0);
            line.layout.draw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    private static void drawIcon(Canvas canvas, ImageView icon, float x, float y) {
        int save = canvas.save();
        try {
            canvas.translate(x, y);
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
        if (capsule instanceof ViewGroup group) {
            invalidateOutput(fullWidthLines.get(group));
            fullWidthCandidates.remove(group);
            leaveFullWidth(group);
        }
        lines.entrySet().removeIf(entry -> {
            if (capsuleOf(entry.getKey()) != capsule) return false;
            Line line = entry.getValue();
            View host = line.paintHost.get();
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
        for (ViewGroup capsule : fullWidthLines.keySet()) capsule.invalidate();
        fullWidthLines.clear();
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

    private final class Line {
        final WeakReference<TextView> view;
        final TextPaint paint = new TextPaint();
        final Path clip = new Path();
        final EdgeFade edgeFade = new EdgeFade();
        WeakReference<View> output = new WeakReference<>(null);
        WeakReference<View> paintHost = new WeakReference<>(null);
        CharSequence label, fullLine;
        float desiredWidth, layoutLeft, textWidth;
        StaticLayout layout;
        boolean rtl, includePad, loggedTextArea;
        long started = -1, scheduled = -1;
        final Runnable redraw = this::redraw;

        Line(TextView view) { this.view = new WeakReference<>(view); }

        void fade(Canvas canvas, TextView label, float left, float right, float density,
                  float leftOverflow, float rightOverflow) {
            var nativeFade = CapsuleMarqueeContent.trailingFade(label);
            int stockWidth = nativeFade == null ? label.getHorizontalFadingEdgeLength() : nativeFade.getIntrinsicWidth();
            edgeFade.apply(canvas, left, right, stockWidth > 0 ? stockWidth : 8 * density, leftOverflow, rightOverflow);
        }

        boolean overflows(float width) {
            if (layout == null && desiredWidth > width + 1f) {
                layout = completeSingleLine(fullLine, paint, rtl, includePad, desiredWidth);
                if (layout != null) {
                    layoutLeft = layout.getLineLeft(0);
                    textWidth = visibleLineWidth(layout);
                }
            }
            return layout != null && textWidth > width + 1f;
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
