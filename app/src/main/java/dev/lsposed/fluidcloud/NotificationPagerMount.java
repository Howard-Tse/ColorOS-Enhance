package dev.lsposed.fluidcloud;

import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/** Keep the live pager outside the native template's replaceable children. The native
 * row still measures and clips using its own content view and translates both on a swipe. */
final class NotificationPagerMount implements View.OnAttachStateChangeListener {
    private final FrameLayout row;
    private final View original, pages;
    private final List<View> translated;
    private int originalHeight, displayedHeight;
    private final int originalVisibility;
    private ViewGroup.LayoutParams appliedOriginalParams;
    private boolean showing, detached;

    NotificationPagerMount(FrameLayout row, View original, View pages, List<View> translated) {
        this(row, original, pages, translated, false);
    }

    NotificationPagerMount(FrameLayout row, View original, View pages, List<View> translated,
                           boolean useNativeBodySize) {
        this.row = row;
        this.original = original;
        this.pages = pages;
        this.translated = translated;
        FrameLayout.LayoutParams source = (FrameLayout.LayoutParams) original.getLayoutParams();
        originalHeight = source.height;
        originalVisibility = original.getVisibility();
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(source);
        // An opening card is measured solely by the original view, even on a recycled row.
        params.height = useNativeBodySize ? 0 : original.getHeight();
        // Only the original contributes the camera inset to FrameLayout. The pager
        // follows its actual position via Expanded.matchBody(), even after a reorder.
        // A copied first-row margin would otherwise survive the height commit in slot 2.
        if (useNativeBodySize) params.topMargin = params.bottomMargin = 0;
        pages.setVisibility(View.INVISIBLE);
        pages.setTranslationX(original.getTranslationX());
        row.addView(pages, row.indexOfChild(original) + 1, params);
        original.addOnAttachStateChangeListener(this);
        pages.addOnAttachStateChangeListener(this);
        if (!translated.contains(pages)) translated.add(pages);
    }

    boolean bound() {
        return !detached && original.getParent() == row && pages.getParent() == row;
    }

    void present(int height) {
        present(height, false);
    }

    void present(int height, boolean waitForLayout) {
        if (height <= 0 || !bound()) return;
        var params = original.getLayoutParams();
        if (params != appliedOriginalParams || params.height != displayedHeight) originalHeight = params.height;
        setHeight(original, height);
        appliedOriginalParams = original.getLayoutParams();
        setHeight(pages, height);
        displayedHeight = height;
        if (waitForLayout) showLaidOut();
        else show();
    }

    void showLaidOut() {
        if (waitingForLayout() && original.getHeight() == displayedHeight
                && pages.getHeight() == displayedHeight) show();
    }

    boolean waitingForLayout() { return !showing && displayedHeight > 0; }

    /** Lay out the pager inside the native body while the card still owns its geometry. */
    boolean layoutWithinNativeBody() {
        int width = original.getWidth(), height = original.getHeight();
        if (!bound() || displayedHeight > 0 || width <= 0 || height <= 0) return false;
        if (!pages.isLayoutRequested() && pages.getWidth() == width && pages.getHeight() == height) return true;
        pages.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        pages.layout(original.getLeft(), original.getTop(), original.getRight(), original.getBottom());
        return true;
    }

    void showWithinNativeBody() {
        if (!showing && bound() && displayedHeight == 0) show();
    }

    private void show() {
        if (!showing) {
            showing = true;
            original.setVisibility(View.INVISIBLE);
            pages.setVisibility(originalVisibility);
        }
    }

    void remove() {
        detached = true;
        original.removeOnAttachStateChangeListener(this);
        pages.removeOnAttachStateChangeListener(this);
        translated.remove(pages);
        restoreOriginal();
        if (pages.getParent() == row) row.removeView(pages);
    }

    private void restoreOriginal() {
        var params = original.getLayoutParams();
        if (appliedOriginalParams != null && params == appliedOriginalParams && params.height == displayedHeight)
            setHeight(original, originalHeight);
        appliedOriginalParams = null;
        if (showing && original.getVisibility() == View.INVISIBLE) original.setVisibility(originalVisibility);
        showing = false;
    }

    @Override public void onViewAttachedToWindow(View view) { }

    @Override public void onViewDetachedFromWindow(View view) {
        // RecyclerView may replace either child before it detaches the row.
        // The SDK can put the original template back in another holder immediately.
        if (detached) return;
        detached = true;
        restoreOriginal();
        if (view == original && pages.getParent() == row) pages.setVisibility(View.INVISIBLE);
    }

