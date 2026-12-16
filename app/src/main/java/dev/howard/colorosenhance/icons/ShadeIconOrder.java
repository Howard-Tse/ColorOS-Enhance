package dev.howard.colorosenhance.icons;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import dev.howard.colorosenhance.controlcenter.ControlCenterIconMotion;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Places the panel icons and their OEM transition mirrors in the same coordinate space. */
final class ShadeIconOrder {
    private static final float HOME_HANDOFF_FRACTION = .08f;
    private final Supplier<StatusIconConfig> config;
    private final HomeIconOrder home;
    private final java.util.function.Consumer<Throwable> failure;
    private final java.util.function.Function<View, Float> overlayAlpha;
    private final Map<ViewGroup, NativeIconPolicy> groups = new WeakHashMap<>();
    private final Map<View, Icon> icons = new WeakHashMap<>();
    private final Map<View, Row> rows = new WeakHashMap<>();
    private final Map<View, WeakReference<Row>> mirrors = new WeakHashMap<>();
    private final Map<View, Float> realOffsets = new WeakHashMap<>();
    private final Map<View, Boolean> suppressedReal = new WeakHashMap<>();
    private final Map<View, Integer> transferredSources = new WeakHashMap<>();
    private int iconRevision;
    private final int[] location = new int[2];
    private final Rect carrierClip = new Rect();
    private final Matrix matrix = new Matrix();
    private final float[] unit = new float[2];
    private Row drawingMirror;
    private boolean inMirror;
    private float notificationFraction;
    private BooleanSupplier nativeSwitch = () -> false;

    private record Icon(String slot, Method visible, Method blocked, Method state) {}
    private record Key(String slot, int occurrence) {}
    private record Member(View view, String slot, float width, float leading, float scale) {}
    private record OverlayIcon(View view, View mirrorIcon, View source, View fake, View carrier, float localX,
                               boolean statusBarOnly, float homeBlend, boolean followCarrierMotion,
                               boolean alignToCarrierText) {}
    record NotificationMirror(View view, int inset) {}
    record MirrorScope(boolean active, Row row) {}

    ShadeIconOrder(Supplier<StatusIconConfig> config, HomeIconOrder home,
                   java.util.function.Function<View, Float> overlayAlpha, java.util.function.Consumer<Throwable> failure) {
        this.overlayAlpha = overlayAlpha;
        this.failure = failure;
        this.config = config;
        this.home = home;
    }

    void group(ViewGroup group, NativeIconPolicy policy) { groups.put(group, policy); }
    void nativeSwitch(BooleanSupplier active) { nativeSwitch = active; }

    void icon(View view, String slot, Method visible, Method blocked) {
        if (StatusIconConfig.validSlot(slot) && IconOrder.systemSlot(slot))
            icons.put(view, new Icon(slot, visible, blocked, IconReflection.optional(view.getClass(), "getVisibleState")));
    }

    void register(View right, View carrier, View mirror, NotificationMirror notifications, Method mirrorSource, boolean controls,
                  BooleanSupplier keyguardVisible) {
        Row previous = rows.remove(right);
        if (previous != null) previous.close();
        var reference = mirrors.get(mirror);
        Row mirrorOwner = reference == null ? null : reference.get();
        if (mirrorOwner != null && mirrorOwner != previous) {
            View oldRight = mirrorOwner.right.get();
            if (oldRight != null) rows.remove(oldRight, mirrorOwner);
            mirrorOwner.close();
        }
        Row row = new Row(right, carrier, mirror, notifications, mirrorSource, controls, keyguardVisible);
        rows.put(right, row);
        mirrors.put(mirror, new WeakReference<>(row));
        right.addOnAttachStateChangeListener(row);
        if (right.isAttachedToWindow()) row.onViewAttachedToWindow(right);
    }

    void notificationFraction(float fraction) {
        notificationFraction = bounded(fraction);
        if (notificationFraction < HOME_HANDOFF_FRACTION)
            for (Row row : rows.values()) if (!row.controls) row.releaseHome(notificationFraction == 0);
    }

    void controlsFraction(View mirror, float fraction) {
        var reference = mirrors.get(mirror);
        Row row = reference == null ? null : reference.get();
        if (row != null) {
            float next = bounded(fraction);
            if (row.controlsFraction == 0 && next > 0) row.closeFollowsCarrier = false;
            row.controlsFraction = next;
            if (next < HOME_HANDOFF_FRACTION) row.releaseHome(next == 0);
        }
    }

    void nativeChanged(View view) {
        if (enabled() && groups.containsKey(view.getParent())) iconRevision++;
    }

    void pixelsChanged(View view) {
        if (!enabled()) return;
        for (Row row : rows.values()) for (OverlayIcon icon : row.overlay.entries) {
            if (icon.view == view || icon.mirrorIcon == view) {
                row.overlay.invalidateSelf();
                break;
            }
        }
    }

    float homeOpacity(View view) {
        if (transferredSources.containsKey(view)) return 0;
        for (Row row : rows.values()) {
            if (row.statusBarOnly.contains(view) && row.overlay.progress > 0)
                return 1 - ShadeMotion.exit(row.overlay.progress);
        }
        return 1;
    }

    float notificationOpacity(View mirror) {
        for (Row row : rows.values())
            if (row.notificationMirror.get() == mirror) return row.notificationOpacity;
        return 1;
    }

    IconDrawPlan.Transform carrierTransform(View label) {
        for (Row row : rows.values())
            if (row.carrier.get() == label) return row.carrierTransform;
        return IconDrawPlan.Transform.NONE;
    }

    void refresh() {
        iconRevision++;
        for (Row row : new ArrayList<>(rows.values())) {
            if (!enabled()) {
                row.closeFollowsCarrier = false;
                row.reset();
            }
            View view = row.right.get();
            if (view != null) view.invalidate();
        }
    }

    Float offset(View view) {
        if (!enabled()) return null;
        return !inMirror ? realOffsets.get(view) : drawingMirror == null ? null : drawingMirror.mirrorOffsets.get(view);
    }

    boolean suppressed(View view) {
        if (!enabled()) return false;
        if (inMirror && drawingMirror != null) {
            float fraction = drawingMirror.controls ? drawingMirror.controlsFraction : notificationFraction;
            return drawingMirror.coveredMirrors.contains(view) || home.overflowedOnLeft(view)
                    || home.onLeft(view) && (fraction == 0 || nativeSwitch.getAsBoolean()
                            || drawingMirror.carrierScrolled || drawingMirror.closeFollowsCarrier);
        }
        return !inMirror && (transferredSources.containsKey(view) || suppressedReal.containsKey(view)
                || configuredPanelLeft(view) && nativeSwitch.getAsBoolean());
    }

    private boolean configuredPanelLeft(View view) {
        Icon icon = icons.get(view);
        if (icon == null || !groups.containsKey(view.getParent())) return false;
        IconOrder order = config.get().homeOrder();
        return order.onLeft(icon.slot) || "volume".equals(icon.slot) && order.onLeft("mute");
    }

    MirrorScope enterMirror(View view) {
        var previous = new MirrorScope(inMirror, drawingMirror);
        var reference = mirrors.get(view);
        drawingMirror = reference == null ? null : reference.get();
        inMirror = true;
        return previous;
    }

    void exitMirror(MirrorScope previous) { inMirror = previous.active; drawingMirror = previous.row; }

    private boolean enabled() {
        return config.get().placesSystemIcons();
    }

    private final class Row implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        final WeakReference<View> right, carrier, mirror, notificationMirror;
        final int notificationInset;
        float notificationOpacity = 1;
        IconDrawPlan.Transform carrierTransform = IconDrawPlan.Transform.NONE;

