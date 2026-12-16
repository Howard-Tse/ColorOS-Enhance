package dev.howard.colorosenhance.icons;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.lsposed.fluidcloud.StatusBarCapsuleBounds;
import dev.lsposed.fluidcloud.CapsuleAvoidance;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Repositions the existing HOME views. No reparenting, holder reindexing, or duplicate binders. */
final class HomeIconOrder {
    record Target(float x,boolean visible,boolean drawOnly){}
    private record Layout(IconOrderPlan.Bounds bounds, float fixedEnd, float notificationStart, float notificationWidth,
                          float clockGap, float notificationGap, boolean adjustBoundaries) {}
    private record Placement(Map<Integer,IconOrderPlan.Position> icons, float notificationOffset, float notificationEnd) {}
    private record Capsule(WeakReference<View> view) {
        Capsule(View view) {
            this(new WeakReference<>(view));
        }
        Rect animatedBounds(View capsule) {
            if (Boolean.TRUE.equals(IconReflection.read(capsule, "getWidthChanging"))
                    && capsule.getBackground() != null && !capsule.getBackground().getBounds().isEmpty())
                return capsule.getBackground().getBounds();
            return null;
        }
    }
    private record SideMotion(WeakReference<View> view) {
        SideMotion(View view) {
            this(new WeakReference<>(view));
        }
        float shift() {
            return IconReflection.read(view.get(), "getTransXForCoord") instanceof Number value
                    && Float.isFinite(value.floatValue()) ? value.floatValue() : 0;
        }
    }
    private static final Method TRANSIENT_COUNT = IconReflection.optional(ViewGroup.class, "getTransientViewCount");
    private static final Method TRANSIENT_VIEW = IconReflection.optional(ViewGroup.class, "getTransientView", int.class);
    private final Supplier<StatusIconConfig> config;
    private final Consumer<Throwable> failure;
    private final Map<ViewGroup,NativeIconPolicy> groups=new WeakHashMap<>();
    private final Map<ViewGroup,State> roots=new WeakHashMap<>();
    private final Map<View,WeakReference<Source>> owned=new WeakHashMap<>();
    private final Map<View,Float> notificationOffsets=new WeakHashMap<>();
    private final Map<ViewGroup,Float> notificationEdges=new WeakHashMap<>();
    private final Map<View, Float> notificationBadgeRoom = new WeakHashMap<>();
    private final Set<ViewGroup> homeNotificationRows = Collections.newSetFromMap(new WeakHashMap<>());
    private final Method updateStates;
    private Method updateNotificationStates;
    private Method notificationState;
    private java.lang.reflect.Field dotRadius;
    private final java.util.function.BiFunction<View,String,View> finder;
    private java.util.function.ToIntFunction<TextView> clockBaseline = clock -> 0;
    private Runnable pixels=()->{};
    private boolean notificationDrawing, rootDrawing;
    private java.util.function.Function<View, StatusIconPainter.Item> items = view -> null;
    private java.util.function.BooleanSupplier merged = () -> false;
    private CapsuleAvoidance avoidance = CapsuleAvoidance.DEFAULT;
    private NativeCapsuleAreas nativeAreas;
    boolean smartAvoidance() { return avoidance.mode() == CapsuleAvoidance.SMART; }
    void avoidance(CapsuleAvoidance next, NativeCapsuleAreas bridge) {
        if (avoidance.equals(next) && nativeAreas == bridge) return;
        avoidance = next;
        nativeAreas = bridge;
        if (bridge != null) bridge.configure(next.mode());
        for (State state : new ArrayList<>(roots.values())) {
            state.clearance.reset();
            View bar = state.root.get();
            if (bar != null && !next.protect()) StatusBarCapsuleBounds.protect(bar, null);
        }
        refresh();
    }
    void styles(java.util.function.Function<View, StatusIconPainter.Item> lookup, java.util.function.BooleanSupplier merge) {
        items = lookup;
        merged = merge;
    }
    boolean placesIcons() { return config.get().placesSystemIcons() || merged.getAsBoolean(); }
    boolean styled(View view) {
        var item = items.apply(view);
        return item != null && item.styled;
    }
    HomeIconOrder(Supplier<StatusIconConfig> config,Method updateStates,Consumer<Throwable> failure){
        this(config,updateStates,failure,HomeIconOrder::nativeFind);
    }
    HomeIconOrder(Supplier<StatusIconConfig> config,Method updateStates,Consumer<Throwable> failure,java.util.function.BiFunction<View,String,View> finder){
        this.config=config;this.updateStates=updateStates;this.failure=failure;this.finder=finder;
    }
    private Consumer<View> drawTarget = view -> {};
    void drawTargets(Consumer<View> register) { drawTarget = register; }
    void root(ViewGroup root){
        drawTarget.accept(root);
        if(roots.containsKey(root))return;State state=new State(root);roots.put(root,state);
        root.addOnAttachStateChangeListener(state);
        if(root.isAttachedToWindow())state.attach();
    }
    void group(ViewGroup group,NativeIconPolicy policy){groups.put(group,policy);for(State state:roots.values()){state.dirty=true;state.failed=false;}}
    void pixels(Runnable changed){pixels=changed;}
    boolean tracksNotification(ViewGroup parent, View child) {
        return homeNotificationRows.contains(parent) || notificationOffsets.containsKey(child)
                || notificationBadgeRoom.containsKey(child) || notificationEdges.containsKey(parent);
    }
    void clockBaseline(java.util.function.ToIntFunction<TextView> baseline){clockBaseline=baseline;}
    boolean hasCustomClock() {
        StatusBarAppearance appearance = config.get().homeAppearance();
        return appearance.clockSize() != 100 || appearance.clockWeight() != 0
                || appearance.clockX() != 0 || appearance.clockY() != 0;
    }
    boolean isHomeClock(TextView clock) {
        for (State state : roots.values()) {
            View root = state.root.get();
            if (root == null || !descendant(clock, root)) continue;
            TextView known = state.clockText.get();
            return known == null || known == clock;
        }
        return false;
    }
    StatusBarClock.Motion clockMotion(View mirrorSource) {
        if (mirrorSource == null) return null;
        for (State state : roots.values()) {
            TextView text = state.clockText.get();
            // The firmware draws the wrapper. Its child retains the clock's configured translations.
            if (mirrorSource == state.clock.get() && text != mirrorSource && descendant(text, mirrorSource))
                return state.clockStyle.motion(text);
        }
        return null;
    }
    void notificationDrawing(boolean available){notificationDrawing=available;}
    float notificationOffset(View view){return notificationOffsets.getOrDefault(view,0f);}
    private boolean positionNotification(View view,float offset){
        if(view==null)return false;
        float before=notificationOffset(view);
        if(before==offset)return false;
        if(offset==0)notificationOffsets.remove(view);else notificationOffsets.put(view,offset);
        if(view.getParent() instanceof View parent)parent.invalidate();
        return true;
    }
    void notificationReflow(Method update) { updateNotificationStates = update; }
    void notificationDot(Method state, java.lang.reflect.Field radius) {
        notificationState = state;
        dotRadius = radius;
    }
    int notificationWidth(ViewGroup parent, int nativeWidth) {
        Float edge = notificationEdges.get(parent);
        if (edge == null) return nativeWidth;
        return Math.max(0, Math.min(nativeWidth, (int) (edge - notificationOverhang(parent))));
    }
    private float notificationOverhang(ViewGroup parent) {
        return parent.getChildCount() == 0 ? 0
                : parent.getChildAt(0).getWidth() * Math.max(0, notificationScale(parent) - 1) / 2;
    }
    float notificationClip(ViewGroup parent) {
        return notificationEdges.getOrDefault(parent, Float.POSITIVE_INFINITY);
    }
    float notificationScale(ViewGroup parent) {
        int percent = config.get().homeAppearance().notificationSize();
        return percent != 100 && homeNotificationRows.contains(parent) ? percent / 100f : 1;
    }
    boolean notificationFits(ViewGroup parent, View child) {
        Float badgeRoom = notificationBadgeRoom.get(child);
        if (badgeRoom != null && (badgeRoom <= 0 || child.getWidth() > badgeRoom + .5f)) return false;
        Float edge = notificationEdges.get(parent);
        if (edge == null || notificationGlyphFits(parent, child)) return true;
        if (edge <= 0) return false;
        float center = child.getX() + child.getWidth() / 2f - parent.getScrollX();
        float scale = notificationScale(parent);
        try {
            return notificationState != null && notificationState.getDeclaringClass().isInstance(child)
                    && (int) notificationState.invoke(child) == 1
                    && center + dotRadius.getInt(child) * scale <= edge + .5f;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return false;
        }
    }
    boolean notificationGlyphFits(ViewGroup parent, View child) {
        Float edge = notificationEdges.get(parent);
        return edge == null || edge > 0 && child.getX() - parent.getScrollX()
                + child.getWidth() * (1 + notificationScale(parent)) / 2 <= edge + .5f;
    }
    private boolean positionNotificationEdge(ViewGroup parent, float edge) {
        if (parent == null) return false;
        Float width = Float.isFinite(edge) ? (float) Math.max(0, (int) edge) : null;
        Float previous = width == null ? notificationEdges.remove(parent) : notificationEdges.put(parent, width);
        if (Objects.equals(previous, width)) return false;
        if (updateNotificationStates != null) try {
            updateNotificationStates.invoke(parent);
        } catch (ReflectiveOperationException | RuntimeException error) {
            failure.accept(error);
        }
        // A descendant display list may also be used by the native notification mirror.
        parent.invalidate();
        return true;
    }
    private boolean positionBadge(View badge, float room) {
        if (badge == null) return false;
        Float next = Float.isFinite(room) ? (float) Math.max(0, (int) room) : null;
        Float previous = next == null ? notificationBadgeRoom.remove(badge) : notificationBadgeRoom.put(badge, next);
        if (Objects.equals(previous, next)) return false;
        if (badge.getParent() instanceof View parent) parent.invalidate();
        return true;
    }
    void refresh(){for(State state:new ArrayList<>(roots.values())){state.dirty=true;state.update();}}
    private boolean enabled(){
        StatusIconConfig settings = config.get();
        return settings.placesSystemIcons() || merged.getAsBoolean() || settings.homeAppearance().adjustsLeftBoundaries();
    }
    Target target(View view){
        if(!placesIcons())return null;
        Source source=source(view);if(source==null)return null;
        State state=source.owner.get();if(state==null||!state.active)return null;
        if(state.dirty || state.geometryPending)state.prepare();
        if(!state.active || !source.eligible)return null;
        IconOrderPlan.Position position=state.plan.get(source.id);
        if(position==null)return new Target(0,false,false);
        ViewGroup root=state.root.get();
        if(root==null || !(view.getParent() instanceof View parent))return null;
        return new Target(position.left()+position.compactDx()+source.leading-origin(parent,root),true,
                position.onLeft() && notificationDrawing);
    }
    Float offset(View view,float fraction){
        if (!placesIcons()) return null;
        Source source=source(view);if(source==null)return null;
        State state=source.owner.get();if(state==null||!state.active)return null;
        float p=Float.isFinite(fraction)?Math.max(0,Math.min(1,fraction)):0;
        var position=state.plan.get(source.id);View child=source.view.get();ViewGroup root=state.root.get();
        if(position==null || child==null || root==null)return 0f;
        float desired = position.left() + position.compactDx() * (1 - p) + source.leading;
        if (position.onLeft() && child.getParent() instanceof View parent) {
            View right = state.rightMotion.view().get();
            float drawn = visualOrigin(child, root, 0)
                    + (right == null ? 0 : state.rightCoord * scaleWithin(right, root));
            return scaledDelta(leftTarget(state, root, desired), drawn, scaleWithin(parent, root));
        }
        float current=origin(child,root);
        if(!Float.isFinite(current))return 0f;
        // Native X animators can still be moving from the previous order/width. Draw
        // at the single presentation target instead of adding compaction a second time.
        return desired-current;
    }