    private static void setHeight(View view, int height) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null && params.height != height) {
            params.height = height;
            view.setLayoutParams(params);
        }
    }

    static boolean settled(float position, int selected, int scrollState) {
        return scrollState == 0 && position == selected;
    }

    static int between(int first, int second, float fraction) {
        if (first <= 0 || (fraction > 0f && second <= 0)) return 0;
        return fraction == 0f ? first : Math.round(first + (second - first) * fraction);
    }

    /** Keeps the camera geometry and native material tied to the row during page replacement. */
    static final class Expanded {
        private static final WeakHashMap<View, WeakReference<Expanded>> rows = new WeakHashMap<>();
        private final View row, original;
        private ViewGroup shell;
        private int pageHeight;
        private float bodyOffset, appliedBodyY;
        private final WeakHashMap<View, Float> backgrounds = new WeakHashMap<>();
        private final WeakHashMap<GradientDrawable, Integer> strokes = new WeakHashMap<>();

        Expanded(View row, View original) {
            this.row = row;
            this.original = original;
        }

        static Expanded find(View row, View body) {
            var ref = rows.get(row);
            Expanded placement = ref == null ? null : ref.get();
            return placement != null && placement.original == body ? placement : null;
        }

        void mount(ViewGroup pages) {
            shell = pages;
            rows.put(row, new WeakReference<>(this));
        }
        boolean owns(View view) { return shell == view; }
        boolean showing() { return shell != null && shell.getVisibility() == View.VISIBLE; }
        void pageResize(int height, boolean scrolling) {
            if (height > 0 && original.getLayoutParams().height != height)
                pageHeight = scrolling ? height : 0;
        }
        boolean followsPage() {
            return pageHeight > 0 && showing() && original.getParent() == row && shell.getParent() == row
                    && original.getMeasuredHeight() == pageHeight && shell.getLayoutParams().height == pageHeight;
        }
        boolean consumePageResize() {
            boolean direct = followsPage();
            pageHeight = 0;
            return direct;
        }
        void matchBody() {
            if (shell == null) return;
            shell.setTranslationX(original.getTranslationX() + original.getLeft() - shell.getLeft());
            shell.setTranslationY(original.getTranslationY() + original.getTop() - shell.getTop());
            shell.setScaleX(original.getScaleX());
            shell.setScaleY(original.getScaleY());
            shell.setAlpha(original.getAlpha());
        }

        void keepCameraGap(int inset, Rect outline) {
            float nativeY = original.getTranslationY();
            if (nativeY == appliedBodyY) nativeY -= bodyOffset;
            bodyOffset = outline == null ? 0f : cameraOffset(inset, outline.top, row.getScaleY(),
                    original.getTop() + nativeY);
            appliedBodyY = nativeY + bodyOffset;
            if (original.getTranslationY() != appliedBodyY) original.setTranslationY(appliedBodyY);
            matchBody();
        }

        static float cameraOffset(int inset, int outlineTop, float scaleY, float nativeContentTop) {
            if (inset <= 0 || !Float.isFinite(scaleY) || scaleY <= .01f) return 0f;
            // The outline's visual top stays pinned to the camera during the morph.
            // Keep its header clear in screen pixels as the local clip and scale change.
            return Math.max(0f, outlineTop + inset / scaleY - nativeContentTop);
        }

        void useSharedMaterial(Class<?> backgroundType, Set<View> strokeHosts) {
            if (shell != null) hidePageMaterial(shell, backgroundType, strokeHosts);
        }

        private void hidePageMaterial(View node, Class<?> backgroundType, Set<View> strokeHosts) {
            if (backgroundType != null && backgroundType.isInstance(node)) {
                if (node.getAlpha() > 0f) {
                    backgrounds.put(node, node.getAlpha());
                    node.setAlpha(0f);
                }
                return;
            }
            if (strokeHosts.contains(node) && node.getForeground() instanceof GradientDrawable stroke
                    && stroke.getAlpha() > 0) {
                strokes.put(stroke, stroke.getAlpha());
                stroke.setAlpha(0);
            }
            if (node instanceof ViewGroup group)
                for (int i = 0; i < group.getChildCount(); i++) hidePageMaterial(group.getChildAt(i), backgroundType, strokeHosts);
        }

        void restoreMaterial() {
            backgrounds.forEach((view, alpha) -> { if (view.getAlpha() == 0f) view.setAlpha(alpha); });
            strokes.forEach((stroke, alpha) -> { if (stroke.getAlpha() == 0) stroke.setAlpha(alpha); });
            backgrounds.clear();
            strokes.clear();
        }

        void close() {
            keepCameraGap(0, null);
            restoreMaterial();
            shell = null;
            if (find(row, original) == this) rows.remove(row);
            row.invalidate();
        }
    }
}