        private void moveCarrier(float dx, float alpha) {
            if (carrierTransform.dx() == dx && carrierTransform.alpha() == alpha) return;
            carrierTransform = dx == 0 && alpha == 1 ? IconDrawPlan.Transform.NONE : new IconDrawPlan.Transform(dx, alpha);
            View label = carrier.get();
            if (label != null) invalidateParent(label);
        }

        private void notificationOpacity(float value) {
            if (notificationOpacity == value) return;
            notificationOpacity = value;
            View view = notificationMirror.get();
            if (view != null) view.invalidate();
        }
        final Method mirrorSource;
        final boolean controls;
        final BooleanSupplier keyguardVisible;
        final Map<View, Boolean> leftReal = new WeakHashMap<>();
        final java.util.Set<View> transferring = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        final java.util.Set<View> coveredMirrors = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        final java.util.Set<View> statusBarOnly = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        WeakReference<View> lastSource = new WeakReference<>(null);
        final RowOverlay overlay;
        final RectF textBounds = new RectF();
        ViewGroup overlayHost;
        int seenRevision = -1;
        float previousFraction = Float.NaN, previousRightX, previousCarrierX, previousScale;
        boolean previousKeyguard, previousSwitching, carrierScrolled, closeFollowsCarrier;
        boolean landscape;
        int lastRotation = -1, lastWidth = -1;
        private WeakReference<TextView> cachedCarrier = new WeakReference<>(null);
        private final List<WeakReference<ViewGroup>> panelGroups = new ArrayList<>();
        Boolean lastNotificationMotion;
        boolean laidOut;
        private IconOrder rowOrder;
        private List<IconOrderPlan.Cell> rowCells;
        private float rowStart, rowEnd, rowGap;
        private Map<Integer, IconOrderPlan.Position> rowPositions;
        // Native status-icon translations may continue *after* layout. A cached
        // drawChild offset must move with them, including the network speed text.
        final ArrayList<WeakReference<View>> tracked = new ArrayList<>();
        private long previousGeometry;
        private long geometry() {
            long value = 1;
            for (int i = 0; i < tracked.size(); i++) {
                View view = tracked.get(i).get();
                if (view == null) continue;
                value = 31 * value + Float.floatToIntBits(view.getX());
                value = 31 * value + view.getWidth();
                View owner = parent(view);
                if (owner != null) value = 31 * value + Float.floatToIntBits(owner.getX());
            }
            return value;
        }
        final ViewTreeObserver.OnGlobalLayoutListener layout = () -> {
            laidOut = true;
            cachedCarrier.clear();
        };
        private TextView carrierLabel(View label, View host) {
            TextView text = cachedCarrier.get();
            if (text == null || !text.isShown() || text.getLayout() == null || text.getText().length() == 0) {
                text = carrierText(label,host);
                if (text != null) cachedCarrier = new WeakReference<>(text);
            }
            return text;
        }
        final Map<View, Float> offsets = new WeakHashMap<>(), mirrorOffsets = new WeakHashMap<>();
        private WeakReference<ViewTreeObserver> observer = new WeakReference<>(null);
        float controlsFraction = 1;

        Row(View right, View carrier, View mirror, NotificationMirror notifications, Method mirrorSource, boolean controls,
            BooleanSupplier keyguardVisible) {
            this.right = new WeakReference<>(right);
            this.carrier = new WeakReference<>(carrier);
            this.mirror = new WeakReference<>(mirror);
            notificationMirror = new WeakReference<>(notifications == null ? null : notifications.view());
            notificationInset = notifications == null ? 0 : notifications.inset();
            this.mirrorSource = mirrorSource;
            this.controls = controls;
            overlay = new RowOverlay(controls);
            this.keyguardVisible = keyguardVisible;
        }

        @Override public void onViewAttachedToWindow(View view) {
            var tree = view.getViewTreeObserver();
            tree.addOnPreDrawListener(this);
            tree.addOnGlobalLayoutListener(layout);
            observer = new WeakReference<>(tree);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            stopObserving();
            closeFollowsCarrier = false;
            reset();
        }

        void close() {
            View view = right.get();
            if (view != null) view.removeOnAttachStateChangeListener(this);
            stopObserving();
            reset();
        }

        private void stopObserving() {
            var tree = observer.get();
            if (tree != null && tree.isAlive()) {
                tree.removeOnPreDrawListener(this);
                tree.removeOnGlobalLayoutListener(layout);
            }
            observer.clear();
        }

        @Override public boolean onPreDraw() {
            View rightView = right.get(), label = carrier.get(), fake = mirror.get();
            float fraction = controls ? controlsFraction : notificationFraction;
            boolean previouslyScrolled = carrierScrolled;
            if (!enabled() || rightView == null || label == null || fake == null || rightView.getWidth() <= 0) {
                if (!Float.isNaN(previousFraction)) reset();
                return true;
            }
            if (fraction == 0 && Float.isNaN(previousFraction) && effectiveAlpha(fake) <= 0
                    && !nativeSwitch.getAsBoolean()) return true;
            int scroll = controls ? verticalScroll(label) : 0;
            carrierScrolled = fraction == 1 && scroll != 0;
            boolean keyguard = controls && keyguardVisible.getAsBoolean();
            boolean switching = !keyguard && (nativeSwitch.getAsBoolean() || fraction > 0 && otherPanelVisible());
            if (!switching && fraction == 0 && Float.isNaN(previousFraction) && effectiveAlpha(fake) <= 0)
                return true;
            if (!switching && previousSwitching && fraction == 0 && !keyguard) {
                // A completed switch leaves this panel closed. It does not
                // have a status-bar handoff to finish.
                reset();
                return true;
            }
            boolean handoff = fraction < HOME_HANDOFF_FRACTION;
            boolean rightShown = rightView.isShown();
            if (fraction != 0 && !rightShown && (!handoff || Float.isNaN(previousFraction)) && effectiveAlpha(fake) <= 0) {
                if (!Float.isNaN(previousFraction)) reset();
                return true;
            }
            View anchor = commonAncestor(rightView, label);
            View common = anchor == null ? null : commonAncestor(anchor, fake);
            if (!(common instanceof ViewGroup host) || host.getWidth() <= 0) { reset(); return true; }
            boolean wide = host.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            int rotation = host.getDisplay() == null ? 0 : host.getDisplay().getRotation();
            if (lastWidth != host.getWidth() || lastRotation != rotation || wide != landscape) {
                if (lastWidth >= 0) reset();
                lastWidth = host.getWidth();
                lastRotation = rotation;
                landscape = wide;
                rowCells = null;
                cachedCarrier.clear();
                closeFollowsCarrier = false;
            }
            if (controls && fraction == 1) {
                // Closing can reset the scroll before the carrier has a chance
                // to draw again. Use the viewport from the fully open panel.
                TextView text = carrierScrolled ? carrierLabel(label, host) : null;
                closeFollowsCarrier = text != null && !hasVisibleBounds(text, carrierClip);
            }
            // An offscreen row fades with the carrier. Only a visible, scrolled
            // control-center header participates in the native matrix handoff.
            overlay.scroll = switching || keyguard || closeFollowsCarrier ? 0 : scroll;
            overlay.returnY = ControlCenterIconMotion.realOffset(overlay.scroll, fraction, false);
            // A fast close can report zero while the system mirror is still
            // travelling. Let it reach the status bar before handing X back.
            View previousSource = lastSource.get();
            float wideProgress = fraction;
            if (landscape && fraction < 1 && !keyguard && !switching) {
                // ColorOS translates the wrapper of SystemIconFakeFrame. Older
                // layouts may put the frame itself directly in the header.
                View wrapper = parent(fake);
                float mirrorSlide = wrapper == null || wrapper == host
                        ? fake.getTranslationX() : wrapper.getTranslationX();
                wideProgress = ShadeMotion.wideTravel(fraction, mirrorSlide, rightView.getTranslationX());
            }
            boolean settling = fraction == 0 && !keyguard && !switching && rightShown
                    && !closeFollowsCarrier && previousSource != null && previousSource.isAttachedToWindow()
                    && effectiveAlpha(fake) > 0
                    && (landscape ? wideProgress > 0
                            : relativeTop(fake, host) + overlay.returnY > relativeTop(previousSource, host) + 1);
            if (!switching && !settling && (fraction == 0 || !rightShown && (handoff || effectiveAlpha(fake) > 0))) {
                if (!keyguard && !closeFollowsCarrier) {
                    try { finishAtHome(rightView, fake, host); }
                    catch (ReflectiveOperationException | RuntimeException unavailable) { reset(); failure.accept(unavailable); }
                    return true;
                }
                // The native carrier fade can outlast the panel's position update.
                if (!rightShown || visibleAlpha(label, host) <= 0) { reset(); return true; }
            }
            float rightX = relativeLeft(rightView, host), carrierX = relativeLeft(label, host);
            float scale = scaleX(rightView);
            if (!switching && fraction == 1 && previousFraction == 1 && keyguard == previousKeyguard
                    && switching == previousSwitching && carrierScrolled == previouslyScrolled
                    && !laidOut && seenRevision == iconRevision
                    && previousRightX == rightX && previousCarrierX == carrierX && previousScale == scale
                    && previousGeometry == geometry()
                    && !overlay.invalidateMotion()) return true;
            previousFraction = fraction;
            if (keyguard != previousKeyguard) overlay.handedBack.clear();
            previousKeyguard = keyguard;
            previousSwitching = switching;
            previousRightX = rightX;
            previousCarrierX = carrierX;
            previousScale = scale;
            if (laidOut || seenRevision != iconRevision) panelGroups.clear();
            laidOut = false;
            seenRevision = iconRevision;
            try { place(rightView, label, fake, host, carrierX, fraction, wideProgress, keyguard, switching); }
            catch (ReflectiveOperationException | RuntimeException unavailable) { reset(); failure.accept(unavailable); }
            return true;
        }

