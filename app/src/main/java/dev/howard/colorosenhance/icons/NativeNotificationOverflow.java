package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;

/** Draws the native number badge in the existing HOME notification overflow slot. */
final class NativeNotificationOverflow {
    private static final long WIDTH_SETTLE_MS = 150;
    private final BooleanSupplier enabled;
    private final Consumer<Throwable> failure;
    private final ToDoubleFunction<ViewGroup> iconScale;
    private final Class<?> containerType, iconType, badgeType;
    private final Field firstOverflow, showingDot, forcedOverflow, overflowStart;
    private final Field visibleState, dotAmount, decorColor, count, backgroundPaint, textPaint;
    private final Method rightBound, updateState, iconSize, isOverflowing, setText;
    private final Constructor<?> newBadge;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WeakHashMap<ViewGroup, Row> rows = new WeakHashMap<>();

    static NativeNotificationOverflow install(StatusIconsModule module, ClassLoader loader, BooleanSupplier enabled,
            ToDoubleFunction<ViewGroup> iconScale, Consumer<Throwable> failure) throws ReflectiveOperationException {
        var adapter = new NativeNotificationOverflow(
                Class.forName("com.android.systemui.statusbar.phone.NotificationIconContainer", false, loader),
                Class.forName("com.android.systemui.statusbar.StatusBarIconView", false, loader),
                Class.forName("com.oplus.systemui.statusbar.widget.NotificationBadgeView", false, loader),
                enabled, iconScale, failure);
        Class<?> binder = Class.forName("com.oplus.systemui.statusbar.icon.ui.binder.OplusNotificationIconAreaBinder",
                false, loader);
        Method bind = Arrays.stream(binder.getDeclaredMethods()).filter(method -> {
            var types = method.getParameterTypes();
            return method.getName().equals("bindWhileAttached") && (types.length == 2 || types.length == 3)
                    && types[0] == ViewGroup.class && types[1] == int.class
                    && method.getReturnType().getName().equals("kotlinx.coroutines.DisposableHandle");
        }).findFirst().orElseThrow(() -> new NoSuchMethodException("Native HOME notification binder"));
        Method apply = IconReflection.method(adapter.containerType, "applyIconStates");
        Method calculate = IconReflection.method(adapter.containerType, "calculateIconXTranslations");
        Method draw = adapter.iconType.getDeclaredMethod("onDraw", Canvas.class);
        if (adapter.rightBound.getReturnType() != float.class || adapter.updateState.getReturnType() != void.class)
            throw new NoSuchMethodException("Native notification width");
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            hooks.add(module.hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                adapter.bind((ViewGroup) chain.getArg(0));
                return chain.proceed();
            }));
            hooks.add(module.hook(adapter.rightBound).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                float measured = (float) chain.proceed();
                return onMainThread() && enabled.getAsBoolean()
                        ? adapter.stableRightBound((ViewGroup) chain.getThisObject(), measured) : measured;
            }));
            hooks.add(module.hook(apply).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (onMainThread()) {
                    ViewGroup row = (ViewGroup) chain.getThisObject();
                    Row state = adapter.rows.get(row);
                    if (state != null) adapter.update(row, state);
                }
                return result;
            }));
            hooks.add(module.hook(adapter.setText).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View badge = (View) chain.getThisObject();
                if (onMainThread() && badge.getParent() != null && enabled.getAsBoolean()) {
                    for (Row state : adapter.rows.values()) if (state.source.get() == badge) state.invalidate();
                }
                return result;
            }));
            hooks.add(module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!enabled.getAsBoolean() || !onMainThread()) return chain.proceed();
                View icon = (View) chain.getThisObject();
                Render render = adapter.prepare(icon);
                if (render == null) return chain.proceed();
                adapter.dotAmount.setFloat(icon, 0f);
                Object result;
                try { result = chain.proceed(); }
                finally { adapter.dotAmount.setFloat(icon, render.progress()); }
                render.draw((Canvas) chain.getArg(0));
                return result;
            }));
            module.deoptimize(adapter.updateState);
            module.deoptimize(calculate);
            return adapter;
        } catch (RuntimeException | LinkageError error) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            throw error;
        }
    }

    NativeNotificationOverflow(Class<?> containerType, Class<?> iconType, Class<?> badgeType, BooleanSupplier enabled,
            ToDoubleFunction<ViewGroup> iconScale, Consumer<Throwable> failure)
            throws ReflectiveOperationException {
        this.enabled = enabled;
        this.iconScale = iconScale;
        this.failure = failure;
        this.containerType = containerType;
        this.iconType = iconType;
        this.badgeType = badgeType;
        if (!ViewGroup.class.isAssignableFrom(containerType) || !View.class.isAssignableFrom(iconType)
                || !View.class.isAssignableFrom(badgeType)) throw new NoSuchMethodException("Native notification views");
        firstOverflow = field(containerType, "mFirstOverflowIndex", int.class);
        showingDot = field(containerType, "mIsShowingOverflowDot", boolean.class);
        forcedOverflow = field(containerType, "mWasOverflowForced", boolean.class);
        overflowStart = field(containerType, "mVisualOverflowStart", float.class);
        visibleState = field(iconType, "mVisibleState", int.class);
        dotAmount = field(iconType, "mDotAppearAmount", float.class);
        decorColor = field(iconType, "mDecorColor", int.class);
        count = field(badgeType, "mTextNum", int.class);
        backgroundPaint = field(badgeType, "mBgPaint", Paint.class);
        textPaint = field(badgeType, "mTextPaint", Paint.class);
        rightBound = IconReflection.method(containerType, "getRightBound");
        updateState = IconReflection.method(containerType, "updateState");
        iconSize = IconReflection.method(containerType, "getIconSize");
        isOverflowing = IconReflection.method(containerType, "isOverflowing", boolean.class, float.class, float.class, float.class);
        setText = IconReflection.method(badgeType, "setText", int.class);
        newBadge = badgeType.getConstructor(Context.class);
    }

    private static Field field(Class<?> type, String name, Class<?> valueType) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        if (!valueType.isAssignableFrom(field.getType())) throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }

    private static boolean onMainThread() { return Looper.myLooper() == Looper.getMainLooper(); }

    @android.annotation.SuppressLint("DiscouragedApi") // Resolve the host resource IDs on each firmware.
    private void bind(ViewGroup area) {
        if (!onMainThread()) return;
        var resources = area.getResources();
        View view = area.findViewById(resources.getIdentifier("notificationIcons", "id", "com.android.systemui"));
        View source = area.findViewById(resources.getIdentifier("notification_num_view", "id", "com.android.systemui"));
        if (containerType.isInstance(view) && badgeType.isInstance(source)) register((ViewGroup) view, source);
    }

    void register(ViewGroup row, View source) {
        Row state = rows.get(row);
        if (state == null || state.source.get() != source) {
            if (state != null) {
                state.cancelExpansion();
                state.invalidate();
            }
            rows.put(row, new Row(row, source));
        }
    }

    void refresh() {
        rows.forEach((row, state) -> {
            boolean restoreWidth = !enabled.getAsBoolean() && state.cancelExpansion();
            if (restoreWidth && row.isAttachedToWindow()) reflow(row);
            else update(row, state);
        });
    }

    float stableRightBound(ViewGroup row, float measured) {
        Row state = rows.get(row);
        if (state == null) return measured;
        state.measure(measured);
        View badge = state.source.get();
        if (state.carrier.get() == null || badge == null || badge.getVisibility() == View.VISIBLE
                || !row.isAttachedToWindow() || !Float.isFinite(measured) || measured <= state.right) {
            state.cancelExpansion();
            return measured;
        }
        if (measured == state.acceptedExpansion) return measured;
        // Let icons give way as soon as the capsule needs space. A brief widening
        // between animation frames must not replace the badge with app icons.
        if (state.pendingExpansion != measured) {
            state.pendingExpansion = measured;
            main.removeCallbacks(state.finishExpansion);
            main.postDelayed(state.finishExpansion, WIDTH_SETTLE_MS);
        }
        return state.right;
    }

    private void reflow(ViewGroup row) {
        try { updateState.invoke(row); }
        catch (ReflectiveOperationException | RuntimeException error) { failure.accept(error); }
    }

    private void update(ViewGroup row, Row state) {
        View carrier = null;
        float right = 0;
        try {
            if (enabled.getAsBoolean() && showingDot.getBoolean(row)) {
                int first = firstOverflow.getInt(row);
                int last = row.getChildCount() - 1;
                float start = overflowStart.getFloat(row);
                float end = (float) rightBound.invoke(row);
                // A count limit alone can also create a dot. Keep it unless width is constrained.
                if (first >= 0 && first <= last && (!forcedOverflow.getBoolean(row) || Boolean.TRUE.equals(
                        isOverflowing.invoke(row, first == last, start, end, ((int) iconSize.invoke(row)) * 1f)))) {
                    for (int i = last; end > start && i >= first; i--) {
                        View child = row.getChildAt(i);
                        if (iconType.isInstance(child) && visibleState.getInt(child) == 1) {
                            carrier = child;
                            right = end;
                            break;
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) { failure.accept(error); }
        state.setSlot(carrier, right);
    }

    Render prepare(View icon) {
        if (!(icon.getParent() instanceof ViewGroup parent)) return null;
        Row row = rows.get(parent);
        if (row == null || row.carrier.get() != icon) return null;
        View source = row.source.get();
        if (source == null || source.getVisibility() == View.VISIBLE) return null;
        try {
            int number = count.getInt(source);
            float progress = dotAmount.getFloat(icon);
            if (number <= 0 || !(progress > 0f && progress < 2f)) return null;
            int iconWidth = icon.getWidth();
            boolean rtl = parent.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float start = rtl ? parent.getWidth() - icon.getX() - iconWidth : icon.getX() - parent.getScrollX();
            // The retained layout width controls which icon owns the overflow slot.
            // The badge can use newly available space even before the layout widens.
            float actualRight = Float.isFinite(row.measuredRight) ? row.measuredRight : row.right;
            float width = Math.min(iconWidth, actualRight - start);
            if (!(width > 0) || icon.getHeight() <= 0) return null;
            Configuration current = source.getResources().getConfiguration();
            if (row.badge == null || !current.equals(row.configuration)) {
                row.badge = (View) newBadge.newInstance(source.getContext());
                row.configuration = new Configuration(current);
                row.number = 0;
            }
            if (row.number != number) {
                setText.invoke(row.badge, number);
                row.badge.measure(0, 0);
                row.badge.layout(0, 0, row.badge.getMeasuredWidth(), row.badge.getMeasuredHeight());
                row.number = number;
            }
            int badgeWidth = row.badge.getWidth(), badgeHeight = row.badge.getHeight();
            if (badgeWidth <= 0 || badgeHeight <= 0) return null;
            float surroundingScale = (float) iconScale.applyAsDouble(parent);
            float fit = Math.min(1f, Math.min(iconWidth / (surroundingScale * badgeWidth),
                    (float) icon.getHeight() / badgeHeight));
            // Keep a readable size through the transition. The native dot still fits
            // when there isn't room for the number at its normal size.
            if (fit < .5f || width + .01f < fit * surroundingScale * badgeWidth) return null;
            int color = decorColor.getInt(icon);
            float opacity = Math.min(progress, 2f - progress);
            ((Paint) backgroundPaint.get(row.badge)).setColor((color & 0x00ffffff) | (Math.round(Color.alpha(color) * opacity) << 24));
            ((Paint) textPaint.get(row.badge)).setTypeface(((Paint) textPaint.get(source)).getTypeface());
            float center = iconWidth / 2f + (width - iconWidth) / (2f * surroundingScale) * (rtl ? -1 : 1);
            return new Render(row.badge, progress, center, icon.getHeight() / 2f, fit);
        } catch (ReflectiveOperationException | RuntimeException error) {
            failure.accept(error);
            return null;
        }
    }

    record Render(View badge, float progress, float centerX, float centerY, float scale) {
        void draw(Canvas canvas) {
            int save = canvas.save();
            try {
                canvas.translate(centerX, centerY);
                canvas.scale(scale, scale);
                canvas.translate(-badge.getWidth() / 2f, -badge.getHeight() / 2f);
                badge.draw(canvas);
            } finally { canvas.restoreToCount(save); }
        }
    }

    private final class Row {
        final WeakReference<ViewGroup> owner;
        final WeakReference<View> source;
        WeakReference<View> carrier = new WeakReference<>(null);
        float right;
        float measuredRight = Float.NaN;
        float pendingExpansion = Float.NaN, acceptedExpansion = Float.NaN;
        final Runnable finishExpansion = this::expand;
        View badge;
        Configuration configuration;
        int number;

        Row(ViewGroup owner, View source) {
            this.owner = new WeakReference<>(owner);
            this.source = new WeakReference<>(source);
        }

        private void expand() {
            float candidate = pendingExpansion;
            pendingExpansion = Float.NaN;
            ViewGroup row = owner.get();
            if (Float.isNaN(candidate) || row == null || !row.isAttachedToWindow()
                    || !enabled.getAsBoolean() || rows.get(row) != this) return;
            acceptedExpansion = candidate;
            try { reflow(row); }
            finally { acceptedExpansion = Float.NaN; }
        }

        boolean cancelExpansion() {
            if (Float.isNaN(pendingExpansion)) return false;
            main.removeCallbacks(finishExpansion);
            pendingExpansion = Float.NaN;
            return true;
        }

        void measure(float nextRight) {
            if (Float.compare(measuredRight, nextRight) == 0) return;
            measuredRight = nextRight;
            invalidate();
        }

        void setSlot(View next, float nextRight) {
            if (next == null) cancelExpansion();
            View previous = carrier.get();
            if (next == previous && Float.compare(right, nextRight) == 0) return;
            if (previous != null) previous.invalidate();
            if (next != previous) {
                carrier = new WeakReference<>(next);
                if (next != null) next.invalidate();
            }
            right = nextRight;
        }

        void invalidate() {
            View icon = carrier.get();
            if (icon != null) icon.invalidate();
        }
    }
}