    /** Screen-space offset before the OEM right-side canvas translation, for shade interpolation. */
    float shadeDepartureOffset(View child, float defaultOffset) {
        Source source = source(child);
        State state = source == null ? null : source.owner.get();
        var position = state == null ? null : state.plan.get(source.id);
        View root = state == null ? null : state.root.get();
        if (position == null || !position.onLeft() || root == null || !(child.getParent() instanceof View parent))
            return defaultOffset;
        return scaledDelta(leftTarget(state, root, position.left() + position.compactDx() + source.leading),
                visualOrigin(child, root, 0), scaleWithin(parent, root));
    }

    boolean overflowedOnLeft(View child) {
        Source source = source(child);
        State state = source == null ? null : source.owner.get();
        return state != null && state.active && source.eligible && !state.plan.containsKey(source.id)
                && state.lastOrder != null && state.lastOrder.onLeft(source.slot);
    }

    int tintOffset(View child) {
        Source source = source(child);
        State state = source == null ? null : source.owner.get();
        View root = state == null ? null : state.root.get();
        var position = state == null || !state.active ? null : state.plan.get(source.id);
        if (root == null || position == null || !position.onLeft()) return 0;
        return Math.round(leftTarget(state, root, position.left() + position.compactDx() + source.leading)
                - visualOrigin(child, root, 0));
    }

    private static float leftTarget(State state, View root, float target) {
        View left = state.leftMotion.view().get();
        if (left == null) return target;
        return visualOrigin(left, root, target - origin(left, root) + state.leftCoord);
    }