        private boolean otherPanelVisible() {
            for (Row peer : rows.values()) {
                if (peer.controls == controls) continue;
                View label = peer.carrier.get(), panel = peer.right.get();
                if (label != null && panel != null && panel.isShown()
                        && (peer.controls ? peer.controlsFraction : notificationFraction) > HOME_HANDOFF_FRACTION
                        && effectiveAlpha(label) > 0) return true;
            }
            return false;
        }

        private void place(View rightView, View label, View fake, ViewGroup host, float carrierX, float fraction,
                           float wideProgress, boolean keyguard, boolean switching) throws ReflectiveOperationException {

            List<Member> members = new ArrayList<>();
            if (panelGroups.isEmpty()) findGroups(rightView, panelGroups);
            for (var ref : panelGroups) {
                ViewGroup group = ref.get();
                if (group != null && group.isShown()) collectPanel(group, members);
            }
            if (fraction == 1) {
                tracked.clear();
                for (Member member : members) tracked.add(new WeakReference<>(member.view));
                previousGeometry = geometry();
            }
            Object source = mirrorSource.invoke(fake);
            View original = source instanceof View view && view.isAttachedToWindow() ? view : null;
            if (original != null && lastSource.get() != original) lastSource = new WeakReference<>(original);
            Map<Key, View> originals = new HashMap<>();
            if (original != null) collectHome(original, originals, new HashMap<>());

            float hostX = screenX(host), hostScale = scaleX(host);
            float end = Float.NEGATIVE_INFINITY;
            View lastGroup = null;
            for (Member member : members) {
                View group = parent(member.view);
                if (group != null && group != lastGroup) {
                    lastGroup = group;
                    end = Math.max(end, hostX + layoutX(group, host) * hostScale
                            + (group.getWidth() - group.getPaddingRight()) * scaleX(group));
                }
            }
            float gap = host.getResources().getDisplayMetrics().density * 4;
            TextView text = label.isShown() ? carrierLabel(label, host) : null;
            float textEdge = text == null ? Float.NaN : textRight(text);
            float carrierEnd = text == null ? Float.NaN : layoutX(text, host) + textEdge;
            boolean hasCarrier = Float.isFinite(carrierEnd);
            float start = hasCarrier ? hostX + carrierEnd * hostScale + gap
                    : hostX + Math.max(0, host.getWidth() * hostScale - (end - hostX));
            if (landscape) {
                var insets = host.getRootWindowInsets();
                if (insets != null && insets.getDisplayCutout() != null) {
                    var cutout = insets.getDisplayCutout();
                    float windowX = screenX(host.getRootView());
                    start = Math.max(start, windowX + cutout.getSafeInsetLeft());
                    end = Math.min(end, windowX + host.getRootView().getWidth() - cutout.getSafeInsetRight());
                }
            }
            float carrierShift = (carrierX - layoutX(label, host)) * hostScale;
            StatusIconConfig cfg = config.get();
            boolean orderedLock = keyguard && cfg.ordersKeyguard();
            IconOrder saved = cfg.homeOrder();
            boolean volume = false, mute = false;
            var cells = new ArrayList<IconOrderPlan.Cell>(members.size());
            for (int i = 0; i < members.size(); i++) {
                Member member = members.get(i);
                volume |= "volume".equals(member.slot);
                mute |= "mute".equals(member.slot);
            }
            if (volume && !mute) saved = saved.ringerSlot();
            for (int i = 0; i < members.size(); i++) {
                Member member = members.get(i);
                cells.add(new IconOrderPlan.Cell(i, member.slot, member.width,
                        (orderedLock ? cfg.keyguardFollow() : landscape) && !saved.onLeft(member.slot)
                                && cfg.shade(member.view, member.slot)));
            }
            // The handoff moves both rows every frame, but the target layout
            // usually stays fixed. Cache only dimensions and IDs, never Views.
            if (!saved.equals(rowOrder) || start != rowStart || end != rowEnd || gap != rowGap || !cells.equals(rowCells)) {
                rowPositions = landscape ? landscapePositions(saved, cells, start, end, gap,
                        hostX + host.getWidth() * hostScale * .5f) : positions(saved, cells, start, end, gap);
                rowOrder = saved;
                rowCells = cells;
                rowStart = start;
                rowEnd = end;
                rowGap = gap;
            }
            var positions = rowPositions;
            // During a panel switch the native right row and the carrier can
            // move and become visible independently. Place left icons from the
            // carrier's actual text position even before the whole row can fit.
            // An open vertical panel scrolls the carrier separately from the
            // mirror/right row. Keep the same anchor used during a panel switch.
            boolean carrierDriven = switching || carrierScrolled || closeFollowsCarrier;
            TextView carrierText = carrierDriven ? text : null;
            float carrierScale = carrierText == null ? 1 : scaleX(carrierText);
            var switchingLeft = carrierText == null ? Map.<Integer, IconOrderPlan.Position>of()
                    : switchingLeftPositions(saved, members, carrierText, host, hostX, hostScale, carrierScale, gap, textEdge);
            Map<View, Float> real = new IdentityHashMap<>(), copy = new IdentityHashMap<>();
            Map<View, Boolean> suppressReal = new IdentityHashMap<>();
            var nextTransfers = java.util.Collections.newSetFromMap(new IdentityHashMap<View, Boolean>());
            coveredMirrors.clear();
            statusBarOnly.clear();
            float blend = homeBlend(fraction);
            overlay.progress = fraction;
            boolean movingLeft = !keyguard && !carrierDriven && fraction < 1
                    && originals.values().stream().anyMatch(home::onLeft);
            updateNotificationMotion(host, movingLeft);
            textBounds.setEmpty();
            if (movingLeft && text != null && hasVisibleBounds(text, carrierClip)) {
                textBounds.set(carrierClip);
                textBounds.right = Math.min(textBounds.right, textEdge);
                matrix.reset();
                text.transformMatrixToGlobal(matrix);
                host.transformMatrixToLocal(matrix);
                matrix.mapRect(textBounds);
            }
            float motion = Float.NaN;
            float labelOpacity = 1;
            float carrierDx = 0;
            boolean crossing = false;
            if (blend == 0) overlay.handedBack.clear();
            List<OverlayIcon> overlayIcons = new ArrayList<>();
            Map<String, Integer> counts = new HashMap<>();
            List<View> matchedSources = new ArrayList<>(members.size());
            for (Member member : members) {
                Key key = new Key(member.slot, counts.merge(member.slot, 1, Integer::sum) - 1);
                matchedSources.add(originals.remove(key));
            }
            boolean hasHomeOnlyRightIcon = !switching && !keyguard && originals.values().stream()
                    .anyMatch(view -> !home.onLeft(view) && !home.overflowedOnLeft(view)
                            && visibleAlpha(view, original) > 0);
            float fakeScale = original == null ? 1 : scaleX(fake);
            float sourceScale = original == null ? 1 : scaleX(original);
            float originalX = original == null ? 0 : screenX(original);
            float mirrorX = original == null ? 0 : screenX(fake)
                    + (fake.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 0 : (fake.getWidth() - original.getWidth()) * fakeScale);
            View rightParent = parent(rightView);
            float nativeRightSlide = rightView == host || rightParent == null ? 0
                    : rightView.getTranslationX() * scaleX(rightParent);
            // Keep the ordinary native clipping if the row cannot be safely matched.
            if (!carrierDriven && positions.size() != members.size() && (!landscape || positions.isEmpty())) {
                reset(); return;
            }
            // All siblings share these transforms for this pre-draw. Sample them
            // again on the next frame so the OEM spring and scroll stay in control.
            lastGroup = null;
            float parentX = 0, parentScale = 1, groupShift = 0;
            View lastHomeGroup = null;
            float homeScale = 1;
            boolean mirrorVisible = visibleAlpha(fake, host) > 0;
            for (int i = 0; i < members.size(); i++) {
                Member member = members.get(i);
                View from = matchedSources.get(i);
                View parent = member.view.getParent() instanceof View view ? view : null;
                if (parent == null) continue;
                if (parent != lastGroup) {
                    lastGroup = parent;
                    parentX = relativeLeft(parent, host);
                    parentScale = scaleX(parent);
                    groupShift = (parentX - layoutX(parent, host)) * hostScale;
                }
                var position = positions.get(i);
                if (carrierDriven && saved.onLeft(member.slot) && (position == null || position.onLeft())) {
                    suppressReal.put(member.view, true);
                    if (from != null) coveredMirrors.add(from);
                    var anchored = switchingLeft.get(i);
                    if (anchored != null) {
                        float destination = anchored.left() + (home.styled(member.view) ? 0 : member.view.getPaddingLeft() * carrierScale);
                        real.put(member.view, (destination - screenX(member.view)) / parentScale);
                        overlayIcons.add(new OverlayIcon(member.view, null, null, null, carrierText,
                                (destination - hostX) / hostScale, false, 0, true, true));
                    }
                    continue;
                }
                if (position == null) {
                    if (landscape && saved.onLeft(member.slot)) {
                        suppressReal.put(member.view,true);
                        if (from != null) coveredMirrors.add(from);
                    }
                    continue;
                }
                boolean followsCarrier = position.onLeft() && hasCarrier;
                float target = position.left() + member.leading;
                // The keyguard mirror and panel already travel with the battery.
                // Expand the same slots within that row. The bound HOME copy can
                // follow this position but its own coordinates must not drive it.
                boolean lockRight = orderedLock && !position.onLeft();
                float nativeX = lockRight ? hostX + relativeLeft(member.view, host) * hostScale : screenX(member.view);
                float shift = followsCarrier ? carrierShift : groupShift;
                boolean movingRight = !keyguard && !position.onLeft();
                // Both wide headers already move the battery and the entire right
                // row together. Sort within that row and keep the HOME display list
                // intact: a panel overlay can disappear a frame before HOME redraws.
                if (landscape && !position.onLeft() && (from == null || !home.onLeft(from))) {
                    float rowX = target + groupShift + position.compactDx() * (1 - fraction);
                    real.put(member.view, (rowX - nativeX) / parentScale);
                    continue;
                }
                float panelX = target + shift - (movingRight ? nativeRightSlide : 0);
                if (lockRight) panelX += position.compactDx() * (1 - fraction);
                boolean panelAnchor = lockRight || movingRight && switching;
                float destination;
                boolean borrowed = false;
                boolean shadeOnly = config.get().shade(member.view,member.slot);
                boolean fadeInPlace = position.onLeft() && (keyguard || from == null || shadeOnly
                        || home.overflowedOnLeft(from) || Float.valueOf(0f).equals(home.alpha(from)));
                Float homeOffset = fadeInPlace || from == null ? null : home.offset(from, 0);
                if (fadeInPlace) {
                    // This left-side slot has no visible HOME icon to animate from.
                    destination = target + shift;
                    if (from != null) coveredMirrors.add(from);
                } else if (homeOffset != null && !Float.valueOf(0f).equals(home.alpha(from))) {
                    View homeParent = from.getParent() instanceof View view ? view : from;
                    float fromX = screenX(from);
                    if (lastHomeGroup != homeParent) {
                        lastHomeGroup = homeParent;
                        homeScale = scaleX(homeParent);
                    }
                    float departure = fromX + home.shadeDepartureOffset(from, homeOffset) * homeScale;
                    if (movingLeft && position.onLeft() && home.onLeft(from)) {
                        // Match the rendered row even if the OEM progress callback
                        // has already run ahead of the closing spring.
                        if (!Float.isFinite(motion)) {
                            motion = landscape ? wideProgress
                                    : overlay.motion(host, from, original, fake, member.view, fraction);
                            overlay.progress = motion;
                        }
                        float x0 = (departure - hostX) / hostScale;
                        if (overlay.followsNotifications) {
                            unit[0] = x0; unit[1] = 0;
                            overlay.notificationMotion.mapPoints(unit);
                            x0 = unit[0];
                        }
                        float x1 = textBounds.isEmpty() ? (panelX - hostX) / hostScale
                                : textBounds.right + (gap + target - start) / hostScale;
                        crossing |= overlay.followsNotifications;
                        float pathX = interpolate(x0, x1, landscape
                                ? ShadeMotion.wideHorizontal(motion) : ShadeMotion.horizontal(motion));
                        if (landscape && !textBounds.isEmpty()) {
                            // Keep the native title fade. Slide its trailing edge
                            // with the glyph instead of pinning the glyph until
                            // the last nonzero alpha frame.
                            float drawnX = interpolate(pathX, (departure - hostX) / hostScale, homeBlend(motion));
                            carrierDx = Math.min(carrierDx, drawnX - x1);
                        } else if (!landscape && hasCarrier) {
                            labelOpacity = Math.min(labelOpacity, ShadeMotion.carrier((x1 - pathX) * hostScale, gap));
                        }
                        destination = hostX + pathX * hostScale;
                    } else destination = panelAnchor ? panelX : interpolate(departure, panelX, fraction);
                    float nativeMirrorX = mirrorX + (fromX - originalX) / sourceScale * fakeScale;
                    float localScale = fakeScale * homeScale / sourceScale;
                    copy.put(from, (destination - nativeMirrorX) / localScale);
                    borrowed = true;
                } else {
                    // Shade-only and panel-specific icons retain the OEM fade and slide.
                    destination = panelAnchor ? panelX : interpolate(nativeX, target + shift, fraction);
                }
                real.put(member.view, (destination - nativeX) / parentScale);
                // Cell width includes spacing. Only the rendered view needs to
                // fit, and screen-coordinate rounding must not change draw ownership.
                float clipLeft = hostX + parentX * hostScale;
                // A HOME-only icon leaves different spacing in the two native rows.
                // Keep shared right icons on one path until the HOME mirror fades out.
                boolean sharedRightHandoff = !keyguard && borrowed && !position.onLeft() && !home.onLeft(from)
                        && (hasHomeOnlyRightIcon || shadeOnly && !switching)
                        && mirrorVisible;
                boolean drawOverlay = sharedRightHandoff || position.onLeft() || borrowed && home.onLeft(from)
                        || outsideIconGroup(destination, member.view.getWidth() * member.scale,
                                clipLeft, parent.getWidth() * parentScale);
                if (movingRight && "wifi".equals(member.slot) && Log.isLoggable("COSIconDraw", Log.DEBUG)) {
                    Log.d("COSIconDraw", "QS wifi p=" + fraction + " overlay=" + drawOverlay
                            + " rightX=" + screenX(parent) + " x=" + destination + " y=" + relativeTop(member.view, host)
                            + " fakeY=" + relativeTop(fake, host) + " realAlpha=" + visibleAlpha(member.view, host)
                            + " fakeAlpha=" + visibleAlpha(fake, host));
                }
                if (drawOverlay) {
                    if (sharedRightHandoff) copy.remove(from);
                    suppressReal.put(member.view, true);
                    float blendToHome = borrowed && home.onLeft(from) ? homeBlend(overlay.progress) : 0;
                    if (borrowed) {
                        coveredMirrors.add(from);
                        if (!home.drawnAtRoot(from) && blendToHome == 0
                                && (mirrorVisible || visibleAlpha(member.view, host) > 0))
                            nextTransfers.add(from);
                    }
                    overlayIcons.add(new OverlayIcon(member.view, borrowed ? from : null, original, fake,
                            followsCarrier && (fadeInPlace || fraction == 1) ? label : null,
                            (destination - hostX) / hostScale, false, blendToHome,
                            followsCarrier && (fadeInPlace || fraction == 1), false));
                }
            }
            notificationOpacity(!crossing ? 1 : landscape
                    ? ShadeMotion.wideNotifications(motion) : ShadeMotion.notifications(motion));
            View carrierParent = parent(label);
            moveCarrier(carrierDx == 0 || carrierParent == null ? 0 : carrierDx * hostScale / scaleX(carrierParent),
                    labelOpacity);
            // A status-only glyph has no destination in the carrier row.
            if (original != null) for (View from : originals.values()) {
                if (!home.onLeft(from) && !home.overflowedOnLeft(from)) continue;
                coveredMirrors.add(from);
                statusBarOnly.add(from);
                if (carrierDriven || keyguard || fraction == 1 || home.overflowedOnLeft(from)) continue;
                if (blend == 0 && mirrorVisible) nextTransfers.add(from);
                if (ShadeMotion.exit(overlay.progress) < 1)
                    overlayIcons.add(new OverlayIcon(null, from, original, fake, null, 0, true, 0, false, false));
            }
            for (View child : leftReal.keySet()) suppressedReal.remove(child);
            leftReal.clear(); leftReal.putAll(suppressReal); suppressedReal.putAll(suppressReal);
            replaceTransfers(nextTransfers);
            presentOverlay(host, overlayIcons);
            if (!offsets.equals(real)) {
                for (View child : offsets.keySet()) realOffsets.remove(child);
                offsets.clear(); offsets.putAll(real);
                realOffsets.putAll(real);
                rightView.invalidate();
                for (var ref : panelGroups) {
                    ViewGroup group = ref.get();
                    if (group != null && group != rightView) group.invalidate();
                }
            }
            if (!mirrorOffsets.equals(copy)) {
                mirrorOffsets.clear(); mirrorOffsets.putAll(copy);
                fake.invalidate();
            }
            // A right-only order is applied even when no left notification mirror is needed.
            if (fraction > 0 && !saved.equals(IconOrder.EMPTY) && (!real.isEmpty() || !overlayIcons.isEmpty()))
                DiagnosticPoint.ICON_SHADE_HANDOFF.observed();
        }

