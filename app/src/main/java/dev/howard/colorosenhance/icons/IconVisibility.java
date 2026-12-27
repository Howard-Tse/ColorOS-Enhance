package dev.howard.colorosenhance.icons;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Supplier;

/** No OEM holder, blocklist, animation, or pipeline state is changed. */
final class IconVisibility {
    private final Map<ViewGroup, String> groups = new WeakHashMap<>();
    private final Map<ViewGroup, NativeIconPolicy> policies = new WeakHashMap<>();
    private final Map<View, Icon> icons = new WeakHashMap<>();
    private final Map<ViewGroup, Boolean> drawGroups = new WeakHashMap<>();
    // Both ViewGroup hooks also see every unrelated subtree in SystemUI. Index the
    // possible parents once at bind time, keeping the live policy in the maps below.
    private final Set<View> drawTargets = Collections.newSetFromMap(new WeakHashMap<>());
    void trackDrawing(View parent) { drawTargets.add(parent); }
    boolean needsDrawing(View parent) { return drawTargets.contains(parent); }
    private final Set<ViewGroup> keyguardDrawGroups=Collections.newSetFromMap(new WeakHashMap<>());
    private NativeIconPolicy keyguardPolicy=new NativeIconPolicy(List.of(),false);
    private final Set<View> mirrors = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> keyguardMirrors = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> panelClocks = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<ViewGroup> panelClockParents = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> panelCarriers = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<View, SpecialDraw> specialDraws = new WeakHashMap<>();
    private final Map<View, Special> specials = new WeakHashMap<>();
    private final Supplier<StatusIconConfig> config;
    private HomeIconOrder ordering;
    private ShadeIconOrder shadeOrdering;
    private StatusIconConfig.BluetoothState bluetooth = StatusIconConfig.BluetoothState.unknown();
    private boolean applying;
    private boolean seamless;
    private float fraction;
    private float keyguardFraction;
    private final ThreadLocal<Frame> drawing = new ThreadLocal<>();
    private final Map<ViewGroup,IconSpaceContinuity> spacing=new WeakHashMap<>();
    private record Icon(String slot, Method visible, Method blocked, Method state) {}
    private record SpecialDraw(String slot, WeakReference<View> source, String location) {}
    static final class Frame {
        final ViewGroup parent;
        final Map<View,IconDrawPlan.Transform> transforms;
        final Frame previous;
        Frame(ViewGroup parent, Map<View,IconDrawPlan.Transform> transforms, Frame previous) {
            this.parent=parent;this.transforms=transforms;this.previous=previous;
        }
    }
    private static final class Special {
        final String slot,location;
        int nativeVisibility;
        boolean overridden;
        Special(String slot, int nativeVisibility,String location) { this.slot = slot; this.nativeVisibility = nativeVisibility;this.location=location; }
    }
    final KeyguardIconOrder lockOrder;
    IconVisibility(Supplier<StatusIconConfig> config) {
        this.config = config;
        lockOrder = new KeyguardIconOrder(config, this);
    }
    float lockFraction() { return keyguardFraction; }
    void lockNativeChanged(View child) {
        if (child.getParent() instanceof ViewGroup parent && keyguardDrawGroups.contains(parent))
            lockOrder.invalidate();
    }
    ViewGroup lockGroup(ViewGroup root) {
        for (var entry : groups.entrySet()) {
            if (!"KEYGUARD".equals(entry.getValue())) continue;
            for (View current=entry.getKey();current!=null;current=current.getParent() instanceof View v ? v : null)
                if (current==root) return entry.getKey();
        }
        return null;
    }
    int lockPadding(View child) {
        return ordering != null && ordering.styled(child) ? 0 : child.getPaddingLeft()+child.getPaddingRight();
    }
    String lockSlot(ViewGroup group,View child,StatusIconConfig cfg) throws ReflectiveOperationException {
        Icon icon=icons.get(child);
        if (icon==null || child.getWidth()<=0 || child.getVisibility()!=View.VISIBLE
                || !IconOrder.systemSlot(icon.slot) || cfg.hidden(child,icon.slot,"KEYGUARD") || !Boolean.TRUE.equals(icon.visible.invoke(child))
                || Boolean.TRUE.equals(icon.blocked.invoke(child))
                || icon.state!=null && Integer.valueOf(2).equals(icon.state.invoke(child))) return null;
        if (cfg.keyguardFollow() && (cfg.restrictsBluetooth(icon.slot,"KEYGUARD",bluetooth)
                || policies.get(group).userHidden(icon.slot))) return null;
        return icon.slot;
    }
    void ordering(HomeIconOrder ordering){
        this.ordering=ordering;
        ordering.pixels(this::invalidatePresentation);
        ordering.drawTargets(this::trackDrawing);
    }
    void shadeOrdering(ShadeIconOrder ordering){shadeOrdering=ordering;}
    private void invalidatePresentation(){
        for(ViewGroup group:new ArrayList<>(drawGroups.keySet()))group.invalidate();
        for(View mirror:new ArrayList<>(mirrors))mirror.invalidate();
        for(View mirror:new ArrayList<>(keyguardMirrors))mirror.invalidate();
    }
    void group(ViewGroup group, String location) {
        group(group, location, new NativeIconPolicy(List.of(),true));
    }
    void group(ViewGroup group, String location, NativeIconPolicy policy) {
        groups.put(group, location);policies.put(group,policy);
        if (Set.of("HOME","QS","SHADE_CARRIER_GROUP","KEYGUARD").contains(location)) {
            trackDrawing(group);
            drawGroups.put(group, true);
        }
        if("KEYGUARD".equals(location)){keyguardDrawGroups.add(group);keyguardPolicy=policy;}
    }
    void icon(View view, String slot, Method visible, Method blocked) {
        icons.put(view,new Icon(slot,visible,blocked,IconReflection.optional(view.getClass(),"getVisibleState")));
    }
    void seamless(boolean ready) {
        seamless=ready;
        if(ordering!=null)ordering.notificationDrawing(ready);
        refresh();
    }
    boolean seamless() { return seamless; }
    String registeredSlot(View view) {
        Icon icon = icons.get(view);
        return icon == null ? null : icon.slot;
    }
    boolean tracks(ViewGroup parent) { return drawGroups.containsKey(parent) || panelClockParents.contains(parent); }
    void mirror(View view, String type) {
        mirrors.remove(view);
        keyguardMirrors.remove(view);
        if (type == null) return;
        switch (type) {
            case "FAKE_CLOCK", "FAKE_NOTIFICATION", "FAKE_SYSTEM_ICON" -> mirrors.add(view);
            case "KEYGUARD_FAKE_SYSTEM_ICON" -> keyguardMirrors.add(view);
        }
    }
    void fraction(float value) {
        if (!Float.isFinite(value)) return;
        float next=Math.max(0,Math.min(1,value));
        if (fraction==next) return;
        fraction=next;
        StatusIconConfig cfg = config.get();
        if (cfg.enabled()) {
            // The status bar window may stop drawing while the shade is open. Its OnDrawListener
            // then cannot invalidate the OEM mirror's hardware display list for the next fraction.
            if (!cfg.shadeOnly().isEmpty() || cfg.placesSystemIcons() || cfg.homeAppearance().adjustsLeftBoundaries()) {
                for (ViewGroup group : drawGroups.keySet())
                    if (!keyguardDrawGroups.contains(group)) group.invalidate();
                for (View mirror : mirrors) mirror.invalidate();
                if (ordering != null) ordering.invalidateLeftPresentation();
            }
            if (cfg.shadeOnly().contains("clock")) {
                for (ViewGroup parent : panelClockParents) parent.invalidate();
            }
        }
    }
    void keyguardFraction(float value) {
        if(!Float.isFinite(value))return;
        float next=Math.max(0,Math.min(1,value));
        if(keyguardFraction==next)return;
        keyguardFraction=next;
        dev.lsposed.fluidcloud.LockCapsuleHost.controlCenter(next);
        StatusIconConfig cfg = config.get();
        if(cfg.enabled() && cfg.keyguardFollow() && !cfg.shadeOnly().isEmpty()) {
            if (cfg.ordersKeyguard()) lockOrder.invalidate();
            for(ViewGroup group:keyguardDrawGroups)group.invalidate();
            for(View mirror:keyguardMirrors)mirror.invalidate();
        }
    }
    void bluetooth(StatusIconConfig.BluetoothState state) {
        if (state.equals(bluetooth)) return;
        bluetooth = state;
        if (config.get().bluetoothMode() != 0) refresh();
    }
    boolean visible(View view, String slot, boolean nativeVisible) {
        if (!nativeVisible || !(view.getParent() instanceof ViewGroup parent)) return nativeVisible;
        String location = groups.get(parent);
        StatusIconConfig cfg = config.get();
        if (cfg.hidden(view,slot,location)) return false;
        if (seamless && !"bluetooth".equals(slot)) return nativeVisible;
        if("KEYGUARD".equals(location)) {
            if(!cfg.appliesTo("KEYGUARD") || seamless)return nativeVisible;
            NativeIconPolicy policy=policies.get(parent);
            if(policy!=null && policy.userHidden(slot))return false;
        }
        if (!stockAllows(parent,view,slot)) return nativeVisible;
        if (!seamless && cfg.appliesTo(location) && ("HOME".equals(location) || "KEYGUARD".equals(location))
                && cfg.shade(view,slot)) return false;
        return !cfg.restrictsBluetooth(slot, location, bluetooth);
    }
    void special(View view, String slot) {
        special(view,slot,"HOME");
    }
    void special(View view,String slot,String location) {
        specials.computeIfAbsent(view, key -> new Special(slot, view.getVisibility(),location));
        registerDraw(view,slot,location);
        applySpecial(view, specials.get(view));
    }
    void panelBattery(View icons, View battery) {
        panelBattery(icons,battery,"QS");
    }
    void panelBattery(View icons,View battery,String location) {
        specials.computeIfAbsent(battery, key -> new Special("battery", battery.getVisibility(),location));
        applySpecial(battery, specials.get(battery));
        // Header battery and icons need not share a LinearLayout on newer ColorOS.
        View branch=icons;
        while(branch.getParent() instanceof ViewGroup parent) {
            View target=battery;
            while(target.getParent()!=parent && target.getParent() instanceof ViewGroup ancestor)target=ancestor;
            if(target.getParent()==parent && target!=branch) {
                specialDraws.put(target,new SpecialDraw("battery",new WeakReference<>(battery),location));
                if("KEYGUARD".equals(location))keyguardDrawGroups.add(parent);
                trackDrawing(parent);
                drawGroups.put(parent,true);return;
            }
            branch=parent;
        }
    }
    void panelCarrier(View carrier) {
        panelCarriers.add(carrier);
        if (carrier.getParent() instanceof ViewGroup parent) {
            trackDrawing(parent);
            panelClockParents.add(parent);
        }
    }
    void panelClock(View clock) {
        if(clock==null)return;
        panelClocks.add(clock);
        specials.computeIfAbsent(clock, key -> new Special("clock",clock.getVisibility(),"QS"));
        applySpecial(clock, specials.get(clock));
        // The additional layer alpha is recorded by the parent's drawChild, not the TextView.
        // Invalidating only the child's render node leaves the parent's first alpha cached.
        if(clock.getParent() instanceof ViewGroup parent) {
            trackDrawing(parent);
            panelClockParents.add(parent);
        }
    }
    boolean reveal(View child) {
        if (child.getParent() instanceof ViewGroup parent && keyguardDrawGroups.contains(parent)
                && !config.get().keyguardFollow()) return false;
        // The notification clock scales from a small status clock into a large header clock.
        // A horizontal icon-sized reveal cuts different digits on these two native drawings.
        SpecialDraw special=specialDraws.get(child);
        if (panelClocks.contains(child) || panelCarriers.contains(child)) return false;
        Icon icon = icons.get(child);
        return config.get().reveals(child, special != null ? special.slot : icon == null ? null : icon.slot);
    }
    private static boolean horizontalRow(ViewGroup parent) {
        return parent instanceof LinearLayout layout && layout.getOrientation() == LinearLayout.HORIZONTAL;
    }
    private void registerDraw(View view, String slot,String location) {
        // ColorOS can overlay the lock clock and carrier in a single horizontal-row cell.
        // Only the clock itself may inherit the clock's visibility.
        boolean lockClock = "KEYGUARD".equals(location) && "clock".equals(slot);
        View target=view;
        while (target.getParent() instanceof ViewGroup parent) {
            if (lockClock || horizontalRow(parent)) {
                specialDraws.put(target,new SpecialDraw(slot,new WeakReference<>(view),location));
                trackDrawing(parent);
                drawGroups.put(parent,!"clock".equals(slot));
                if("KEYGUARD".equals(location))keyguardDrawGroups.add(parent);
                break;
            }
            target=parent;
        }
    }
    int visibility(View view, int requested) {
        if (applying) return requested;
        Special special = specials.get(view);
        if (special == null) return requested;
        special.nativeVisibility = requested;
        special.overridden = hideSpecial(special);
        return special.overridden ? View.GONE : requested;
    }
    private void applySpecial(View view, Special state) {
        boolean hide = hideSpecial(state);
        if (!hide && !state.overridden) return;
        if (hide && !state.overridden) state.nativeVisibility = view.getVisibility();
        state.overridden = hide;
        applying = true;
        try { view.setVisibility(hide ? View.GONE : state.nativeVisibility); }
        finally { applying = false; }
    }
    private boolean hideSpecial(Special state) {
        StatusIconConfig cfg=config.get();
        if (seamless) return cfg.hidden(state.slot,state.location);
        return cfg.restricts(state.slot,state.location,bluetooth) || (cfg.appliesTo(state.location)
                && "KEYGUARD".equals(state.location) && keyguardPolicy.userHidden(state.slot));
    }
    void refresh() {
        lockOrder.invalidate();
        // Callers run on the main looper, including preference changes.
        for (var entry : new ArrayList<>(specials.entrySet())) applySpecial(entry.getKey(), entry.getValue());
        for (ViewGroup group : new ArrayList<>(groups.keySet())) group.requestLayout();
        invalidatePresentation();
        if (ordering != null) ordering.invalidateLeftPresentation();
        for (View clock : new ArrayList<>(panelClocks)) clock.invalidate();
        for (ViewGroup parent : new ArrayList<>(panelClockParents)) parent.invalidate();
    }
    private boolean stockAllows(ViewGroup parent, View view, String slot) {
        NativeIconPolicy policy=policies.get(parent);
        if (policy!=null && !policy.allows(slot)) return false;
        Icon icon=icons.get(view);
        try { return icon==null || !Boolean.TRUE.equals(icon.blocked.invoke(view)); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
    }
    private record Selection(boolean selected, boolean alwaysHidden, boolean occupiesSpace) {
        static final Selection NORMAL = new Selection(false, false, true);
    }
    private Selection selection(ViewGroup parent, View child, StatusIconConfig cfg, boolean keyguard) {
        boolean selected=false, occupiesSpace=true, alwaysHidden=false;
        if (child.getVisibility()==View.VISIBLE && child.getWidth()>0) {
            Icon icon=icons.get(child);
            NativeIconPolicy policy=policies.get(parent);
            boolean systemHidden=keyguard && policy!=null && policy.userHidden(icon==null?"":icon.slot);
            boolean bluetoothHidden=icon!=null && cfg.restrictsBluetooth(icon.slot,keyguard?"KEYGUARD":groups.get(parent),bluetooth)
                    && stockAllows(parent,child,icon.slot);
            if (icon!=null && (systemHidden || bluetoothHidden || (cfg.shade(child,icon.slot) && stockAllows(parent,child,icon.slot)))) {
                try {
                    boolean nativeVisible=Boolean.TRUE.equals(icon.visible.invoke(child));
                    boolean hiding=icon.state!=null && Integer.valueOf(2).equals(icon.state.invoke(child));
                    // Capsule occlusion changes the draw target after native layout has
                    // allocated the icon's cell. State 2 does not mean that width vanished:
                    // keep both masking and compaction through the disappearance animation.
                    // Permanently hidden keyguard items retain their separate native policy.
                    alwaysHidden=systemHidden || bluetoothHidden;
                    selected=nativeVisible || alwaysHidden;
                    occupiesSpace=alwaysHidden ? !hiding : nativeVisible;
                }
                catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep native rendering. */ }
            }
            SpecialDraw special=specialDraws.get(child);
            if (special!=null && (cfg.shadeOnly().contains(special.slot)
                    || (keyguard && keyguardPolicy.userHidden(special.slot)))) {
                View source=special.source.get();
                selected=source!=null && source.getVisibility()==View.VISIBLE;
                alwaysHidden=keyguard && keyguardPolicy.userHidden(special.slot);
                // An overlaid clock has no independent gap to close when it fades.
                if (keyguard && "clock".equals(special.slot) && !horizontalRow(parent)) occupiesSpace=false;
            }
        }
        return !selected && occupiesSpace && !alwaysHidden ? Selection.NORMAL
                : new Selection(selected, alwaysHidden, occupiesSpace);
    }
    Frame begin(ViewGroup parent) {
        Boolean end=drawGroups.get(parent);
        if (end==null) return null;
        StatusIconConfig cfg=config.get();
        boolean keyguard=keyguardDrawGroups.contains(parent);
        if (!seamless || !cfg.enabled() || (keyguard ? !cfg.keyguardFollow() : cfg.shadeOnly().isEmpty() && cfg.bluetoothMode()==0)) return null;
        boolean nativeSpacing=!keyguard && parent.getWidth()>0 && parent instanceof LinearLayout && Boolean.TRUE.equals(end);
        int count = parent.getChildCount();
        IconSpaceContinuity continuity = nativeSpacing ? spacing.get(parent) : null;
        // Most rows have no selected slot. A removed slot can still have an
        // animated gap, so finish that motion even after the last selection left.
        int first = 0;
        Selection firstSelection = Selection.NORMAL;
        while (first < count) {
            firstSelection = selection(parent, parent.getChildAt(first), cfg, keyguard);
            if (firstSelection != Selection.NORMAL) break;
            first++;
        }
        if (first == count && (continuity == null || !continuity.hasGaps())) return null;
        List<IconDrawPlan.Cell> cells=new ArrayList<>(count);
        List<Boolean> allocated=nativeSpacing ? new ArrayList<>(count) : List.of();
        for (int i=0;i<count;i++) {
            View child=parent.getChildAt(i);
            var selection = i < first ? Selection.NORMAL : i == first ? firstSelection : selection(parent, child, cfg, keyguard);
            float width=child.getVisibility()==View.VISIBLE && selection.occupiesSpace ? child.getWidth() : 0;
            if (width>0 && icons.containsKey(child) && (ordering == null || !ordering.styled(child)))
                width+=child.getPaddingStart()+child.getPaddingEnd();
            if (child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margin && width>0)
                width+=margin.leftMargin+margin.rightMargin;
            // Native status icons all lay out at x=0 and animate translationX when a
            // slot (e.g. VPN) changes. Those animated coordinates can cross or coincide;
            // they do not change which side of a hidden cell a neighbor belongs to.
            float order=parent instanceof LinearLayout ? (parent.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL ? -i : i) : child.getLeft();
            cells.add(new IconDrawPlan.Cell(order,width,selection.selected,selection.alwaysHidden));
            if (!nativeSpacing) continue;
            boolean nativeCell=width>0;
            Icon known=icons.get(child);
            if(nativeCell && known!=null)try{nativeCell=Boolean.TRUE.equals(known.visible.invoke(child)) && stockAllows(parent,child,known.slot);}
            catch(ReflectiveOperationException|RuntimeException unavailable){nativeCell=false;}
            allocated.add(nativeCell);
        }
        boolean right=rightAnchored(parent);
        var plan=IconDrawPlan.at(cells,right,keyguard?keyguardFraction:fraction);
        if(nativeSpacing)
            plan=spacing.computeIfAbsent(parent,unused->new IconSpaceContinuity()).apply(parent,cells,allocated,right,fraction,plan,
                    ()->{for(View mirror:new ArrayList<>(mirrors))mirror.invalidate();});
        Map<View,IconDrawPlan.Transform> transforms=new IdentityHashMap<>(count);
        for (int i=0;i<count;i++) transforms.put(parent.getChildAt(i),plan.get(i));
        Frame frame=new Frame(parent,transforms,drawing.get());drawing.set(frame);return frame;
    }
    void end(Frame frame) { if (frame!=null) { if(frame.previous==null)drawing.remove();else drawing.set(frame.previous); } }
    boolean rightAnchored(ViewGroup parent) {
        Boolean end=drawGroups.get(parent);
        return end!=null && end != (parent.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL);
    }
    float notificationClip(ViewGroup parent) {
        return seamless && ordering != null ? ordering.notificationClip(parent) : Float.POSITIVE_INFINITY;
    }
    IconDrawPlan.Transform transform(ViewGroup parent, View child) {
        // Drawn mirrors can still contain the previous frame after native layout drops a slot.
        StatusIconConfig cfg = config.get();
        if (cfg.enabled() && !cfg.hidden().isEmpty()) {
            Icon icon = icons.get(child);
            if (icon != null && cfg.hidden(child,icon.slot,groups.get(parent))) return new IconDrawPlan.Transform(0,0);
            SpecialDraw special = specialDraws.get(child);
            if (special != null && cfg.hidden(special.slot,special.location)) return new IconDrawPlan.Transform(0,0);
            if (panelClocks.contains(child) && cfg.hidden("clock","QS")) return new IconDrawPlan.Transform(0,0);
        }
        if (seamless && shadeOrdering != null && panelCarriers.contains(child)) {
            var carrier = shadeOrdering.carrierTransform(child);
            if (carrier != IconDrawPlan.Transform.NONE) return carrier;
        }
        if (seamless && config.get().enabled() && config.get().shadeOnly().contains("clock")) {
            if (panelClocks.contains(child)) return new IconDrawPlan.Transform(0,fraction);
        }
        Frame frame=drawing.get();
        if (ordering != null && ordering.drawnAtRoot(child) || shadeOrdering != null && shadeOrdering.suppressed(child))
            return new IconDrawPlan.Transform(0,0);
        var nativeTransform=frame!=null && frame.parent==parent ? frame.transforms.getOrDefault(child,IconDrawPlan.Transform.NONE)
                : IconDrawPlan.Transform.NONE;
        if (seamless && keyguardDrawGroups.contains(parent) && config.get().ordersKeyguard()) {
            var orderedLock = lockOrder.transform(parent,child,nativeTransform);
            if (orderedLock != null) return orderedLock;
        }
        if(seamless && ordering!=null){
            if (!ordering.notificationFits(parent, child)) return new IconDrawPlan.Transform(0, 0);
            float notificationOffset=ordering.notificationOffset(child);
            if(notificationOffset!=0)return new IconDrawPlan.Transform(nativeTransform.dx()+notificationOffset,nativeTransform.alpha());
        }
        Float ordered=shadeOrdering==null?null:shadeOrdering.offset(child);
        if(ordered==null && ordering!=null)ordered=ordering.offset(child,fraction);
        Float alpha=ordering==null?null:ordering.alpha(child);
        // Clock/battery wrappers can compact the entire icon container. Its children
        // already have their ordered targets, so that ancestor shift would count twice.
        if(ordered==null && nativeTransform.dx()!=0 && ordering!=null && ordering.containsOrderedGroup(child))
            ordered=0f;
        return ordered==null?nativeTransform:new IconDrawPlan.Transform(ordered,nativeTransform.alpha()*(alpha==null?1:alpha));
    }
    void drawOrderedLeft(ViewGroup root, android.graphics.Canvas canvas) {
        if (seamless && config.get().ordersKeyguard()) lockOrder.draw(root,canvas);
        if (!seamless || ordering == null) return;
        ordering.drawAtRoot(root, canvas, fraction, this::homeOverlayAlpha);
    }