    private static float scaledDelta(float desired, float actual, float scale) {
        return Float.isFinite(desired) && Float.isFinite(actual) && scale > .001f ? (desired - actual) / scale : 0;
    }
    Float alpha(View view){
        if (!placesIcons()) return null;
        Source source=source(view);if(source==null||!source.eligible)return null;
        State state=source.owner.get();return state==null||!state.active?null:state.plan.containsKey(source.id)?1f:0f;
    }
    boolean onLeft(View view) {
        Source source = source(view);
        State state = source == null ? null : source.owner.get();
        var position = state == null || !state.active ? null : state.plan.get(source.id);
        return position != null && position.onLeft();
    }
    void rootDrawing(boolean available) { rootDrawing = available; }
    boolean drawnAtRoot(View view) { return rootDrawing && notificationDrawing && onLeft(view); }

    void invalidateRoot(View view) {
        Source source = source(view);
        State state = source == null ? null : source.owner.get();
        View root = state == null ? null : state.root.get();
        if (root != null) root.invalidate();
    }

    void invalidateLeftPresentation() {
        if (!rootDrawing || !notificationDrawing) return;
        for (State state : roots.values()) {
            ViewGroup root = state.root.get();
            if (root == null || !state.active) continue;
            for (var position : state.plan.values()) {
                if (position.onLeft()) {
                    root.invalidate();
                    break;
                }
            }
        }
    }

    void drawAtRoot(ViewGroup root, Canvas canvas, float fraction,
                    java.util.function.Function<View, Float> policyAlpha) {
        if (!rootDrawing || !notificationDrawing) return;
        State state = roots.get(root);
        if (state == null || !state.active || !enabled()) return;
        for (Source source : state.sources) {
            var position = state.plan.get(source.id);
            View child = source.view.get();
            if (position == null || !position.onLeft() || child == null || !source.eligible) continue;
            float alpha = nativeDrawAlpha(child, root, state.privacyFadeTarget()) * policyAlpha.apply(child);
            if (alpha < 1f / 255f) continue;
            float target = leftTarget(state, root,
                    position.left() + position.compactDx() * (1 - fraction) + source.leading);
            float dx = target - visualOrigin(child, root, 0);
            if (!Float.isFinite(dx)) continue;
            Matrix matrix = state.rootDrawMatrix;
            matrix.reset();
            child.transformMatrixToGlobal(matrix);
            root.transformMatrixToLocal(matrix);
            matrix.postTranslate(dx, 0);
            int saved = canvas.save();
            try {
                canvas.concat(matrix);
                if (config.get().reveals(child,source.slot))
                    IconDrawPlan.revealFromRight(canvas, 0, 0, child.getWidth(), child.getHeight(), fraction);
                if (alpha < 1) canvas.saveLayerAlpha(0, 0, child.getWidth(), child.getHeight(), Math.round(alpha * 255));
                child.draw(canvas);
            } finally {
                canvas.restoreToCount(saved);
            }
        }
    }

    static float nativeDrawAlpha(View child, ViewGroup root, View rightPrivacyFade) {
        float alpha = 1;
        for (View part = child; part != root; part = part.getParent() instanceof View parent ? parent : null) {
            if (part == null || part.getVisibility() != View.VISIBLE) return 0;
            alpha *= part.getTransitionAlpha();
            if (part != rightPrivacyFade) alpha *= part.getAlpha();
        }
        // The root's own visibility and alpha are applied by the framework.
        return alpha;
    }

    void privacyEventAlpha(View target, float alpha) {
        for (State state : roots.values()) {
            if (target != state.rightSide.get()) continue;
            state.rightPrivacyFading = alpha < 1;
            View root = state.root.get();
            if (root != null && state.active) root.invalidate();
        }
    }