        private Map<Integer, IconOrderPlan.Position> switchingLeftPositions(IconOrder order, List<Member> members,
                TextView text, ViewGroup host, float hostX, float hostScale, float carrierScale, float gap, float textEdge) {
            float start = screenX(text) + (textEdge + gap) * carrierScale;
            float end = hostX + host.getWidth() * hostScale;
            var cells = new ArrayList<IconOrderPlan.Cell>();
            for (int index = 0; index < members.size(); index++) {
                Member member = members.get(index);
                if (order.onLeft(member.slot)) {
                    View icon = member.view;
                    float width = (icon.getWidth() + (home.styled(icon) ? 0 : icon.getPaddingLeft() + icon.getPaddingRight())) * carrierScale;
                    cells.add(new IconOrderPlan.Cell(index, member.slot, width, false));
                } else if (visibleAlpha(member.view, host) > 0) {
                    end = Math.min(end, screenX(member.view) - gap * carrierScale);
                }
            }
            Map<Integer, IconOrderPlan.Position> result = new HashMap<>();
            IconOrderPlan.place(order.left(), cells, start, Math.max(start, end), true, result);
            return result;
        }

        private void finishAtHome(View rightView, View fake, ViewGroup host) throws ReflectiveOperationException {
            Object source = mirrorSource.invoke(fake);
            View original = source instanceof View current ? current : lastSource.get();
            if (effectiveAlpha(host) <= 0 || original == null || !original.isAttachedToWindow()) {
                reset();
                return;
            }
            // The clear-all path can hide the native mirror before the separate
            // status bar has drawn. Leave the ordered overlay at its HOME position.
            replaceTransfers(java.util.Set.of());
            previousFraction = 0;
            notificationOpacity(1);
            moveCarrier(0, 1);
            Map<Key, View> originals = new HashMap<>();
            collectHome(original, originals, new HashMap<>());
            List<OverlayIcon> tail = new ArrayList<>();
            var covered = java.util.Collections.newSetFromMap(new IdentityHashMap<View, Boolean>());
            boolean mirrorShowing = effectiveAlpha(fake) > 0;
            for (View from : originals.values()) {
                if (!home.onLeft(from)) continue;
                covered.add(from);
                boolean mirrorOnly = statusBarOnly.contains(from);
                if ((mirrorOnly || home.drawnAtRoot(from)) ? mirrorShowing : !overlay.homeTookOver(from))
                    tail.add(new OverlayIcon(null, from, original, fake, null, 0, mirrorOnly,
                            mirrorOnly ? 0 : 1, false, false));
            }
            if (!coveredMirrors.equals(covered)) {
                coveredMirrors.clear();
                coveredMirrors.addAll(covered);
                fake.invalidate();
            }
            if (tail.isEmpty() && effectiveAlpha(fake) <= 0 && effectiveAlpha(rightView) <= 0) {
                reset();
                return;
            }
            overlay.progress = 0;
            if (!overlay.entries.equals(tail) || !tail.isEmpty() && overlayHost != host) presentOverlay(host, tail);
            else overlay.invalidateMotion();
        }

