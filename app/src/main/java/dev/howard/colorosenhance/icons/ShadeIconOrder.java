package dev.howard.colorosenhance.icons;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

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

/** Places the existing panel icons and their OEM transition mirrors along the same horizontal path. */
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
    private record Member(View view, String slot, float width, float leading) {}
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
        final Method mirrorSource;
        final boolean controls;
        final BooleanSupplier keyguardVisible;
        final Map<View, Boolean> leftReal = new WeakHashMap<>();
        final java.util.Set<View> transferring = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        final java.util.Set<View> coveredMirrors = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        final java.util.Set<View> statusBarOnly = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        WeakReference<View> lastSource = new WeakReference<>(null);
        final RowOverlay overlay;
        ViewGroup overlayHost;
        int seenRevision = -1;
        float previousFraction = Float.NaN, previousRightX, previousCarrierX, previousScale;
        boolean previousKeyguard, previousSwitching, carrierScrolled, closeFollowsCarrier;
        Boolean lastNotificationMotion;
        boolean laidOut;
        final ViewTreeObserver.OnGlobalLayoutListener layout = () -> laidOut = true;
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
            carrierScrolled = label != null && controls && fraction == 1 && scrolledVertically(label);
            if (!enabled() || rightView == null || label == null || fake == null || rightView.getWidth() <= 0) {
                if (!Float.isNaN(previousFraction)) reset();
                return true;
            }
            boolean keyguard = controls && keyguardVisible.getAsBoolean();
            boolean switching = !keyguard && (nativeSwitch.getAsBoolean() || fraction > 0 && otherPanelVisible());
            if (!switching && fraction == 0 && Float.isNaN(previousFraction)) return true;
            if (!switching && previousSwitching && fraction == 0 && !keyguard) {
                // A completed switch leaves this panel closed. It does not
                // have a status-bar handoff to finish.
                reset();
                return true;
            }
            boolean handoff = fraction < HOME_HANDOFF_FRACTION;
            boolean rightShown = rightView.isShown();
            if (fraction != 0 && !rightShown && (!handoff || Float.isNaN(previousFraction))) {
                if (!Float.isNaN(previousFraction)) reset();
                return true;
            }
            View anchor = commonAncestor(rightView, label);
            View common = anchor == null ? null : commonAncestor(anchor, fake);
            if (!(common instanceof ViewGroup host) || host.getWidth() <= 0) { reset(); return true; }
            if (controls && fraction == 1) {
                // Closing can reset the scroll before the carrier has a chance
                // to draw again. Use the viewport from the fully open panel.
                TextView text = carrierScrolled ? carrierText(label, host) : null;
                closeFollowsCarrier = text != null && !hasVisibleBounds(text, carrierClip);
            }
            if (!switching && (fraction == 0 || handoff && !rightShown)) {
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
                    && !overlay.invalidateMotion()) return true;
            previousFraction = fraction;
            if (keyguard != previousKeyguard) overlay.handedBack.clear();
            previousKeyguard = keyguard;
            previousSwitching = switching;
            previousRightX = rightX;
            previousCarrierX = carrierX;
            previousScale = scale;
            laidOut = false;
            seenRevision = iconRevision;
            try { place(rightView, label, fake, host, carrierX, fraction, keyguard, switching); }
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
                           boolean keyguard, boolean switching) throws ReflectiveOperationException {

            List<Member> members = new ArrayList<>();
            collectPanel(rightView, members);
            Object source = mirrorSource.invoke(fake);
            View original = source instanceof View view && view.isAttachedToWindow() ? view : null;
            if (original != null) lastSource = new WeakReference<>(original);
            Map<Key, View> originals = new HashMap<>();
            if (original != null) collectHome(original, originals, new HashMap<>());

            float hostX = screenX(host), hostScale = scaleX(host);
            float end = Float.NEGATIVE_INFINITY;
            for (Member member : members) {
                View group = parent(member.view);
                if (group != null)
                    end = Math.max(end, hostX + layoutX(group, host) * hostScale
                            + (group.getWidth() - group.getPaddingRight()) * scaleX(group));
            }
            float gap = host.getResources().getDisplayMetrics().density * 4;
            TextView text = label.isShown() ? carrierText(label, host) : null;
            float carrierEnd = text == null ? Float.NaN : layoutX(text, host) + textRight(text);
            boolean hasCarrier = Float.isFinite(carrierEnd);
            float start = hasCarrier ? hostX + carrierEnd * hostScale + gap
                    : hostX + Math.max(0, host.getWidth() * hostScale - (end - hostX));
            float carrierShift = (carrierX - layoutX(label, host)) * hostScale;
            IconOrder saved = config.get().homeOrder();
            if (members.stream().anyMatch(member -> "volume".equals(member.slot))
                    && members.stream().noneMatch(member -> "mute".equals(member.slot))) saved = saved.ringerSlot();
            var cells = new ArrayList<IconOrderPlan.Cell>(members.size());
            for (int i = 0; i < members.size(); i++) {
                Member member = members.get(i);
                cells.add(new IconOrderPlan.Cell(i, member.slot, member.width, false));
            }
            var positions = positions(saved, cells, start, end, gap);
            // During a panel switch the native right row and the carrier can
            // move and become visible independently. Place left icons from the
            // carrier's actual text position even before the whole row can fit.
            // An open vertical panel scrolls the carrier separately from the
            // mirror/right row. Keep the same anchor used during a panel switch.
            boolean carrierDriven = switching || carrierScrolled || closeFollowsCarrier;
            TextView carrierText = carrierDriven ? text : null;
            float carrierScale = carrierText == null ? 1 : scaleX(carrierText);
            var switchingLeft = carrierText == null ? Map.<Integer, IconOrderPlan.Position>of()
                    : switchingLeftPositions(saved, members, carrierText, host, hostX, hostScale, carrierScale, gap);
            Map<View, Float> real = new IdentityHashMap<>(), copy = new IdentityHashMap<>();
            Map<View, Boolean> suppressReal = new IdentityHashMap<>();
            var nextTransfers = java.util.Collections.newSetFromMap(new IdentityHashMap<View, Boolean>());
            coveredMirrors.clear();
            statusBarOnly.clear();
            float blend = homeBlend(fraction);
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
            float mirrorX = original == null ? 0 : screenX(fake)
                    + (fake.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 0 : (fake.getWidth() - original.getWidth()) * scaleX(fake));
            View rightParent = parent(rightView);
            float nativeRightSlide = rightView == host || rightParent == null ? 0
                    : rightView.getTranslationX() * scaleX(rightParent);
            // Keep the ordinary native clipping if the row cannot be safely matched.
            if (!carrierDriven && positions.size() != members.size()) { reset(); return; }
            for (int i = 0; i < members.size(); i++) {
                Member member = members.get(i);
                View from = matchedSources.get(i);
                View parent = member.view.getParent() instanceof View view ? view : null;
                if (parent == null) continue;
                if (carrierDriven && saved.onLeft(member.slot)) {
                    suppressReal.put(member.view, true);
                    if (from != null) coveredMirrors.add(from);
                    var position = switchingLeft.get(i);
                    if (position != null) {
                        float destination = position.left() + member.view.getPaddingLeft() * carrierScale;
                        real.put(member.view, (destination - screenX(member.view)) / scaleX(parent));
                        overlayIcons.add(new OverlayIcon(member.view, null, null, null, carrierText,
                                (destination - hostX) / hostScale, false, 0, true, true));
                    }
                    continue;
                }
                var position = positions.get(i);
                if (position == null) continue;
                boolean followsCarrier = position.onLeft() && hasCarrier;
                float target = position.left() + member.leading;
                float nativeX = screenX(member.view);
                float parentX = relativeLeft(parent, host);
                float groupShift = (parentX - layoutX(parent, host)) * hostScale;
                float shift = followsCarrier ? carrierShift : groupShift;
                boolean controlRight = controls && !keyguard && !position.onLeft();
                // ColorOS already translates the right row from the status bar.
                // Remove that slide from the endpoint before interpolating our
                // ordered mirror. A panel switch starts at the panel's own anchor.
                float panelX = target + shift - (controlRight ? nativeRightSlide : 0);
                boolean panelAnchor = controlRight && switching;
                float destination;
                boolean borrowed = false;
                boolean fadeInPlace = position.onLeft() && (keyguard || from == null
                        || home.overflowedOnLeft(from) || Float.valueOf(0f).equals(home.alpha(from)));
                Float homeOffset = fadeInPlace || from == null ? null : home.offset(from, 0);
                if (fadeInPlace) {
                    // This left-side slot has no visible HOME icon to animate from.
                    destination = target + shift;
                    if (from != null) coveredMirrors.add(from);
                } else if (homeOffset != null && !Float.valueOf(0f).equals(home.alpha(from))) {
                    View homeParent = from.getParent() instanceof View view ? view : from;
                    float departure = screenX(from) + home.shadeDepartureOffset(from, homeOffset) * scaleX(homeParent);
                    destination = panelAnchor ? panelX : interpolate(departure, panelX, fraction);
                    float sourceScale = scaleX(original);
                    float fakeScale = scaleX(fake);
                    float nativeMirrorX = mirrorX + (screenX(from) - screenX(original)) / sourceScale * fakeScale;
                    float localScale = fakeScale * scaleX(homeParent) / sourceScale;
                    copy.put(from, (destination - nativeMirrorX) / localScale);
                    borrowed = true;
                } else {
                    // Shade-only and panel-specific icons retain the OEM fade and slide.
                    destination = panelAnchor ? panelX : interpolate(nativeX, target + shift, fraction);
                }
                float parentScale = scaleX(parent);
                real.put(member.view, (destination - nativeX) / parentScale);
                // Cell width includes spacing. Only the rendered view needs to
                // fit, and screen-coordinate rounding must not change draw ownership.
                float clipLeft = hostX + parentX * hostScale;
                // A HOME-only icon leaves different spacing in the two native rows.
                // Keep shared right icons on one path until the HOME mirror fades out.
                boolean sharedRightHandoff = borrowed && !position.onLeft() && !home.onLeft(from)
                        && hasHomeOnlyRightIcon && visibleAlpha(fake, host) > 0;
                boolean drawOverlay = sharedRightHandoff || position.onLeft() || borrowed && home.onLeft(from)
                        || outsideIconGroup(destination, member.view.getWidth() * scaleX(member.view),
                                clipLeft, parent.getWidth() * parentScale);
                if (controlRight && "wifi".equals(member.slot) && Log.isLoggable("COSIconDraw", Log.DEBUG)) {
                    Log.d("COSIconDraw", "QS wifi p=" + fraction + " overlay=" + drawOverlay
                            + " rightX=" + screenX(parent) + " x=" + destination + " y=" + relativeTop(member.view, host)
                            + " fakeY=" + relativeTop(fake, host) + " realAlpha=" + visibleAlpha(member.view, host)
                            + " fakeAlpha=" + visibleAlpha(fake, host));
                }
                if (drawOverlay) {
                    if (sharedRightHandoff) copy.remove(from);
                    suppressReal.put(member.view, true);
                    float blendToHome = borrowed && home.onLeft(from) ? blend : 0;
                    if (borrowed) {
                        coveredMirrors.add(from);
                        if (!home.drawnAtRoot(from) && blendToHome == 0
                                && (visibleAlpha(member.view, host) > 0 || visibleAlpha(fake, host) > 0))
                            nextTransfers.add(from);
                    }
                    overlayIcons.add(new OverlayIcon(member.view, borrowed ? from : null, original, fake,
                            followsCarrier && (fadeInPlace || fraction == 1) ? label : null,
                            (destination - hostX) / hostScale, false, blendToHome,
                            followsCarrier && (fadeInPlace || fraction == 1), false));
                }
            }
            // Use the system-icon fade while following the notification strip's motion.
            if (original != null) for (View from : originals.values()) {
                if (!home.onLeft(from) && !home.overflowedOnLeft(from)) continue;
                coveredMirrors.add(from);
                statusBarOnly.add(from);
                if (carrierDriven || keyguard || fraction == 1 || home.overflowedOnLeft(from)) continue;
                if (!home.drawnAtRoot(from) && blend == 0 && visibleAlpha(fake, host) > 0) nextTransfers.add(from);
                overlayIcons.add(new OverlayIcon(null, from, original, fake, null, 0, true, 0, false, false));
            }
            for (View child : leftReal.keySet()) suppressedReal.remove(child);
            leftReal.clear(); leftReal.putAll(suppressReal); suppressedReal.putAll(suppressReal);
            replaceTransfers(nextTransfers);
            updateNotificationMotion(host, overlayIcons);
            presentOverlay(host, overlayIcons);
            if (!offsets.equals(real)) {
                for (View child : offsets.keySet()) realOffsets.remove(child);
                offsets.clear(); offsets.putAll(real);
                realOffsets.putAll(real);
                rightView.invalidate();
                for (View child : members.stream().map(Member::view).toList()) invalidateParent(child);
            }
            if (!mirrorOffsets.equals(copy)) {
                mirrorOffsets.clear(); mirrorOffsets.putAll(copy);
                fake.invalidate();
            }
        }

        private Map<Integer, IconOrderPlan.Position> switchingLeftPositions(IconOrder order, List<Member> members,
                TextView text, ViewGroup host, float hostX, float hostScale, float carrierScale, float gap) {
            float start = screenX(text) + (textRight(text) + gap) * carrierScale;
            float end = hostX + host.getWidth() * hostScale;
            var cells = new ArrayList<IconOrderPlan.Cell>();
            for (int index = 0; index < members.size(); index++) {
                Member member = members.get(index);
                if (order.onLeft(member.slot)) {
                    View icon = member.view;
                    float width = (icon.getWidth() + icon.getPaddingLeft() + icon.getPaddingRight()) * carrierScale;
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
            updateNotificationMotion(host, tail);
            if (!overlay.entries.equals(tail) || !tail.isEmpty() && overlayHost != host) presentOverlay(host, tail);
            else overlay.invalidateMotion();
        }

        private void updateNotificationMotion(ViewGroup host, List<OverlayIcon> entries)
                throws ReflectiveOperationException {
            View fake = notificationMirror.get();
            View source = null;
            if (entries.stream().anyMatch(OverlayIcon::statusBarOnly)) {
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

        RowOverlay(boolean controls) { this.controls = controls; }

        void updateNotificationMotion(ViewGroup host, View fake, View source, int inset) {
            boolean previous = followsNotifications;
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
                if (controls && !icon.statusBarOnly && icon.mirrorIcon != null && home.onLeft(icon.mirrorIcon)) {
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
                        if (followsNotifications) {
                            frame.postTranslate(homeLocalX - point[0], 0);
                            frame.postConcat(notificationMotion);
                            drawTransformed(canvas, from, frame, mirrorAlpha);
                        } else {
                            drawAt(canvas, from, mirror, homeLocalX, y, mirrorAlpha);
                        }
                        continue;
                    }
                    float blend = icon.homeBlend;
                    x = interpolate(x, homeLocalX, blend);
                    y = realAlpha > 0 || mirrorAlpha > 0 ? interpolate(y, homeY, blend) : homeY;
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
                if (alpha < 1) canvas.saveLayerAlpha(0, 0, view.getWidth(), view.getHeight(), Math.round(alpha * 255));
                view.draw(canvas);
            } finally { canvas.restoreToCount(saved); }
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static boolean scrolledVertically(View view) {
        for (View node = view; node != null; node = parent(node)) {
            if (node.getScrollY() != 0) return true;
        }
        return false;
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

    private void collectPanel(View view, List<Member> result) throws ReflectiveOperationException {
        if (!view.isShown() || view.getWidth() <= 0) return;
        String slot = null;
        float leading = 0, width = view.getWidth();
        if (view.getParent() instanceof ViewGroup parent && groups.containsKey(parent)) {
            Icon icon = icons.get(view);
            if (icon == null || !groups.get(parent).allows(icon.slot)
                    || !Boolean.TRUE.equals(icon.visible.invoke(view)) || Boolean.TRUE.equals(icon.blocked.invoke(view))
                    || icon.state != null && Integer.valueOf(2).equals(icon.state.invoke(view))) return;
            slot = icon.slot;
            leading = view.getPaddingLeft();
            width += leading + view.getPaddingRight();
        }
        if (slot != null) {
            float scale = scaleX(view);
            result.add(new Member(view, slot, width * scale, leading * scale));
        }
        else if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectPanel(group.getChildAt(i), result);
    }

    private void collectHome(View view, Map<Key, View> result, Map<String, Integer> counts) {
        String slot = home.slot(view);
        if (slot != null && (home.overflowedOnLeft(view)
                || home.offset(view, 0) != null && !Float.valueOf(0f).equals(home.alpha(view)))) {
            result.put(new Key(slot, counts.merge(slot, 1, Integer::sum) - 1), view);
            return;
        }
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

    private static float textRight(TextView text) {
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
