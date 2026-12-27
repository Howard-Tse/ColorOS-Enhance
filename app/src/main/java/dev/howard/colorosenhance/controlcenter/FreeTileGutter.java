package dev.howard.colorosenhance.controlcenter;

import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.function.Predicate;

/**
 * Without a child under DOWN, ViewGroup stops asking onInterceptTouchEvent and
 * ColorOS starts collapsing the shade before touch slop. Keep a non-drawing
 * target behind the panel so the root arbitrates the gesture just as in a bank.
 */
@android.annotation.SuppressLint("ViewConstructor") // Bound to the live panel, never inflated.
final class FreeTileGutter extends View {
    private final FrameLayout root;
    private final View panel;
    private final Predicate<MotionEvent> accepts;

    FreeTileGutter(FrameLayout root, View panel, Predicate<MotionEvent> accepts) {
        super(root.getContext());
        this.root = root;
        this.panel = panel;
        this.accepts = accepts;
        setWillNotDraw(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(FreeTileGrid grid, boolean editing) {
        int start = grid.left + 4 * grid.cell;
        place(panel.getLeft() + start - root.getPaddingLeft(), grid.right - start,
                panel.getTop() + grid.placed.end(editing) - root.getPaddingTop());
    }

    void place(int left, int width, int height) {
        if (width <= 0 || height <= 0 || panel.getParent() != root) {
            clear();
            return;
        }
        if (getLayoutParams() instanceof FrameLayout.LayoutParams old && getParent() == root
                && old.width == width && old.height == height && old.leftMargin == left) return;
        var params = new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.START);
        params.leftMargin = left;
        if (getParent() == null) root.addView(this, root.indexOfChild(panel), params);
        else setLayoutParams(params);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        return event.getActionMasked() != MotionEvent.ACTION_DOWN || accepts.test(event);
    }

    void clear() {
        if (getParent() == root) root.removeView(this);
    }
}