        private void updateNotificationMotion(ViewGroup host, boolean moving)
                throws ReflectiveOperationException {
            View fake = notificationMirror.get();
            View source = null;
            if (moving) {
                if (fake != null && fake.isLaidOut() && commonAncestor(fake, host) == host
                        && mirrorSource.invoke(fake) instanceof View view && view.isAttachedToWindow()
                        && view.isLaidOut()) source = view;
                boolean matched = source != null;
                if (!Boolean.valueOf(matched).equals(lastNotificationMotion)) {
                    lastNotificationMotion = matched;
                    DiagnosticReporter.detail(DiagnosticPoint.ICON_SHADE_HANDOFF,
                            matched ? DiagnosticPoint.State.ACTIVE : DiagnosticPoint.State.PARTIAL,
                            (controls ? "controls: " : "notifications: ")
                                    + (matched ? "notification mirror motion" : "system icon mirror fallback"));
                }
            }
            overlay.updateNotificationMotion(host, fake, source, notificationInset);
        }

        void releaseHome(boolean closed) {
            // Invalidate the status-bar window from the OEM progress callback,
            // before the shade's own traversal can retire its last frame.
            if (closed) {
                replaceTransfers(java.util.Set.of());
                return;
            }
            if (transferring.stream().noneMatch(home::onLeft)) return;
            var stillCovered = java.util.Collections.newSetFromMap(new IdentityHashMap<View, Boolean>());
            for (View source : transferring) if (!home.onLeft(source)) stillCovered.add(source);
            replaceTransfers(stillCovered);
        }

