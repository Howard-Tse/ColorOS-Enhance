package dev.howard.colorosenhance.icons;

import android.graphics.RectF;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import dev.lsposed.fluidcloud.CapsuleAvoidance;

/** One frame of the HOME bar. All coordinates are local to PhoneStatusBarView. */
final class CapsuleClearance {
    static final class Band {
        private final RectF imageBounds = new RectF();
        float top, bottom;
        void reset() { top = Float.POSITIVE_INFINITY; bottom = Float.NEGATIVE_INFINITY; }
        void add(float start, float end) {
            if (end > start) {
                top = Math.min(top, start);
                bottom = Math.max(bottom, end);
            }
        }
        void include(View child, View root, float density, StatusIconPainter.Item item) {
            if (child == null || child.getHeight() <= 0 || child.getVisibility() == View.GONE) return;
            if (item != null && item.styled && item.cached != null && item.cachedHeight == child.getHeight()
                    && item.cached.main() != null) {
                part(child, root, item.cached.main());
                if (item.cached.network() != null) part(child, root, item.cached.network());
                return;
            }
            float center = (child.getHeight() + child.getPaddingTop() - child.getPaddingBottom()) / 2f;
            // ColorOS often gives the icon host the entire status bar height.
            float height = Math.min(child.getHeight(), 16 * density);
            if (child instanceof TextView text && text.getTextSize() > 0)
                height = Math.min(child.getHeight(), text.getTextSize());
            if (child instanceof ImageView image && image.getDrawable() != null
                    && !image.getDrawable().getBounds().isEmpty()) {
                imageBounds.set(image.getDrawable().getBounds());
                image.getImageMatrix().mapRect(imageBounds);
                center = image.getPaddingTop() + imageBounds.centerY();
                height = imageBounds.height();
            }
            add(y(child, root, center - height / 2), y(child, root, center + height / 2));
        }
        private void part(View child, View root, StatusIconPainter.Part part) {
            var box = part.box();
            add(y(child, root, box.y()), y(child, root, box.y() + box.height()));
        }
    }

    static float y(View child, View root, float local) {
        for (View part = child; part != root;) {
            local = part.getY() + part.getPivotY() + (local - part.getPivotY()) * part.getScaleY();
            if (!(part.getParent() instanceof View parent)) return Float.NaN;
            local -= parent.getScrollY();
            part = parent;
        }
        return local;
    }

    final Band leftRow = new Band(), rightRow = new Band(), clock = new Band(), battery = new Band();
    private float lastLeft, lastRight;
    float left, right;
    boolean seen;

    void reset() { lastLeft = lastRight = Float.NaN; }
    void begin() {
        leftRow.reset();
        rightRow.reset();
        clock.reset();
        battery.reset();
        left = Float.POSITIVE_INFINITY;
        right = Float.NEGATIVE_INFINITY;
        seen = false;
    }

    void add(RectF pill, CapsuleAvoidance rules, CapsuleAvoidance.Gaps gaps, float density, int width) {
        if (pill.isEmpty() || pill.left >= width || pill.right <= 0) return;
        seen = true;
        float vertical = gaps.vertical() * density;
        float l = rules.inset(pill.width(), pill.top, pill.bottom, leftRow.top, leftRow.bottom, vertical, density);
        float r = rules.inset(pill.width(), pill.top, pill.bottom, rightRow.top, rightRow.bottom, vertical, density);
        if (Float.isFinite(l)) left = Math.min(left, pill.left + l - gaps.left() * density);
        if (Float.isFinite(r)) right = Math.max(right, pill.right - r + gaps.right() * density);
    }

    void finish(float density) {
        // Hide immediately. A sub-dp reversal near a slot boundary should not flash the slot back.
        if (left > lastLeft && left - lastLeft < density) left = lastLeft;
        if (right < lastRight && lastRight - right < density) right = lastRight;
        lastLeft = left;
        lastRight = right;
    }
}