    private float homeOverlayAlpha(View child) {
        return overlayAlpha(child) * (shadeOrdering == null ? 1 : shadeOrdering.homeOpacity(child));
    }

    float overlayAlpha(View child) {
        if (!(child.getParent() instanceof ViewGroup parent)) return 1;
        // An overlay only needs this child's opacity. Rebuilding every sibling's
        // spacing plan per glyph made an animated handoff quadratic in row length.
        StatusIconConfig cfg = config.get();
        if (!cfg.hidden().isEmpty()) {
            Icon icon = icons.get(child);
            if (icon != null && cfg.hidden(child,icon.slot,groups.get(parent))) return 0;
        }
        if (!seamless || !cfg.enabled() || !drawGroups.containsKey(parent)) return 1;
        boolean keyguard = keyguardDrawGroups.contains(parent);
        if (keyguard ? !cfg.keyguardFollow() : cfg.shadeOnly().isEmpty() && cfg.bluetoothMode() == 0) return 1;
        var result = selection(parent, child, cfg, keyguard);
        if (result.alwaysHidden) return 0;
        return result.selected ? (keyguard ? keyguardFraction : fraction) : 1;
    }
    IconDrawPlan.Transform mirrored(View source) {
        // OEM fake frames draw the source directly, bypassing its parent's drawChild.
        if (source==null || !(source.getParent() instanceof ViewGroup parent)) return IconDrawPlan.Transform.NONE;
        Frame frame=begin(parent);
        try {
            var base=transform(parent,source);
            Float ordered=ordering==null?null:ordering.mirroredOffset(source,fraction);
            return ordered==null?base:new IconDrawPlan.Transform(ordered,base.alpha());
        }
        finally { end(frame); }
    }
}