        private void replaceTransfers(java.util.Set<View> next) {
            // The normal status-bar window can remain drawable for part of the OEM
            // crossfade. Once the panel can paint a moved icon, give it sole ownership.
            for (View child : transferring) {
                if (!next.contains(child)) {
                    Integer count = transferredSources.computeIfPresent(child, (key, owners) -> owners > 1 ? owners - 1 : null);
                    if (count == null) {
                        invalidateParent(child);
                        home.invalidateRoot(child);
                    }
                }
            }
            for (View child : next) {
                if (!transferring.contains(child) && transferredSources.merge(child, 1, Integer::sum) == 1) {
                    invalidateParent(child);
                    home.invalidateRoot(child);
                }
            }
            transferring.clear(); transferring.addAll(next);
        }

        private void presentOverlay(ViewGroup host, List<OverlayIcon> entries) {
            if (overlayHost != host || entries.isEmpty()) {
                if (overlayHost != null) overlayHost.getOverlay().remove(overlay);
                overlayHost = null;
            }
            if (!entries.isEmpty() && overlayHost == null) {
                overlayHost = host;
                host.getOverlay().add(overlay);
            }
            overlay.host = overlayHost;
            overlay.entries = entries;
            overlay.setBounds(0, 0, host.getWidth(), host.getHeight());
            overlay.invalidateSelf();
        }

        private void clearPlacement() {
            notificationOpacity(1);
            moveCarrier(0, 1);
            for (View child : offsets.keySet()) {
                realOffsets.remove(child);
                invalidateParent(child);
            }
            offsets.clear(); mirrorOffsets.clear(); coveredMirrors.clear(); statusBarOnly.clear();
            View view = mirror.get();
            if (view != null) view.invalidate();
            for (View child : leftReal.keySet()) suppressedReal.remove(child);
            leftReal.clear();
            replaceTransfers(java.util.Set.of());
        }

