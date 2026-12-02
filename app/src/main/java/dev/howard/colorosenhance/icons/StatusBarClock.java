package dev.howard.colorosenhance.icons;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Objects;

/** Keeps the platform text format and color, and reapplies appearance after a native style update. */
final class StatusBarClock {
    record Motion(float sizeRatio, float offsetX, float offsetY, float baselineShift) {}

    private WeakReference<TextView> view = new WeakReference<>(null);
    private Method refreshWidth;
    private float baselineShift;
    private Typeface nativeFace, appliedFace;
    private int weight;
    private float nativeSize, appliedSize, nativeX, appliedX, nativeY, appliedY;

    boolean apply(TextView clock, StatusBarAppearance appearance, int nativeTextSize) {
        TextView previous = view.get();
        boolean changed = false;
        if (previous != clock) {
            if (previous != null) changed = applyCurrent(previous, StatusBarAppearance.STOCK, 0);
            view = new WeakReference<>(clock);
            refreshWidth = clock == null ? null : IconReflection.optional(clock.getClass(), "refreshWidth");
            if (clock != null) {
                nativeFace = appliedFace = clock.getTypeface();
                nativeSize = appliedSize = clock.getTextSize();
                nativeX = appliedX = clock.getTranslationX();
                nativeY = appliedY = clock.getTranslationY();
                weight = 0;
                baselineShift = 0;
            }
        }
        return clock == null ? changed : applyCurrent(clock, appearance, nativeTextSize) || changed;
    }

    private boolean applyCurrent(TextView clock, StatusBarAppearance appearance, int nativeTextSize) {
        Typeface actualFace = clock.getTypeface();
        boolean nativeFaceChanged = !Objects.equals(actualFace, appliedFace);
        if (nativeFaceChanged) nativeFace = actualFace;
        if (nativeFaceChanged || weight != appearance.clockWeight()) {
            weight = appearance.clockWeight();
            appliedFace = weight == 0 ? nativeFace
                    : Typeface.create(nativeFace, weight, nativeFace != null && nativeFace.isItalic());
            if (!Objects.equals(actualFace, appliedFace)) clock.setTypeface(appliedFace);
            appliedFace = clock.getTypeface();
        }
        float previousNativeSize = nativeSize, previousAppliedSize = appliedSize;
        float actualSize = clock.getTextSize();
        float actualX = clock.getTranslationX(), actualY = clock.getTranslationY();
        if (nativeTextSize > 0) nativeSize = nativeTextSize;
        else if (actualSize != appliedSize) nativeSize = actualSize;
        if (actualX != appliedX) nativeX = actualX;
        if (actualY != appliedY) nativeY = actualY;
        float density = clock.getResources().getDisplayMetrics().density;
        appliedSize = appearance.clockSize() == 100 ? nativeSize : nativeSize * appearance.clockSize() / 100f;
        if (nativeTextSize > 0) appliedSize = Math.round(appliedSize);
        appliedX = nativeX + appearance.clockX() * density;
        appliedY = nativeY + appearance.clockY() * density;
        if (appliedSize != actualSize) clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, appliedSize);
        boolean fontChanged = !Objects.equals(appliedFace, actualFace) || appliedSize != actualSize;
        if (fontChanged || nativeFaceChanged || previousNativeSize != nativeSize || previousAppliedSize != appliedSize)
            baselineShift = baselineShift(clock);
        if (fontChanged && refreshWidth != null) {
            try {
                refreshWidth.invoke(clock);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                // Older clocks derive their width on layout without a separate seconds cache.
                refreshWidth = null;
            }
        }
        if (appliedX != actualX) clock.setTranslationX(appliedX);
        if (appliedY != actualY) clock.setTranslationY(appliedY);
        return fontChanged || appliedX != actualX || appliedY != actualY;
    }

    Motion motion(TextView clock) {
        if (clock == null || view.get() != clock || nativeSize <= 0) return null;
        float ratio = appliedSize / nativeSize;
        float x = appliedX - nativeX, y = appliedY - nativeY;
        return ratio == 1 && x == 0 && y == 0 && baselineShift == 0
                ? null : new Motion(ratio, x, y, baselineShift);
    }

    private float baselineShift(TextView clock) {
        if (nativeSize == appliedSize && Objects.equals(nativeFace, appliedFace)) return 0;
        Paint original = new Paint(clock.getPaint());
        original.setTypeface(nativeFace);
        original.setTextSize(nativeSize);
        boolean padding = clock.getIncludeFontPadding();
        int gravity = clock.getGravity() & Gravity.VERTICAL_GRAVITY_MASK;
        return baseline(clock.getPaint().getFontMetrics(), padding, gravity)
                - baseline(original.getFontMetrics(), padding, gravity);
    }

    private static float baseline(Paint.FontMetrics metrics, boolean padding, int gravity) {
        float top = padding ? metrics.top : metrics.ascent;
        float bottom = padding ? metrics.bottom : metrics.descent;
        return switch (gravity) {
            case Gravity.CENTER_VERTICAL -> -(top + bottom) / 2;
            case Gravity.BOTTOM -> -bottom;
            default -> -top;
        };
    }
}