    Float mirroredOffset(View view,float fraction){
        for(View part=view;part!=null;part=part.getParent() instanceof View parent?parent:null){
            Float offset=offset(part,fraction);if(offset!=null)return offset;
        }
        return null;
    }
    boolean containsOrderedGroup(View branch){
        if(!enabled())return false;
        for(State state:roots.values())if(state.active)for(ViewGroup group:state.nativeGroups)
            if(descendant(group,branch))return true;
        return false;
    }
    String slot(View view){
        Source source=source(view);
        return source==null || !source.eligible ? null : source.slot;
    }
    private Source source(View view){var reference=owned.get(view);return reference==null?null:reference.get();}
    private static final class Source {
        final WeakReference<View> view;
        final WeakReference<State> owner;
        final int id;
        final String slot;
        final Method visible,blocked;
        boolean eligible;
        StatusIconPainter.Item item;
        void present(boolean single) {
            View child = view.get();
            if (item != null && child != null) item.single(child, single);
        }
        float leading,lastOffset=Float.NaN;
        float lastRootAlpha;
        Source(View view,State state,int id,String slot)throws ReflectiveOperationException{
            this.view=new WeakReference<>(view);owner=new WeakReference<>(state);this.id=id;this.slot=slot;
            visible=IconReflection.method(view.getClass(),"isIconVisible");
            blocked=IconReflection.method(view.getClass(),"isIconBlocked");
        }
    }
    private final class State implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener,ViewTreeObserver.OnGlobalLayoutListener {
        final WeakReference<ViewGroup> root;
        final Matrix rootDrawMatrix = new Matrix();
        final StatusBarClock clockStyle = new StatusBarClock();
        final List<Source> sources=new ArrayList<>();
        // Global layout also runs on every frame of a panel transition.
        // Compare the actual child identities, including same-size replacements,
        // before resolving the OEM slots, clock and capsule hierarchy again.
        final ArrayList<WeakReference<View>> hierarchy = new ArrayList<>();
        final ArrayList<Integer> childCounts = new ArrayList<>();
        int scanIndex;
        boolean sameHierarchy(View node) {
            int index = scanIndex++;
            if (index >= hierarchy.size() || hierarchy.get(index).get() != node) return false;
            if (node instanceof ViewGroup group) {
                if (group.getChildCount() != childCounts.get(index)) return false;
                for (int i = 0; i < group.getChildCount(); i++)
                    if (!sameHierarchy(group.getChildAt(i))) return false;
            }
            return true;
        }
        void rememberHierarchy(View node) {
            hierarchy.add(new WeakReference<>(node));
            childCounts.add(node instanceof ViewGroup group ? group.getChildCount() : 0);
            if (node instanceof ViewGroup group)
                for (int i = 0; i < group.getChildCount(); i++) rememberHierarchy(group.getChildAt(i));
        }
        final Map<ViewGroup,boolean[]> clips=new WeakHashMap<>();
        final Set<ViewGroup> nativeGroups=Collections.newSetFromMap(new WeakHashMap<>());
        Map<Integer,IconOrderPlan.Position> plan=Map.of();
        Map<Integer,IconOrderPlan.Position> appliedPlan=Map.of();
        List<IconOrderPlan.Cell> lastCells=List.of();
        Layout lastLayout;
        IconOrder lastOrder;
        float notificationShift, notificationEnd = Float.POSITIVE_INFINITY;
        boolean active,dirty=true,geometryPending,attached,applying,failed;
        int nextId;
        final List<Capsule> capsules = new ArrayList<>();
        final RectF presentedCapsule = new RectF();
        final CapsuleClearance clearance = new CapsuleClearance();
        WeakReference<View> battery = new WeakReference<>(null);
        final int[] statusBarLocation = new int[2];
        WeakReference<View> leftSide=new WeakReference<>(null),rightSide=new WeakReference<>(null);
        boolean rightPrivacyFading;
        SideMotion leftMotion = new SideMotion((View)null), rightMotion = new SideMotion((View)null);
        float leftCoord, rightCoord;
        WeakReference<View> notifications=new WeakReference<>(null),clock=new WeakReference<>(null);
        WeakReference<View> notificationBadge = new WeakReference<>(null);
        WeakReference<ViewGroup> notificationIcons = new WeakReference<>(null);
        WeakReference<TextView> clockText = new WeakReference<>(null);
        int nativeClockTextSize;
        int appliedNotificationSize = 100;
        boolean independentNotifications;
        State(ViewGroup root){this.root=new WeakReference<>(root);}
        View privacyFadeTarget() { return rightPrivacyFading ? rightSide.get() : null; }
        void attach(){
            ViewGroup view=root.get();if(view==null||attached)return;attached=true;
            view.getViewTreeObserver().addOnPreDrawListener(this);view.getViewTreeObserver().addOnGlobalLayoutListener(this);dirty=true;
        }
        @Override public void onViewAttachedToWindow(View view){attach();}
        @Override public void onViewDetachedFromWindow(View view){
            attached=false;if(view.getViewTreeObserver().isAlive()){view.getViewTreeObserver().removeOnPreDrawListener(this);view.getViewTreeObserver().removeOnGlobalLayoutListener(this);}
            clockStyle.apply(null, StatusBarAppearance.STOCK, 0);
            homeNotificationRows.remove(notificationIcons.get());
            clearAvoidance(view);
            release();
        }
        void clearAvoidance(View view) {
            clearance.reset();
            StatusBarCapsuleBounds.protect(view, null);
            if (nativeAreas != null) nativeAreas.frame(view.getRootView(), 0, 0, false);
        }
        @Override public void onGlobalLayout(){
            // The native animation hook may ask for positions before pre-draw,
            // even when the capsule moved without replacing a single View.
            geometryPending = true;
            if (dirty) return;
            ViewGroup view = root.get();
            scanIndex = 0;
            dirty = view == null || !sameHierarchy(view) || scanIndex != hierarchy.size();
            if (!dirty) nativeClockTextSize = clockBaseline.applyAsInt(clockText.get());
        }
        @Override public boolean onPreDraw(){update();return true;}
        void update(){
            if(applying)return;
            ViewGroup view=root.get();if(view==null)return;
            try{
                StatusBarAppearance appearance = config.get().homeAppearance();
                if (!appearance.equals(StatusBarAppearance.STOCK) && dirty) rebuild(view);
                boolean clockChanged = clockStyle.apply(appearance.equals(StatusBarAppearance.STOCK) ? null : clockText.get(),
                        appearance, nativeClockTextSize);
                if (clockChanged || appliedNotificationSize != appearance.notificationSize()) {
                    appliedNotificationSize = appearance.notificationSize();
                    ViewGroup row = notificationIcons.get();
                    if (row != null) row.invalidate();
                    view.invalidate();
                    pixels.run();
                }
                if(!enabled() || failed){
                    if(active)release();
                    // A stock bar keeps its native ordering and animations. Only publish the revised area.
                    if (!failed && smartAvoidance() && view.getWidth() > 0) {
                        if (dirty) rebuild(view);
                        View side = rightSide.get();
                        if (side == null || leftSide.get() == null) clearAvoidance(view);
                        else projectCapsules(view, rightEnd(view, side),
                                avoidance.protect() ? clockTextEnd(clockText.get(), view) : Float.NaN);
                    }
                    return;
                }
                boolean entering=!active;
                var previous=appliedPlan;prepare();if(!active)return;
                ViewGroup icons = notificationIcons.get();
                View badge = notificationBadge.get();
                boolean moved=positionNotification(notifications.get(),notificationShift) || !previous.equals(plan);
                if (badge != null) moved |= positionBadge(badge, notificationRoom(badge, view));
                if (icons != null) {
                    float nativeEnd = lastLayout.notificationStart() + lastLayout.notificationWidth() + notificationOverhang(icons);
                    float room = nativeEnd <= notificationEnd ? Float.POSITIVE_INFINITY : notificationRoom(icons, view);
                    moved |= positionNotificationEdge(icons, room);
                }
                if(!previous.equals(plan)){
                    if(android.util.Log.isLoggable("COSIconOrder",android.util.Log.DEBUG)){
                        var positions=new ArrayList<String>();
                        for(Source source:sources){var target=plan.get(source.id);if(target!=null)positions.add(source.slot+"="+Math.round(target.left()+target.compactDx())+(target.onLeft()?"L":"R"));}
                        android.util.Log.d("COSIconOrder","width="+view.getWidth()+" "+positions);
                    }
                    if (entering || nativePlacementChanged(previous, plan)) {
                        // The HOME bar is about to leave the screen. Recover a left
                        // slot in this pass instead of waiting for the native add fade.
                        boolean restoreDuringLock = StatusBarCapsuleBounds.isLockExit(view)
                                && plan.entrySet().stream().anyMatch(entry -> entry.getValue().onLeft()
                                        && !previous.containsKey(entry.getKey()));
                        updateNative(entering || restoreDuringLock);
                    }
                    appliedPlan=plan;
                }
                if (!plan.isEmpty() && lastOrder != null && !lastOrder.equals(IconOrder.EMPTY)) {
                    DiagnosticPoint.ICON_HOME_ORDER.observed();
                    DiagnosticPoint.ICONS.observed();
                }
                boolean rootAlphaChanged = false;
                for(Source source:sources){
                    View child = source.view.get();
                    Float offset=HomeIconOrder.this.offset(child,0);
                    float value=offset==null?0:offset;
                    if(Float.compare(value,source.lastOffset)!=0){source.lastOffset=value;moved=true;}
                    if (rootDrawing && notificationDrawing) {
                        var position = plan.get(source.id);
                        float alpha = child != null && source.eligible && position != null && position.onLeft()
                                ? nativeDrawAlpha(child, view, privacyFadeTarget()) : 0;
                        if (Float.compare(alpha, source.lastRootAlpha) != 0) {
                            source.lastRootAlpha = alpha;
                            rootAlphaChanged = true;
                        }
                    }
                }
                // A native view can update its RenderNode alpha without re-recording
                // the root display list that contains our relocated glyph.
                if (moved || rootAlphaChanged) view.invalidate();
                if (moved) pixels.run();
            }catch(ReflectiveOperationException|RuntimeException error){failed=true;clearAvoidance(view);release();failure.accept(error);}
        }
        private boolean nativePlacementChanged(Map<Integer, IconOrderPlan.Position> before,
                                               Map<Integer, IconOrderPlan.Position> after) {
            if (!notificationDrawing || !before.keySet().equals(after.keySet())) return true;
            for (var entry : after.entrySet()) {
                var old = before.get(entry.getKey());
                var next = entry.getValue();
                if (!old.equals(next) && (!old.onLeft() || !next.onLeft())) return true;
            }
            return false;
        }
        private float notificationRoom(View child, View root) {
            if (notificationEnd == Float.NEGATIVE_INFINITY) return 0;
            return notificationEnd - origin(child, root);
        }
        void prepare(){
            ViewGroup view=root.get();if(view==null||view.getWidth()<=0)return;
            geometryPending = false;
            if(dirty)rebuild(view);
            StatusIconConfig settings = config.get();
            StatusBarAppearance appearance = settings.homeAppearance();
            boolean placeSystem = settings.placesSystemIcons() || merged.getAsBoolean();
            if (placeSystem && nativeGroups.isEmpty()) return;
            if (placeSystem) for(ViewGroup group:nativeGroups)if(!groups.get(group).known()){release();dirty=false;return;}
            active=true;
            leftCoord = leftMotion.shift();
            rightCoord = rightMotion.shift();
            List<IconOrderPlan.Cell> cells=new ArrayList<>();
            for(Source source:sources){
                View child=source.view.get();source.eligible=false;
                // OEM capsule avoidance can set an otherwise active icon INVISIBLE in
                // its original right-side cell. Its logical slot and width still exist.
                if(child==null||child.getWidth()<=0||child.getVisibility()==View.GONE)continue;
                try{
                    NativeIconPolicy policy=groups.get(child.getParent());
                    source.eligible=policy!=null&&policy.allows(source.slot)&&!settings.hidden(child,source.slot,"HOME")&&Boolean.TRUE.equals(source.visible.invoke(child))
                            &&!Boolean.TRUE.equals(source.blocked.invoke(child));
                }catch(ReflectiveOperationException|RuntimeException missing){source.eligible=false;}
                if(!source.eligible || !placeSystem)continue;
                float gap = appearance.iconGap() * child.getResources().getDisplayMetrics().density;
                source.item = items.apply(child);
                boolean styled = source.item != null && source.item.styled;
                // Replacement widths already include the configured side insets.
                float padding = Math.max(0, (styled ? 0 : child.getPaddingStart() + child.getPaddingEnd()) + gap);
                source.leading = styled ? 0 : Math.min(child.getPaddingStart(), padding);
                float width = child.getWidth() + padding;
                var fit = styled && child.getWidth() == source.item.lastWidth ? source.item.fit : null;
                if (fit != null && padding > 0)
                    fit = new IconOrderPlan.NetworkFit(fit.fullMin()+padding, fit.single()+padding, fit.singleMin()+padding);
                cells.add(new IconOrderPlan.Cell(source.id, source.slot, width, settings.shade(child,source.slot),
                        source.leading + child.getWidth(), fit));
            }
            var layout=layout(view);if(layout==null){failed=true;release();failure.accept(new IllegalStateException("Native status bar side containers unavailable"));return;}
            IconOrder order=settings.homeOrder();
            if (order.left().contains("mute") || order.right().contains("mute")) {
                List<String> available=cells.stream().map(IconOrderPlan.Cell::slot).toList();
                if(StatusIconCatalog.usesColorOsRingerSlot(available) && !available.contains("mute"))order=order.ringerSlot();
            }
            if(!cells.equals(lastCells)||!layout.equals(lastLayout)||!order.equals(lastOrder)){
                var placement=place(order,cells,layout);
                plan=placement.icons();notificationShift=placement.notificationOffset();
                notificationEnd=placement.notificationEnd();
                lastCells=List.copyOf(cells);lastLayout=layout;lastOrder=order;
            }
            if(notificationShift!=0)relax(notifications.get(),view);
            for (Source source : sources) {
                if (source.item != null) {
                    var position = plan.get(source.id);
                    source.present(position != null && position.single());
                }
                if (source.eligible) relax(source.view.get(),view);
            }
        }
        Map<View,Source> rebuilding;
        void rebuild(ViewGroup view){
            rebuilding=new IdentityHashMap<>();
            for(Source source:sources){View child=source.view.get();if(child!=null)rebuilding.put(child,source);}
            sources.clear();nativeGroups.clear();
            try{
                for(var entry:new ArrayList<>(groups.entrySet())){
                    ViewGroup group=entry.getKey();if(!descendant(group,view))continue;nativeGroups.add(group);
                    for(int i=0;i<group.getChildCount();i++){
                        View child=group.getChildAt(i);Object slot=IconReflection.read(child,"getSlot");
                        if(slot instanceof String name&&StatusIconConfig.validSlot(name)&&IconOrder.systemSlot(name))add(child,name);
                    }
                }
                View tagScope=view.findViewWithTag("status_bar_contents");
                View notification=(tagScope==null?view:tagScope).findViewWithTag("notification_icon_area");
                if(notification==null)notification=find(view,"notification_icon_area");
                independentNotifications=notification!=null;
                if(notification==null)notification=find(view,"status_bar_start_side_content_for_fake");
                View previousNotification=notifications.get();
                if(previousNotification!=notification && positionNotification(previousNotification,0))pixels.run();
                notifications=new WeakReference<>(notification);
                if (notification != null && notification.getParent() instanceof View parent) drawTarget.accept(parent);
                ViewGroup previousIcons = notificationIcons.get();
                ViewGroup icons = findType(notification, "NotificationIconContainer") instanceof ViewGroup group ? group : null;
                if (previousIcons != icons) {
                    homeNotificationRows.remove(previousIcons);
                    if (positionNotificationEdge(previousIcons, Float.POSITIVE_INFINITY)) pixels.run();
                }
                if (icons != null) {
                    drawTarget.accept(icons);
                    homeNotificationRows.add(icons);
                }
                notificationIcons = new WeakReference<>(icons);
                View badge = findType(notification, "NotificationBadgeView");
                View previousBadge = notificationBadge.get();
                if (previousBadge != badge && positionBadge(previousBadge, Float.POSITIVE_INFINITY)) pixels.run();
                notificationBadge = new WeakReference<>(badge);
                if (badge != null && badge.getParent() instanceof View parent) drawTarget.accept(parent);
                View nativeClock = find(view, "clock");
                View clockView = find(view, "clock_for_fake");
                if (clockView == null) clockView = nativeClock;
                clock = new WeakReference<>(clockView);
                clockText = new WeakReference<>(nativeClock instanceof TextView text ? text
                        : clockView instanceof TextView text ? text : null);
                nativeClockTextSize = clockBaseline.applyAsInt(clockText.get());
                leftSide=new WeakReference<>(find(view,"status_bar_start_side_container"));
                View right = find(view,"status_bar_end_side_container");
                battery = new WeakReference<>(find(view, "battery"));
                if (right != rightSide.get()) rightPrivacyFading = false;
                rightSide=new WeakReference<>(right);
                leftMotion = new SideMotion(findType(leftSide.get(), "StartSideExceptHeadsUpLayout"));
                rightMotion = new SideMotion(findType(rightSide.get(), "EndSideContentLayout"));
                capsules.clear();
                collectCapsuleViews(view,capsules);
                hierarchy.clear();
                childCounts.clear();
                rememberHierarchy(view);
                dirty=false;
            }catch(ReflectiveOperationException error){throw new IllegalStateException("Native icon source",error);}
            finally{
                for(Source removed:rebuilding.values()){
                    removed.present(false);
                    View child=removed.view.get();if(child!=null)owned.remove(child);
                }
                rebuilding=null;
            }
        }
        Source add(View child,String slot)throws ReflectiveOperationException{
            Source source=rebuilding.remove(child);
            if(source==null || !source.slot.equals(slot))source=new Source(child,this,nextId++,slot);
            sources.add(source);owned.put(child,new WeakReference<>(source));
            return source;
        }
        void updateNative(boolean atomic)throws ReflectiveOperationException{
            applying=true;
            try{for(ViewGroup group:new ArrayList<>(nativeGroups)){
                java.lang.reflect.Field animation=null;boolean previous=false;
                if(atomic)try{
                    for(Class<?> type=group.getClass();type!=null;type=type.getSuperclass())try{
                        animation=type.getDeclaredField("mIsEnableAnimation");animation.setAccessible(true);break;
                    }catch(NoSuchFieldException absent){ }
                    if(animation!=null){previous=animation.getBoolean(group);animation.setBoolean(group,false);}
                }catch(IllegalAccessException unavailable){animation=null;}
                try{updateStates.invoke(group);}
                finally{if(animation!=null)animation.setBoolean(group,previous);}
            }}finally{applying=false;}
        }
        float rightEnd(ViewGroup view, View right) {
            float end=origin(right,view)+right.getWidth()-right.getPaddingRight();
            // The native status icon container ends before the independent battery cluster.
            float groupEnd=Float.NEGATIVE_INFINITY;
            for(ViewGroup group:nativeGroups)if(group.getWidth()>0 && descendant(group,right))
                groupEnd=Math.max(groupEnd,origin(group,view)+group.getWidth()-group.getPaddingRight());
            return Float.isFinite(groupEnd) ? Math.min(end,groupEnd) : end;
        }
        Layout layout(ViewGroup view){
            View left=leftSide.get(),right=rightSide.get();
            if(left==null||right==null)return null;
            float start=origin(left,view)+left.getPaddingLeft(),end=rightEnd(view,right);
            float gap=4*view.getResources().getDisplayMetrics().density;
            float centerLeft=view.getWidth()/2f-gap,centerRight=view.getWidth()/2f+gap;
            var insets=view.getRootWindowInsets();
            if(insets!=null&&insets.getDisplayCutout()!=null)for(Rect cutout:insets.getDisplayCutout().getBoundingRects())
                if(cutout.top<view.getHeight()&&cutout.centerX()>view.getWidth()/4&&cutout.centerX()<view.getWidth()*3/4){
                    centerLeft=Math.min(centerLeft,cutout.left-gap);centerRight=Math.max(centerRight,cutout.right+gap);
                }
            // The guard and the icon plan need the same glyph edge in this pass.
            // Re-measure on the next pass, including when the clock reuses its Layout.
            float textEnd = clockTextEnd(clockText.get(), view);
            if (smartAvoidance()) {
                projectCapsules(view, end, textEnd);
                centerLeft = Math.min(centerLeft, clearance.left);
                centerRight = Math.max(centerRight, clearance.right);
            } else if (avoidance.mode() == CapsuleAvoidance.STOCK) {
                if (StatusBarCapsuleBounds.read(view, presentedCapsule, statusBarLocation)) {
                    if (presentedCapsule.bottom > 0 && presentedCapsule.top < view.getHeight()) {
                        centerLeft = Math.min(centerLeft, presentedCapsule.left - gap);
                        centerRight = Math.max(centerRight, presentedCapsule.right + gap);
                    }
                } else {
                    for (var capsule : capsules) {
                        View cloud = capsule.view().get();
                        if (cloud == null || cloud.getWidth() <= 0 || !visibleInside(cloud,view)) continue;
                        Rect drawn = capsule.animatedBounds(cloud);
                        float x = visualOrigin(cloud, view, drawn == null ? 0 : drawn.left);
                        float endX = visualOrigin(cloud, view, drawn == null ? cloud.getWidth() : drawn.right);
                        if (endX>x && endX>view.getWidth()/2f-gap && x<view.getWidth()/2f+gap) {
                            centerLeft=Math.min(centerLeft,x-gap);
                            centerRight=Math.max(centerRight,endX+gap);
                        }
                    }
                }
                if (StatusBarCapsuleBounds.readInstant(view, presentedCapsule, statusBarLocation)) {
                    centerLeft = Math.min(centerLeft, presentedCapsule.left - gap);
                    centerRight = Math.max(centerRight, presentedCapsule.right + gap);
                }
            }
            View notification=notifications.get();
            // Prefer the actual visible notification area. It can have a different
            // ID in the OEM layout even when the stock tag is present.
            float leftEnd=Math.max(start,centerLeft);
            View time=clock.get();
            StatusBarAppearance appearance = config.get().homeAppearance();
            float fixedEnd = Math.max(start, Float.isFinite(textEnd) ? textEnd : visibleEnd(time, view));
            float density = view.getResources().getDisplayMetrics().density;
            float notificationEnd=visibleEnd(notification,view);
            float nativeNotificationX = notification == null ? Float.NaN : origin(notification, view);
            // Clear-all keeps fading notification icons as transient children even
            // after the visible row has shrunk. Reserve that footprint until it fades.
            notificationEnd = Math.max(notificationEnd, transientNotificationEnd(notificationIcons.get(), view));
            float occupied=Math.max(notificationEnd,fixedEnd);
            float leftStart=notification==null?leftEnd:Math.min(leftEnd,Math.max(start,occupied));
            boolean movable = notificationDrawing && independentNotifications && notificationIcons.get() != null
                    && descendant(notification, left) && notification.getLayoutDirection() != View.LAYOUT_DIRECTION_RTL
                    && (time == null || !descendant(time, notification));
            float notificationStart = movable ? nativeNotificationX : Float.NaN;
            float width = movable && Float.isFinite(notificationEnd) ? Math.max(0, notificationEnd - nativeNotificationX) : 0;
            return new Layout(new IconOrderPlan.Bounds(leftStart,leftEnd,Math.min(end,centerRight),end),
                    fixedEnd, notificationStart, width, appearance.clockGap() * density,
                    appearance.notificationGap() * density, appearance.adjustsLeftBoundaries()
                    || smartAvoidance() && Float.isFinite(clearance.left));
        }
        void projectCapsules(ViewGroup bar, float end, float clockEnd) {
            float density = bar.getResources().getDisplayMetrics().density;
            boolean landscape = bar.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            var gaps = landscape ? avoidance.landscape() : avoidance.portrait();
            bar.getLocationOnScreen(statusBarLocation);
            int x = statusBarLocation[0], y = statusBarLocation[1];
            clearance.begin();
            View time = clockText.get() != null ? clockText.get() : clock.get();
            View power = battery.get();
            clearance.clock.include(time, bar, density, null);
            if (power != null) clearance.battery.include(power, bar, density, items.apply(power));
            if (clearance.battery.bottom <= clearance.battery.top && power == null)
                clearance.battery.include(rightSide.get(), bar, density, null);
            if (avoidance.protect()) {
                if (!Float.isFinite(clockEnd)) clockEnd = visibleEnd(time, bar);
                float batteryStart = power == null ? end : origin(power, bar);
                float v = gaps.vertical() * density;
                StatusBarCapsuleBounds.protect(bar, new StatusBarCapsuleBounds.Guard(
                        (int) Math.ceil(x + clockEnd + gaps.left() * density),
                        (int) Math.floor(y + clearance.clock.top - v), (int) Math.ceil(y + clearance.clock.bottom + v),
                        (int) Math.floor(x + batteryStart - gaps.right() * density),
                        (int) Math.floor(y + clearance.battery.top - v), (int) Math.ceil(y + clearance.battery.bottom + v)));
            }
            var left = clearance.leftRow;
            var right = clearance.rightRow;
            left.include(notifications.get(), bar, density, null);
            IconOrder order = config.get().homeOrder();
            for (Source source : sources) {
                View child = source.view.get();
                if (child == null || child.getWidth() <= 0 || active && !source.eligible) continue;
                (order.onLeft(source.slot) ? left : right).include(child, bar, density, items.apply(child));
            }
            if (left.top >= left.bottom) left.add(clearance.clock.top, clearance.clock.bottom);
            if (right.top >= right.bottom) right.add(clearance.battery.top, clearance.battery.bottom);
            if (StatusBarCapsuleBounds.read(bar, presentedCapsule, statusBarLocation)) {
                // This surface already includes the extra vertical offset outside the native window.
                clearance.add(presentedCapsule, avoidance, gaps, density, bar.getWidth());
            } else {
                for (Capsule capsule : capsules) {
                    View cloud = capsule.view().get();
                    if (cloud == null || cloud.getWidth() <= 0 || !visibleInside(cloud, bar)) continue;
                    Rect drawn = capsule.animatedBounds(cloud);
                    presentedCapsule.set(visualOrigin(cloud, bar, drawn == null ? 0 : drawn.left),
                            CapsuleClearance.y(cloud, bar, drawn == null ? 0 : drawn.top),
                            visualOrigin(cloud, bar, drawn == null ? cloud.getWidth() : drawn.right),
                            CapsuleClearance.y(cloud, bar, drawn == null ? cloud.getHeight() : drawn.bottom));
                    clearance.add(presentedCapsule, avoidance, gaps, density, bar.getWidth());
                }
            }
            if (StatusBarCapsuleBounds.readInstant(bar, presentedCapsule, statusBarLocation))
                clearance.add(presentedCapsule, avoidance, gaps, density, bar.getWidth());
            clearance.finish(density);
            if (clearance.seen) DiagnosticPoint.CAPSULE_AVOIDANCE.observed("smart");
            if (nativeAreas != null) {
                int mid = bar.getWidth() / 2;
                int l = Float.isFinite(clearance.left) ? Math.max(0, (int) Math.floor(clearance.left)) : mid;
                int r = Float.isFinite(clearance.right) ? Math.min(bar.getWidth(), (int) Math.ceil(clearance.right)) : mid;
                nativeAreas.frame(bar.getRootView(), x + l, x + r, clearance.seen || !capsules.isEmpty());
            }
        }
        void relax(View child,ViewGroup root){
            if(child==null)return;
            for(View part=child;part.getParent() instanceof ViewGroup parent;part=parent){
                clips.computeIfAbsent(parent,key->new boolean[]{key.getClipChildren(),key.getClipToPadding()});
                if(parent.getClipChildren())parent.setClipChildren(false);if(parent.getClipToPadding())parent.setClipToPadding(false);
                if(parent==root)break;
            }
        }
        void release(){
            boolean wasActive=active;active=false;plan=appliedPlan=Map.of();dirty=true;
            for (Source source : sources) source.present(false);
            lastCells=List.of();lastLayout=null;lastOrder=null;notificationShift=0;
            positionNotification(notifications.get(),0);
            notificationEnd = Float.POSITIVE_INFINITY;
            positionNotificationEdge(notificationIcons.get(), notificationEnd);
            positionBadge(notificationBadge.get(), notificationEnd);
            for(var entry:new ArrayList<>(clips.entrySet())){
                if(!entry.getKey().getClipChildren())entry.getKey().setClipChildren(entry.getValue()[0]);
                if(!entry.getKey().getClipToPadding())entry.getKey().setClipToPadding(entry.getValue()[1]);
            }
            clips.clear();if(wasActive){
                // Drop ordered drawing only after native coordinates have been restored
                // in the same main-thread turn, not halfway through a native X animation.
                try{updateNative(true);}catch(ReflectiveOperationException|RuntimeException error){failure.accept(error);}
                for(ViewGroup group:new ArrayList<>(nativeGroups))group.requestLayout();
                pixels.run();
            }
        }
    }
    private static boolean descendant(View child,View root){for(View part=child;part!=null;part=part.getParent() instanceof View parent?parent:null)if(part==root)return true;return false;}
    private static boolean visibleInside(View view, View root) {
        for (View part=view;part!=root;part=part.getParent() instanceof View parent?parent:null) {
            if (part==null || part.getVisibility()!=View.VISIBLE || part.getAlpha()<=0 || part.getTransitionAlpha()<=0)
                return false;
        }
        return true;
    }
    private static void collectCapsuleViews(View view, List<Capsule> result) {
        if (view.getClass().getSimpleName().equals("CapsuleView")) {
            result.add(new Capsule(view));
        } else if (view instanceof ViewGroup group) {
            for (int i=0;i<group.getChildCount();i++) collectCapsuleViews(group.getChildAt(i),result);
        }
    }
    private static View findType(View view,String simple){
        if (view == null) return null;
        if (view.getClass().getSimpleName().equals(simple)) return view;
        if (simple.equals("NotificationIconContainer"))
            for (Class<?> type = view.getClass().getSuperclass(); type != null; type = type.getSuperclass())
                if (type.getSimpleName().equals(simple)) return view;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){View found=findType(group.getChildAt(i),simple);if(found!=null)return found;}
        return null;
    }
    @android.annotation.SuppressLint("DiscouragedApi")
    private static View nativeFind(View root,String name){int id=root.getResources().getIdentifier(name,"id","com.android.systemui");return id==0?null:root.findViewById(id);}
    private View find(View root,String name){
        // Plugin resources have their own 0x7f IDs. Never resolve a SystemUI ID in that subtree.
        View contents=root.findViewWithTag("status_bar_contents");
        return finder.apply(contents==null?root:contents,name);
    }
    private static float origin(View view,View root){
        float x=0;for(View part=view;part!=root;){
            x+=part.getLeft()+part.getTranslationX();if(!(part.getParent() instanceof View parent))return Float.NaN;
            x-=parent.getScrollX();part=parent;
        }return x;
    }
    private static float visualOrigin(View view, View root, float x) {
        for (View part = view; part != root;) {
            x = part.getX() + part.getPivotX() + (x - part.getPivotX()) * part.getScaleX();
            if (!(part.getParent() instanceof View parent)) return Float.NaN;
            x -= parent.getScrollX();
            part = parent;
        }
        return x;
    }

    private static float scaleWithin(View view, View root) {
        float scale = 1;
        for (View part = view; part != root && part != null;
                part = part.getParent() instanceof View parent ? parent : null) scale *= part.getScaleX();
        return scale;
    }
    private static float visibleEnd(View view,View root){
        if(view==null || view.getWidth()<=0)return Float.NEGATIVE_INFINITY;
        for(View part=view;part!=root;part=part.getParent() instanceof View parent?parent:null)
            if(part==null || part.getVisibility()!=View.VISIBLE)return Float.NEGATIVE_INFINITY;
        return origin(view,root)+view.getWidth();
    }

    private static float clockTextEnd(TextView clock, View root) {
        if (clock == null || clock.getWidth() <= 0 || !descendant(clock, root)
                || clock.getLayout() == null) return Float.NaN;
        return origin(clock, root) + clockTextRight(clock);
    }

    static float clockTextRight(TextView clock) {
        var layout = clock.getLayout();
        if (layout == null || layout.getLineCount() == 0 || clock.getWidth() <= 0) return Float.NaN;
        float right = 0;
        for (int line = 0; line < layout.getLineCount(); line++) right = Math.max(right, layout.getLineRight(line));
        return Math.clamp(clock.getCompoundPaddingLeft() + right - clock.getScrollX(), 0, clock.getWidth());
    }

    private static float transientNotificationEnd(ViewGroup icons, View root) {
        if (icons == null || TRANSIENT_COUNT == null || TRANSIENT_VIEW == null || !icons.isShown())
            return Float.NEGATIVE_INFINITY;
        float right = Float.NEGATIVE_INFINITY;
        try {
            int count = (int) TRANSIENT_COUNT.invoke(icons);
            if (count == 0) return right;
            float x = origin(icons, root) - icons.getScrollX();
            for (int i = 0; i < count; i++) {
                if (TRANSIENT_VIEW.invoke(icons, i) instanceof View item && item.getAlpha() > 0
                        && item.getTransitionAlpha() > 0 && item.getVisibility() == View.VISIBLE)
                    right = Math.max(right, x + item.getX() + item.getWidth());
            }
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return Float.NEGATIVE_INFINITY;
        }
        return right;
    }

    private static Placement place(IconOrder order,List<IconOrderPlan.Cell> cells,Layout layout){
        var bounds = layout.bounds();
        int marker = order.left().indexOf(IconOrder.NOTIFICATIONS);
        if (!Float.isFinite(layout.notificationStart()) || marker < 0 && !layout.adjustBoundaries())
            return new Placement(IconOrderPlan.create(order, cells, bounds), 0, Float.POSITIVE_INFINITY);
        var resolved = order.withAvailable(cells.stream().map(IconOrderPlan.Cell::slot).toList());
        var positions = new HashMap<Integer,IconOrderPlan.Position>();
        float start = Math.min(bounds.leftEnd(), Math.max(layout.fixedEnd(), layout.notificationStart() + layout.clockGap()));
        var beforeNotifications = resolved.left().subList(0, Math.max(0, marker));
        float prefix = IconOrderPlan.place(beforeNotifications,
                cells, start, bounds.leftEnd(), true, positions);
        boolean prefixOverflow = cells.stream().anyMatch(cell -> !cell.shadeOnly()
                && beforeNotifications.contains(cell.slot()) && !positions.containsKey(cell.id()));
        float notificationStart = start + prefix;
        if (prefix > 0 && layout.notificationWidth() > 0 && layout.notificationGap() != 0) {
            float prefixRight = start;
            for (var cell : cells) {
                var position = positions.get(cell.id());
                if (position != null && !cell.shadeOnly())
                    prefixRight = Math.max(prefixRight, position.left() + position.compactDx() + cell.glyphEnd());
            }
            notificationStart = Math.max(prefixRight, notificationStart + layout.notificationGap());
        }
        float notificationEnd = notificationStart + layout.notificationWidth();
        float afterNotifications = layout.notificationWidth() > 0
                ? notificationEnd + Math.max(0, layout.notificationGap()) : notificationStart;
        if (!prefixOverflow) IconOrderPlan.place(resolved.left().subList(marker + 1, resolved.left().size()),
                cells, Math.min(bounds.leftEnd(), afterNotifications), bounds.leftEnd(), true, positions);
        IconOrderPlan.place(resolved.right(), cells, bounds.rightStart(), bounds.rightEnd(), false, positions);
        // Width remains native so the overflow marker and the shade mirror share the same budget.
        float shift = notificationStart - layout.notificationStart();
        float edge = prefixOverflow ? Float.NEGATIVE_INFINITY : bounds.leftEnd() - shift;
        return new Placement(Map.copyOf(positions), shift, edge);
    }

}
