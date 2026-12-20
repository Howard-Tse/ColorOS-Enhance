package dev.howard.colorosenhance.icons;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.lsposed.fluidcloud.LockCapsuleHost;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.Supplier;

/** The lock screen has its own icon instances and no application notification row.
 * Keep native holders, clipping and exclusions. Only left icons leave the end container. */
final class KeyguardIconOrder {
    private final Supplier<StatusIconConfig> config;
    private final IconVisibility visibility;
    private LockCarrierPolicy carrierPolicy = LockCarrierPolicy.DEFAULT;

    void configure(LockCarrierPolicy next) {
        if (next.equals(carrierPolicy)) return;
        carrierPolicy = next;
        invalidate();
    }
    private final Map<ViewGroup, WeakReference<Row>> roots = new WeakHashMap<>();
    private final Map<ViewGroup, WeakReference<Row>> owners = new WeakHashMap<>();
    private final Map<View, WeakReference<View>> carrierMirrors = new WeakHashMap<>();

    KeyguardIconOrder(Supplier<StatusIconConfig> config, IconVisibility visibility) {
        this.config = config;
        this.visibility = visibility;
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    private static View find(ViewGroup root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    void register(ViewGroup root) {
        register(root, find(root, "keyguard_status_bar_contents"), find(root, "keyguard_carrier_text"),
                find(root, "keyguard_status_bar_clock"), find(root, "system_prompt_view"),
                find(root, "status_icon_area"));
    }

    void register(ViewGroup root, View start, View carrier, View clock, View prompt, View iconArea) {
        if (roots.containsKey(root)) return;
        var row = new Row(root, start, carrier, clock, prompt, iconArea);
        visibility.trackDrawing(root);
        roots.put(root, new WeakReference<>(row));
        root.addOnAttachStateChangeListener(row);
        if (root.isAttachedToWindow()) row.onViewAttachedToWindow(root);
    }

    void mirror(View fake, View source) {
        if (source == null) carrierMirrors.remove(fake);
        else {
            visibility.trackDrawing(fake);
            carrierMirrors.put(fake, new WeakReference<>(source));
        }
    }

    void invalidate() {
        for (var ref : roots.values()) {
            Row row = ref.get();
            if (row != null) row.invalidate();
        }
    }

    void pixels(View view) {
        if (!(view.getParent() instanceof ViewGroup group)) return;
        var ref = owners.get(group);
        Row row = ref == null ? null : ref.get();
        if (row != null && row.left.containsKey(view)) row.root.invalidate();
    }

    IconDrawPlan.Transform transform(ViewGroup group, View child, IconDrawPlan.Transform nativeTransform) {
        var ref = owners.get(group);
        Row row = ref == null ? null : ref.get();
        if (row == null) return null;
        if (row.left.containsKey(child) || row.overflow.contains(child)) return new IconDrawPlan.Transform(0,0);
        Float dx = row.right.get(child);
        if (dx != null && nativeTransform.alpha() > 0) DiagnosticPoint.ICON_LOCK_ORDER.observed();
        return dx == null ? null : new IconDrawPlan.Transform(dx, nativeTransform.alpha());
    }

    void draw(ViewGroup root, Canvas canvas) {
        if (roots.isEmpty()) return;
        var ref = roots.get(root);
        if (ref != null) {
            Row row = ref.get();
            if (row != null) row.draw(canvas, root);
        } else if (!carrierMirrors.isEmpty()) {
            var source = carrierMirrors.get(root);
            View carrier = source == null ? null : source.get();
            if (carrier == null) return;
            for (var candidate : roots.values()) {
                Row row = candidate.get();
                if (row != null && inside(carrier, row.root)) row.draw(canvas, carrier);
            }
        }
    }

    private static boolean inside(View child, View root) {
        for (View v = child; v != null; v = v.getParent() instanceof View p ? p : null)
            if (v == root) return true;
        return false;
    }

    static Map<Integer, IconOrderPlan.Position> positions(IconOrder order, List<IconOrderPlan.Cell> cells,
                                                         float start, float leftEnd, float rightStart, float end) {
        // Never push a relocated glyph into the cutout or into the carrier.
        return IconOrderPlan.create(order, cells, new IconOrderPlan.Bounds(start, Math.max(start,leftEnd),
                Math.min(rightStart,end), end));
    }

    private final class Row implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        final ViewGroup root;
        final View start, carrier, clock, prompt, iconArea;
        final LockCarrierLabel label;
        final View battery, nativeIcons;
        final Matrix matrix = new Matrix();
        final float[] point = new float[2];
        final int[] screen = new int[2];
        final Map<View,Float> left = new IdentityHashMap<>(), right = new IdentityHashMap<>();
        final Set<View> overflow = Collections.newSetFromMap(new IdentityHashMap<>());
        private float slide, slideLimit;
        private long slideStart;
        private boolean labelChanged;
        ViewGroup group;
        long previous;
        boolean dirty = true;

        Row(ViewGroup root, View start, View carrier, View clock, View prompt, View iconArea) {
            this.root = root;
            this.start = start;
            this.carrier = carrier;
            label = carrier instanceof TextView text ? new LockCarrierLabel(text) : null;
            battery = find(root,"battery");
            nativeIcons = find(root,"statusIcons");
            this.clock = clock;
            this.prompt = prompt;
            this.iconArea = iconArea;
        }
        @Override public void onViewAttachedToWindow(View v) {
            root.getViewTreeObserver().addOnPreDrawListener(this);
            dirty = true;
        }
        @Override public void onViewDetachedFromWindow(View v) {
            if (root.getViewTreeObserver().isAlive()) root.getViewTreeObserver().removeOnPreDrawListener(this);
            if (label != null) label.reset();
            clear();
        }
        void invalidate() {
            dirty = true;
            root.invalidate();
            if (group != null) group.invalidate();
        }
        void clear() {
            slide = 0;
            labelChanged = false;
            if (group != null) {
                owners.remove(group);
                invalidate();
                group = null;
            }
            left.clear(); right.clear(); overflow.clear();
        }
        private float x(View view, float local) {
            matrix.reset();
            view.transformMatrixToGlobal(matrix);
            root.transformMatrixToLocal(matrix);
            point[0] = local; point[1] = 0;
            matrix.mapPoints(point);
            return point[0];
        }
        private float edge(View view) {
            if (view == null || !view.isShown() || view.getWidth() <= 0) return 0;
            if (view instanceof TextView text && text.getLayout() != null) {
                if (text.getText().length() == 0) return 0;
                return x(text, ShadeIconOrder.textRight(text));
            }
            return x(view,view.getWidth());
        }
        private float leftWidth(StatusIconConfig cfg, ViewGroup icons, float scale) throws ReflectiveOperationException {
            if (icons == null) return 0;
            float width = 0;
            for (int i=0; i<icons.getChildCount(); i++) {
                View child = icons.getChildAt(i);
                String slot = visibility.lockSlot(icons,child,cfg);
                if (slot == null || !cfg.order().left().contains(slot)
                        && !("volume".equals(slot) && cfg.order().left().contains("mute"))) continue;
                float fraction = cfg.keyguardFollow() && cfg.shade(child,slot) ? visibility.lockFraction() : 1;
                width += (child.getWidth()+visibility.lockPadding(child))*scale*fraction;
            }
            return width;
        }

        private float carrierLeft() {
            return carrier == null || !carrier.isShown() ? 0 : x(carrier,0);
        }

        private float nativeRightLimit() {
            float limit = root.getWidth() - root.getPaddingRight();
            if (battery != null && battery.isShown() && battery.getWidth() > 0)
                limit = Math.min(limit, x(battery,0));
            if (LockCapsuleHost.ambient(root)) return limit;
            // The outer end container can span the entire right half of the screen.
            if (nativeIcons instanceof ViewGroup icons && icons.isShown()) {
                for (int i = 0; i < icons.getChildCount(); i++) {
                    View child = icons.getChildAt(i);
                    if (child.getVisibility() == View.VISIBLE && child.getWidth() > 0
                            && child.getAlpha() > 0 && child.getTransitionAlpha() > 0)
                        limit = Math.min(limit, x(child,0));
                }
            } else if (iconArea != null && iconArea.isShown() && iconArea.getWidth() > 0) {
                limit = Math.min(limit, x(iconArea,0));
            }
            return limit;
        }

        private Rect fitCapsule(float left, float right, float gap) {
            if (!LockCapsuleHost.present(root)) return null;
            if (label != null && carrier.isShown()) {
                label.measure();
                if (label.protectedLabel(carrierPolicy))
                    left = Math.max(left, Math.max(edge(carrier), carrierLeft()+label.width()));
            }
            return LockCapsuleHost.bounds(root, (int)Math.ceil(left+gap), (int)Math.floor(right-gap));
        }

        private boolean adjustLabel(Rect bounds, float begin, float leftEnd, float iconWidth, float gap) {
            if (label == null) return false;
            boolean ambient = LockCapsuleHost.ambient(root);
            boolean animate = !ambient && root.isShown() && visibility.lockFraction() == 0;
            if (!animate) slide = 0;
            boolean changed = label.update(carrierPolicy, bounds != null, leftEnd-Math.max(begin,carrierLeft())-gap,
                    iconWidth, gap, animate);
            if (changed) labelChanged = animate && !left.isEmpty();
            return changed;
        }

        @Override public boolean onPreDraw() {
            var cfg = config.get();
            if (!root.isShown() || root.getWidth() == 0) {
                if (label != null) label.stopFade();
                if (group != null) clear();
                return true;
            }
            boolean order = cfg.ordersKeyguard() && visibility.seamless();
            var current = !order ? null : group != null && inside(group,root) ? group : visibility.lockGroup(root);
            if (current == null || current.getWidth() <= 0 || !current.isShown()) {
                if (group != null) clear();
                if (carrierPolicy.mode() <= LockCarrierPolicy.AUTO && !LockCapsuleHost.present(root)
                        && (label == null || !label.active())) return true;
                try {
                    float margin = 4 * root.getResources().getDisplayMetrics().density;
                    float begin = start == null ? root.getPaddingLeft() : x(start,start.getPaddingLeft());
                    float limit = nativeRightLimit();
                    Rect bounds = fitCapsule(Math.max(begin,Math.max(edge(clock),edge(prompt))), limit, margin);
                    return !adjustLabel(bounds, begin, bounds == null ? root.getWidth()/2f : bounds.left-margin, 0, margin);
                } catch (RuntimeException | LinkageError unavailable) {
                    if (label != null) label.reset();
                    return true;
                }
            }
            if (group != current) {
                clear();
                group = current;
                owners.put(group, new WeakReference<>(this));
                dirty = true;
            }
            try {
                float density = root.getResources().getDisplayMetrics().density;
                float gap = 4 * density;
                float fixed = Math.max(edge(clock), edge(prompt));
                float begin = start == null ? root.getPaddingLeft() : x(start,start.getPaddingLeft());
                float end = x(group,group.getWidth()-group.getPaddingRight());
                float scale = (x(group,group.getWidth()) - x(group,0)) / group.getWidth();
                if (!(scale > 0) || !Float.isFinite(end)) { clear(); return true; }
                float leftEnd = root.getWidth() * .5f - gap, rightStart = leftEnd + 2*gap;
                var insets = root.getRootWindowInsets();
                if (insets != null && insets.getDisplayCutout() != null) {
                    root.getLocationOnScreen(screen);
                    for (Rect cutout : insets.getDisplayCutout().getBoundingRects()) {
                        if (cutout.top >= screen[1]+root.getHeight() || cutout.bottom <= screen[1]) continue;
                        int center = cutout.centerX()-screen[0];
                        if (center < root.getWidth()/4) begin = Math.max(begin,cutout.right-screen[0]+gap);
                        else if (center > root.getWidth()*3/4) end = Math.min(end,cutout.left-screen[0]-gap);
                        else {
                            leftEnd = Math.min(leftEnd,cutout.left-screen[0]-gap);
                            rightStart = Math.max(rightStart,cutout.right-screen[0]+gap);
                        }
                    }
                }
                float rightLimit = battery != null && battery.isShown() && battery.getWidth() > 0
                        ? Math.min(end, x(battery,0)) : end;
                // On panoramic AOD the empty icon group collapses against the cutout.
                // Its edge is not a visible icon. Only the remaining battery limits the pill.
                if (LockCapsuleHost.ambient(root)) rightLimit = nativeRightLimit();
                Rect bounds = fitCapsule(Math.max(begin,fixed), rightLimit, gap);
                if (bounds != null) {
                    leftEnd = Math.min(leftEnd, bounds.left-gap);
                    rightStart = Math.max(rightStart, bounds.right+gap);
                }
                if (adjustLabel(bounds, begin, leftEnd, bounds == null ? 0 : leftWidth(cfg,group,scale), gap)) {
                    dirty = true;
                    return false;
                }
                float first = Math.max(fixed, label != null && label.hidden() ? 0 : edge(carrier));
                float origin = first > 0 ? Math.max(begin, first + gap) : begin;
                // A missing start-side anchor can only safely support right-side ordering.
                if (start == null && first <= 0) origin = leftEnd;
                rightStart = Math.max(rightStart,x(group,0));
                long hash = System.identityHashCode(cfg.order());
                hash = hash*31 + Float.floatToIntBits(origin);
                hash = hash*31 + Float.floatToIntBits(end);
                hash = hash*31 + Float.floatToIntBits(leftEnd);
                hash = hash*31 + Float.floatToIntBits(rightStart);
                hash = hash*31 + Float.floatToIntBits(scale);
                // ColorOS toggles the content RenderNode without relaying out the icons.
                // Re-record the root copy on both sides of that handoff.
                hash = hash*31 + Float.floatToIntBits(HomeIconOrder.nativeDrawAlpha(group,root,null));
                for (int i=0;i<group.getChildCount();i++) {
                    View child=group.getChildAt(i);
                    hash=hash*31 + System.identityHashCode(child);
                    hash=hash*31 + child.getVisibility();
                    hash=hash*31 + child.getWidth();
                    hash=hash*31 + Float.floatToIntBits(child.getX());
                    hash=hash*31 + Float.floatToIntBits(child.getAlpha());
                    hash=hash*31 + Float.floatToIntBits(child.getTransitionAlpha());
                }
                if (!dirty && previous==hash) return true;
                previous=hash;
                var cells = new ArrayList<IconOrderPlan.Cell>();
                boolean ringer = false;
                for (int i=0;i<group.getChildCount();i++) {
                    View child=group.getChildAt(i);
                    String slot=visibility.lockSlot(group,child,cfg);
                    if (slot==null) continue;
                    if ("volume".equals(slot)) ringer = true;
                    float width = child.getWidth() + visibility.lockPadding(child);
                    cells.add(new IconOrderPlan.Cell(i,slot,width*scale,
                            cfg.keyguardFollow() && cfg.shade(child,slot)));
                }
                var plan=positions(ringer ? cfg.order().ringerSlot() : cfg.order(),cells,origin,leftEnd,rightStart,end);
                float oldStart = labelChanged && !left.isEmpty() ? Collections.min(left.values()) : origin;
                left.clear(); right.clear(); overflow.clear();
                slideLimit = leftEnd;
                for (var cell : cells) {
                    View child=group.getChildAt(cell.id());
                    var position=plan.get(cell.id());
                    if (position == null) { overflow.add(child); continue; }
                    float remaining = 1 - visibility.lockFraction();
                    float slotStart = position.left() + position.compactDx() * remaining;
                    // The planner reserves no space for shade-only cells. Recheck their
                    // moving edges as the panel opens, including cells displaced by them.
                    if (bounds != null && (position.onLeft() ? slotStart + cell.width() > leftEnd + .01f
                            : slotStart + (cell.shadeOnly() ? cell.width() * remaining : 0) < rightStart - .01f)) {
                        overflow.add(child);
                        continue;
                    }
                    float target=slotStart + (visibility.lockPadding(child)>0 ? child.getPaddingLeft()*scale : 0);
                    if (position.onLeft()) {
                        left.put(child,target);
                        slideLimit = Math.min(slideLimit, leftEnd - slotStart - cell.width());
                    }
                    else right.put(child,(target-x(child,0))/scale);
                }
                if (labelChanged) {
                    labelChanged = false;
                    slide = left.isEmpty() || !android.animation.ValueAnimator.areAnimatorsEnabled() ? 0
                            : Math.max(0, Math.min(12*density,oldStart-Collections.min(left.values())));
                    slideStart = android.os.SystemClock.uptimeMillis();
                }
                group.invalidate();
                root.invalidate();
                for (View fake : carrierMirrors.keySet()) fake.invalidate();
                dirty = false;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                if (label != null) label.reset();
                clear();
            }
            return true;
        }

        void draw(Canvas canvas, View anchor) {
            if (left.isEmpty()) return;
            float offset = 0;
            if (slide > 0) {
                float remaining = Math.max(0, 1-(android.os.SystemClock.uptimeMillis()-slideStart)/160f);
                offset = Math.min(Math.max(0,slideLimit),slide*remaining*remaining);
                if (offset > 0) anchor.postInvalidateOnAnimation();
                else slide = 0;
            }
            // The lock window hides status_bar_content_container while QS draws
            // status_icon_area directly. A left glyph rides the carrier mirror
            // but must keep the same alpha chain as its peers in the icon mirror.
            ViewGroup alphaRoot = anchor != root && iconArea instanceof ViewGroup area && inside(group,area)
                    ? area : root;
            for (var entry : left.entrySet()) {
                View child = entry.getKey();
                if (child.getParent()!=group) continue;
                float alpha = HomeIconOrder.nativeDrawAlpha(child,alphaRoot,null) * visibility.overlayAlpha(child);
                if (alpha <= 0) continue;
                matrix.reset();
                child.transformMatrixToGlobal(matrix);
                root.transformMatrixToLocal(matrix);
                point[0]=point[1]=0; matrix.mapPoints(point);
                matrix.postTranslate(entry.getValue()+offset-point[0],0);
                if (anchor!=root) {
                    root.transformMatrixToGlobal(matrix);
                    anchor.transformMatrixToLocal(matrix);
                }
                int save=canvas.save();
                try {
                    canvas.concat(matrix);
                    if (visibility.reveal(child))
                        IconDrawPlan.revealFromRight(canvas,0,0,child.getWidth(),child.getHeight(),visibility.lockFraction());
                    if (alpha<1) canvas.saveLayerAlpha(0,0,child.getWidth(),child.getHeight(),Math.round(alpha*255));
                    child.draw(canvas);
                    DiagnosticPoint.ICON_LOCK_ORDER.observed();
                } finally { canvas.restoreToCount(save); }
            }
        }
    }
}