        void reset() {
            tracked.clear();
            panelGroups.clear();
            cachedCarrier.clear();
            previousFraction = Float.NaN;
            previousSwitching = false;
            lastSource.clear();
            clearPlacement();
            if (overlayHost != null) overlayHost.getOverlay().remove(overlay);
            overlayHost = null;
            overlay.host = null;
            overlay.entries = List.of();
            overlay.handedBack.clear();
        }
    }

    private final class RowOverlay extends Drawable {
        private final Matrix real = new Matrix(), mirror = new Matrix(), frame = new Matrix();
        private final Matrix notificationMotion = new Matrix(), nextNotificationMotion = new Matrix();
        private final float[] point = new float[2];
        private ViewGroup host;
        private List<OverlayIcon> entries = List.of();
        private final java.util.Set<View> handedBack = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        private long geometry;
        private final boolean controls;
        private boolean followsNotifications;
        private int scroll;
        private float returnY;
        float progress;

        RowOverlay(boolean controls) { this.controls = controls; }

        float motion(ViewGroup parent, View from, View source, View fake, View to, float raw) {
            float a = visibleAlpha(to, parent);
            float b = visibleAlpha(from, source) * visibleAlpha(fake, parent);
            if (a + b <= 0) return raw;
            real.reset();
            to.transformMatrixToGlobal(real);
            float rowY = centerY(real, to);
            mirror.reset();
            from.transformMatrixToGlobal(mirror);
            float homeY = centerY(mirror, from);
            if (b > 0) {
                source.transformMatrixToLocal(mirror);
                frame.reset();
                fake.transformMatrixToGlobal(frame);
                mirror.postConcat(frame);
                rowY = interpolate(rowY, centerY(mirror, from), b / (a + b));
            }
            float density = parent.getResources().getDisplayMetrics().density;
            float restY = layoutY(to, to.getRootView()) + to.getHeight() * .5f;
            // Track the unscrolled spring for X. The visible travel can be
            // zero or even negative when the row is near the top of the screen.
            return ShadeMotion.travel(raw, (rowY + scroll - homeY) / density, (restY + scroll - homeY) / density);
        }

        void updateNotificationMotion(ViewGroup host, View fake, View source, int inset) {
            boolean previous = followsNotifications;
            // The fake frame may already be transparent while its position is still
            // needed to follow the expanding clock. Opacity must not change the path.
            followsNotifications = source != null;
            if (followsNotifications) {
                // Project an ordered HOME position through NotificationFakeFrame's
                // own canvas inset and the current transforms of both views.
                nextNotificationMotion.reset();
                host.transformMatrixToGlobal(nextNotificationMotion);
                source.transformMatrixToLocal(nextNotificationMotion);
                int offset = fake.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                        ? fake.getWidth() - source.getWidth() - inset : inset;
                nextNotificationMotion.postTranslate(offset, 0);
                frame.reset();
                fake.transformMatrixToGlobal(frame);
                host.transformMatrixToLocal(frame);
                nextNotificationMotion.postConcat(frame);
                if (!notificationMotion.equals(nextNotificationMotion)) {
                    notificationMotion.set(nextNotificationMotion);
                    invalidateSelf();
                }
            }
            if (previous != followsNotifications) invalidateSelf();
        }

        boolean homeTookOver(View view) {
            // Follow the native bar once its window starts drawing. Keeping a
            // second copy alive during the native fade makes its opacity pulse.
            if (!transferredSources.containsKey(view) && effectiveAlpha(view) >= 1f / 255f)
                handedBack.add(view);
            return handedBack.contains(view);
        }

        // The control center's vertical translation can keep settling after its X
        // handoff has completed. Invalidate the recorded drawing when it moves.
        boolean invalidateMotion() {
            if (host == null) return false;
            host.getLocationOnScreen(location);
            int hostY = location[1];
            long signature = 1;
            for (OverlayIcon icon : entries) {
                if (icon.statusBarOnly || icon.homeBlend > 0) {
                    signature = 31 * signature + Float.floatToIntBits(effectiveAlpha(host));
                    signature = 31 * signature + Float.floatToIntBits(effectiveAlpha(icon.mirrorIcon));
                    signature = 31 * signature + Float.floatToIntBits(homeX(icon.mirrorIcon) - screenX(host));
                    icon.mirrorIcon.getLocationOnScreen(location);
                    signature = 31 * signature + location[1] - hostY;
                }
                if (icon.view != null) {
                    icon.view.getLocationOnScreen(location);
                    signature = 31 * signature + location[1] - hostY;
                }
                if (icon.followCarrierMotion) {
                    signature = 31 * signature + Float.floatToIntBits(relativeTop(icon.carrier, host));
                }
                signature = 31 * signature + Float.floatToIntBits(realAlpha(icon));
                if (icon.mirrorIcon != null && visibleAlpha(icon.fake, host) > 0) {
                    icon.fake.getLocationOnScreen(location);
                    signature = 31 * signature + location[1] - hostY;
                    signature = 31 * signature + Float.floatToIntBits(visibleAlpha(icon.fake, host));
                }
            }
            if (signature == geometry) return false;
            geometry = signature;
            invalidateSelf();
            return true;
        }

        @Override public void draw(Canvas canvas) {
            if (!enabled() || host == null) return;
            for (OverlayIcon icon : entries) {
                float realAlpha = icon.view == null ? 0 : realAlpha(icon) * overlayAlpha.apply(icon.view);
                float mirrorAlpha = icon.mirrorIcon == null ? 0
                        : visibleAlpha(icon.mirrorIcon, icon.source) * visibleAlpha(icon.fake, host)
                        * overlayAlpha.apply(icon.mirrorIcon);
                if (realAlpha <= 0 && mirrorAlpha <= 0 && icon.homeBlend == 0) continue;
                real.reset();
                float y = 0;
                if (icon.view != null) {
                    icon.view.transformMatrixToGlobal(real);
                    host.transformMatrixToLocal(real);
                    y = centerY(real, icon.view);
                    if (icon.alignToCarrierText) {
                        frame.reset();
                        icon.carrier.transformMatrixToGlobal(frame);
                        host.transformMatrixToLocal(frame);
                        y = centerY(frame, icon.carrier);
                        float carrierRatio = scaleX(icon.carrier) / scaleX(icon.view);
                        real.postScale(carrierRatio, carrierRatio);
                    } else if (icon.followCarrierMotion) {
                        point[0] = 0; point[1] = 0;
                        real.mapPoints(point);
                        y += layoutY(icon.view, host) - point[1]
                                + relativeTop(icon.carrier, host) - layoutY(icon.carrier, host);
                    }
                }
                if (mirrorAlpha > 0) {
                    mirror.reset();
                    icon.mirrorIcon.transformMatrixToGlobal(mirror);
                    icon.source.transformMatrixToLocal(mirror);
                    frame.reset();
                    icon.fake.transformMatrixToGlobal(frame);
                    host.transformMatrixToLocal(frame);
                    mirror.postConcat(frame);
                    float fromY = centerY(mirror, icon.mirrorIcon);
                    y = realAlpha > 0 ? interpolate(fromY, y, realAlpha / (realAlpha + mirrorAlpha)) : fromY;
                }
                // View.transformMatrixToGlobal does not include setAnimationMatrix.
                // Add the shared displacement once, after blending the two rows.
                if (scroll != 0 && !icon.followCarrierMotion) {
                    y += returnY;
                } else if (controls && !icon.statusBarOnly && icon.mirrorIcon != null && home.onLeft(icon.mirrorIcon)) {
                    frame.reset();
                    icon.mirrorIcon.transformMatrixToGlobal(frame);
                    host.transformMatrixToLocal(frame);
                    y = Math.max(y, centerY(frame, icon.mirrorIcon));
                }
                float alpha = Math.min(1, realAlpha + mirrorAlpha);
                float x = icon.localX;
                if (icon.statusBarOnly || icon.homeBlend > 0) {
                    View from = icon.mirrorIcon;
                    if (!home.onLeft(from)) continue;
                    // Status-bar-only icons and root-rendered icons use the
                    // native fake and window opacity throughout the handoff.
                    if (!icon.statusBarOnly && !home.drawnAtRoot(from)) {
                        if (homeTookOver(from)) continue;
                        float sourceAlpha = visibleAlpha(from, icon.source) * overlayAlpha.apply(from);
                        alpha = Math.max(alpha, sourceAlpha * icon.homeBlend);
                    }
                    if (alpha <= 0) continue;
                    frame.reset();
                    from.transformMatrixToGlobal(frame);
                    host.transformMatrixToLocal(frame);
                    float homeY = centerY(frame, from);
                    View owner = parent(from);
                    float homeLocalX = point[0] + (owner == null ? 0
                            : home.shadeDepartureOffset(from, 0) * scaleX(owner) / scaleX(host));
                    if (icon.statusBarOnly) {
                        float exit = ShadeMotion.exit(progress);
                        if (followsNotifications && progress > 0) {
                            point[0] = homeLocalX; point[1] = homeY;
                            notificationMotion.mapPoints(point);
                            homeLocalX = point[0];
                        }
                        float shrink = 1 - .04f * exit;
                        frame.postScale(shrink, shrink, homeLocalX + from.getWidth() / 2f, homeY);
                        drawAt(canvas, from, frame, homeLocalX + from.getWidth() * .02f * exit,
                                progress > 0 ? y : homeY, mirrorAlpha * (1 - exit));
                        continue;
                    }
                    float blend = icon.homeBlend;
                    x = interpolate(x, homeLocalX, blend);
                    if (realAlpha <= 0 && mirrorAlpha <= 0) y = homeY;
                    else if (!home.drawnAtRoot(from)) y = interpolate(y, homeY, blend);
                    if (icon.view == null || mirrorAlpha > realAlpha || blend >= .5f) {
                        drawAt(canvas, from, frame, x, y, alpha);
                        continue;
                    }
                }
                // Draw one icon at the common trajectory, using the dominant native style.
                if (realAlpha >= mirrorAlpha) drawAt(canvas, icon.view, real, x, y, alpha);
                else drawAt(canvas, icon.mirrorIcon, mirror, x, y, alpha);
            }
        }

        private float realAlpha(OverlayIcon icon) {
            if (icon.view == null) return 0;
            if (icon.carrier == null || !icon.followCarrierMotion && !icon.carrier.isShown())
                return visibleAlpha(icon.view, host);
            float carrier = carrierAlpha(icon.carrier, host, carrierClip);
            return icon.view.isShown() ? carrier * icon.view.getAlpha()
                    * icon.view.getTransitionAlpha() : 0;
        }

        private float centerY(Matrix transform, View view) {
            point[0] = 0; point[1] = view.getHeight() / 2f;
            transform.mapPoints(point);
            return point[1];
        }

        private void drawAt(Canvas canvas, View view, Matrix transform, float x, float y, float alpha) {
            centerY(transform, view);
            transform.postTranslate(x - point[0], y - point[1]);
            drawTransformed(canvas, view, transform, alpha);
        }

        private void drawTransformed(Canvas canvas, View view, Matrix transform, float alpha) {
            int saved = canvas.save();
            try {
                canvas.concat(transform);
                Icon icon = icons.get(view);
                if (icon != null && config.get().reveals(view,icon.slot))
                    IconDrawPlan.revealFromRight(canvas, 0, 0, view.getWidth(), view.getHeight(), overlayAlpha.apply(view));
                if (alpha < 1) canvas.saveLayerAlpha(0, 0, view.getWidth(), view.getHeight(), Math.round(alpha * 255));
                view.draw(canvas);
            } finally { canvas.restoreToCount(saved); }
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static int verticalScroll(View view) {
        for (View node = view; node != null; node = parent(node)) {
            if (node.getScrollY() != 0) return node.getScrollY();
        }
        return 0;
    }

    static float carrierAlpha(View view, View host, Rect visible) {
        // The overlay is drawn above its normal parent clipping. Do not paint an
        // independent copy once the carrier scrolls entirely out of view.
        return hasVisibleBounds(view, visible) ? visibleAlpha(view, host) : 0;
    }

    private static boolean hasVisibleBounds(View view, Rect visible) {
        return view.getLocalVisibleRect(visible) && !visible.isEmpty();
    }

    private static float visibleAlpha(View view, View ancestor) {
        float alpha = 1;
        for (View node = view; node != ancestor && node != null; node = parent(node)) {
            if (node.getVisibility() != View.VISIBLE) return 0;
            alpha *= node.getAlpha() * node.getTransitionAlpha();
        }
        return alpha;
    }

    private static float effectiveAlpha(View view) {
        return view.isAttachedToWindow() && view.getWindowVisibility() == View.VISIBLE ? visibleAlpha(view, null) : 0;
    }

    private float homeX(View view) {
        View owner = parent(view);
        Float offset = home.offset(view, 0);
        return screenX(view) + (offset == null || owner == null ? 0 : home.shadeDepartureOffset(view, offset) * scaleX(owner));
    }

    private void findGroups(View view, List<WeakReference<ViewGroup>> result) {
        if (!(view instanceof ViewGroup group)) return;
        if (groups.containsKey(group)) result.add(new WeakReference<>(group));
        else for (int i=0;i<group.getChildCount();i++) findGroups(group.getChildAt(i),result);
    }

    private void collectPanel(View view, List<Member> result) throws ReflectiveOperationException {
        // The root group has already passed isShown(). Check only the local
        // visibility as we descend instead of walking back to the window per icon.
        if (view.getVisibility() != View.VISIBLE || view.getWidth() <= 0) return;
        String slot = null;
        float leading = 0, width = view.getWidth();
        if (view.getParent() instanceof ViewGroup parent && groups.containsKey(parent)) {
            Icon icon = icons.get(view);
            if (icon == null || config.get().hidden(view,icon.slot,"QS") || !groups.get(parent).allows(icon.slot)
                    || !Boolean.TRUE.equals(icon.visible.invoke(view)) || Boolean.TRUE.equals(icon.blocked.invoke(view))
                    || icon.state != null && Integer.valueOf(2).equals(icon.state.invoke(view))) return;
            slot = icon.slot;
            if (!home.styled(view)) {
                leading = view.getPaddingLeft();
                width += leading + view.getPaddingRight();
            }
        }
        if (slot != null) {
            float scale = scaleX(view);
            result.add(new Member(view, slot, width * scale, leading * scale, scale));
        }
        else if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectPanel(group.getChildAt(i), result);
    }

    private void collectHome(View view, Map<Key, View> result, Map<String, Integer> counts) {
        String slot = home.slot(view);
        if (slot != null && (home.overflowedOnLeft(view) || Float.valueOf(1f).equals(home.alpha(view)))) {
            result.put(new Key(slot, counts.merge(slot, 1, Integer::sum) - 1), view);
            return;
        }
        if (icons.containsKey(view)) return; // An icon's own children are artwork, never other slots.
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectHome(group.getChildAt(i), result, counts);
    }

    static Map<Integer, IconOrderPlan.Position> positions(IconOrder order, List<IconOrderPlan.Cell> cells,
                                                         float start, float end, float gap) {
        float leftWidth = 0, totalWidth = 0;
        for (var cell : cells) {
            totalWidth += cell.width();
            if (order.onLeft(cell.slot())) leftWidth += cell.width();
        }
        // Keep the carrier gap, then reduce only the gap between the two icon
        // groups on narrow headers. A row that still cannot fit stays native.
        if (end - start + .01f < totalWidth) return Map.of();
        float split = start + leftWidth;
        float spacing = leftWidth == 0 ? 0 : Math.max(0, Math.min(gap, end - start - totalWidth));
        return IconOrderPlan.create(order, cells,
                new IconOrderPlan.Bounds(start, split, Math.min(end, split + spacing), end));
    }

    static Map<Integer, IconOrderPlan.Position> landscapePositions(IconOrder saved, List<IconOrderPlan.Cell> cells,
            float start, float end, float gap, float middle) {
        float leftWidth=0, rightWidth=0;
        for (var cell : cells) {
            if (saved.onLeft(cell.slot())) leftWidth+=cell.width();
            else rightWidth+=cell.width();
        }
        if (leftWidth == 0 || start+leftWidth <= middle && start+leftWidth+rightWidth <= end)
            return positions(saved,cells,start,end,gap);
        // A long carrier can consume the start half of the header. Keep the end
        // group anchored, packing complete left slots immediately before it.
        if (start+rightWidth > end) return Map.of();
        IconOrder order = saved.withAvailable(cells.stream().map(IconOrderPlan.Cell::slot).toList());
        Map<Integer,IconOrderPlan.Position> result = new HashMap<>();
        IconOrderPlan.place(order.right(),cells,start,end,false,result);
        IconOrderPlan.place(order.left(),cells,start,end-rightWidth,false,result);
        return result;
    }

    static float interpolate(float from, float to, float fraction) { return from + (to - from) * bounded(fraction); }

    static boolean outsideIconGroup(float iconLeft, float iconWidth, float groupLeft, float groupWidth) {
        return iconLeft < groupLeft - 1f || iconLeft + iconWidth > groupLeft + groupWidth + 1f;
    }
    private static float homeBlend(float fraction) {
        float t = bounded(1 - fraction / HOME_HANDOFF_FRACTION);
        return t * t * (3 - 2 * t);
    }

    private static float bounded(float value) { return Float.isFinite(value) ? Math.clamp(value, 0, 1) : 0; }

    private float screenX(View view) { view.getLocationOnScreen(location); return location[0]; }

    private float relativeLeft(View view, View host) {
        return relativePosition(view, host, 0);
    }

    private float relativeTop(View view, View host) {
        return relativePosition(view, host, 1);
    }

    private float relativePosition(View view, View host, int axis) {
        matrix.reset();
        view.transformMatrixToGlobal(matrix);
        host.transformMatrixToLocal(matrix);
        unit[0] = 0; unit[1] = 0;
        matrix.mapPoints(unit);
        return unit[axis];
    }

    private float scaleX(View view) {
        matrix.reset();
        view.transformMatrixToGlobal(matrix);
        unit[0] = 1; unit[1] = 0;
        matrix.mapVectors(unit);
        return unit[0] > 0.001f ? unit[0] : 1;
    }

    private static TextView carrierText(View view, View host) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView text && text.getWidth() > 0 && text.getLayout() != null
                && !text.getText().toString().isBlank()) return text;
        if (!(view instanceof ViewGroup group)) return null;
        TextView rightmost = null;
        float right = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextView text = carrierText(group.getChildAt(i), host);
            if (text == null) continue;
            float end = layoutX(text, host) + textRight(text);
            if (end > right) {
                right = end;
                rightmost = text;
            }
        }
        return rightmost;
    }

    static float textRight(TextView text) {
        float right = 0;
        for (int i = 0; i < text.getLayout().getLineCount(); i++) right = Math.max(right, text.getLayout().getLineRight(i));
        return Math.min(text.getWidth(), text.getCompoundPaddingLeft() + right - text.getScrollX());
    }

    private static View commonAncestor(View a, View b) {
        for (View x = a; x != null; x = parent(x)) {
            for (View y = b; y != null; y = parent(y)) if (x == y) return x;
        }
        return null;
    }

    private static View parent(View view) { return view.getParent() instanceof View parent ? parent : null; }

    private static float layoutX(View view, View ancestor) {
        float x = 0;
        for (View node = view; node != ancestor && node != null; node = parent(node)) {
            x += node.getLeft();
            View owner = parent(node);
            if (owner != null) x -= owner.getScrollX();
        }
        return x;
    }

    private static float layoutY(View view, View ancestor) {
        float y = 0;
        for (View node = view; node != ancestor && node != null; node = parent(node)) {
            y += node.getTop();
            View owner = parent(node);
            if (owner != null) y -= owner.getScrollY();
        }
        return y;
    }

    private static void invalidateParent(View view) {
        if (view.getParent() instanceof View parent) parent.invalidate();
    }
}
