package dev.lsposed.fluidcloud;

import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationCloudStore.Entry;
import dev.lsposed.fluidcloud.NotificationAutoHideOptions.Action;
import dev.lsposed.fluidcloud.NotificationHideState.Session;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Main thread only. The host chooses the visible pill. Only the renderer publishes or removes tasks. */
final class NotificationCapsuleAutoHide implements View.OnAttachStateChangeListener {
    private final NotificationCloudFeature feature;
    private final NotificationHideState state = new NotificationHideState();
    private NotificationAutoHideOptions options = NotificationAutoHideOptions.from(Map.of());
    private CapsuleMarqueeOptions marquee = CapsuleMarqueeOptions.DEFAULTS;
    private NativeCapsuleSelection selection;
    private ViewGroup root;
    private Field contentState;
    private XposedInterface.HookHandle dispatch;
    private boolean touching, expanded, yielding;
    private boolean observing;
    private String resurfacing;
    private Session lastYield;
    private Session current;
    private View shown;
    private long scheduled = -1;
    private final Runnable timer = () -> { scheduled = -1; check(true); };
    private final Runnable resume = this::resume;
    private final ViewTreeObserver.OnPreDrawListener draw = () -> { check(false); return true; };

    NotificationCapsuleAutoHide(NotificationCloudFeature feature) { this.feature = feature; }

    boolean configure(NotificationAutoHideOptions next, CapsuleMarqueeOptions scroll, boolean reset) {
        if (!reset && options.equals(next) && marquee.equals(scroll)) return false;
        pause();
        state.clear();
        lastYield = null;
        resurfacing = null;
        options = next;
        marquee = scroll;
        stopTracking();
        if (enabled()) report();
        return true;
    }

    private boolean enabled() { return options.enabled() && feature.enabled(); }

    void host(View view) {
        if (root == view || !(view instanceof ViewGroup group)) return;
        detach();
        root = group;
        group.addOnAttachStateChangeListener(this);
        if (enabled()) {
            report();
            feature.changed();
        }
    }

    private void report() {
        feature.module.report(DiagnosticPoint.CAPSULE_AUTO_HIDE, DiagnosticPoint.State.WAITING);
    }

    void detach() {
        stopTracking();
        if (root != null) root.removeOnAttachStateChangeListener(this);
        root = null;
        expanded = false;
    }

    private void stopTracking() {
        observe(false);
        if (dispatch != null) dispatch.unhook();
        dispatch = null;
        selection = null;
    }

    @Override public void onViewAttachedToWindow(View v) { feature.changed(); }
    @Override public void onViewDetachedFromWindow(View v) { observe(false); }

    private void observe(boolean needed) {
        needed &= root != null && root.isAttachedToWindow();
        if (needed == observing) return;
        if (!needed) {
            pause();
            touching = false;
            if (root.getViewTreeObserver().isAlive()) root.getViewTreeObserver().removeOnPreDrawListener(draw);
            observing = false;
            return;
        }
        try {
            if (dispatch == null) install();
            root.getViewTreeObserver().addOnPreDrawListener(draw);
            observing = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            stopTracking();
            feature.module.report(DiagnosticPoint.CAPSULE_AUTO_HIDE, DiagnosticPoint.State.UNSUPPORTED);
            feature.failure("Notification auto-hide unavailable", unavailable);
        }
    }

    private void install() throws ReflectiveOperationException {
        ClassLoader loader = root.getClass().getClassLoader();
        selection = NativeCapsuleSelection.resolve(root, loader);
        Class<?> container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        contentState = CapsulePluginContract.state(container, ColorOs16Plugin.originalCapsule(container));
        var touch = root.getClass().getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
        dispatch = feature.module.hook(touch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (!observing || root != chain.getThisObject()) return chain.proceed();
            int action = ((MotionEvent) chain.getArg(0)).getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                touching = true;
                pause();
            }
            try {
                Object result = chain.proceed();
                if (action == MotionEvent.ACTION_DOWN && !Boolean.TRUE.equals(result)) released();
                return result;
            } finally {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) released();
            }
        });
        feature.module.report(DiagnosticPoint.CAPSULE_AUTO_HIDE, DiagnosticPoint.State.READY);
    }

    private void released() {
        touching = false;
        feature.main.removeCallbacks(resume);
        feature.main.post(resume);
    }

    void expanded(boolean open) {
        expanded = open;
        if (open) pause();
        else if (observing) feature.main.post(resume);
    }

    void lock() {
        pause();
        lastYield = null;
        resurfacing = null;
        observe(false);
    }

    void pause() {
        if (current != null) current.pause(SystemClock.uptimeMillis());
        current = null;
        shown = null;
        cancel();
        feature.main.removeCallbacks(resume);
    }

    private void cancel() {
        if (scheduled >= 0) feature.main.removeCallbacks(timer);
        scheduled = -1;
    }

    void removed(String key) {
        if (current != null && state.get(key) == current) pause();
        if (key.equals(resurfacing)) resurfacing = null;
        state.remove(key);
    }

    private NotificationHideState.Message message(StatusBarNotification sbn, Object entry) {
        Object group = feature.rules().groupApps() ? NotificationCloudGrouping.identity(sbn) : sbn.getKey();
        return new NotificationHideState.Message(sbn.getKey(), group, NotificationCloudHistory.contentStamp(sbn),
                feature.kind(entry, sbn));
    }

    List<Entry<StatusBarNotification>> update(List<Entry<StatusBarNotification>> items, Set<String> live) {
        if (!enabled()) return items;
        state.retain(live);
        boolean pending = false;
        long latestPost = Long.MIN_VALUE;
        for (var group : NotificationCloudGrouping.groups(items, feature.rules().groupApps())) {
            var newest = NotificationCloudGrouping.latest(group);
            String key = group.getFirst().key();
            boolean yielded = state.action(key) == Action.YIELD;
            var messages = group.stream().map(item -> message(item.value(), feature.originalEntry(item.key()))).toList();
            var session = state.update(messages, messages.get(group.indexOf(newest)).kind());
            if (yielded && session.finished == null && !touching && !expanded && newest.value().getPostTime() >= latestPost
                    && feature.incomingMessage(newest.value())) {
                resurfacing = key;
                latestPost = newest.value().getPostTime();
            }
            pending |= eligible(session) || session.finished == Action.YIELD;
        }
        observe(pending && feature.unlocked());
        return state.converted(items, feature.store);
    }

    void refresh() {
        if (observing && !feature.main.hasCallbacks(resume)) feature.main.post(resume);
    }

    private void resume() {
        String incoming = resurfacing;
        resurfacing = null;
        if (incoming != null && observing && !expanded && !touching && state.action(incoming) == null) try {
            feature.showYielded(incoming);
        } catch (RuntimeException | LinkageError unavailable) {
            feature.failure("Notification capsule re-selection unavailable", unavailable);
        }
        check(false);
    }

    boolean hidden(String key) { return state.hidden(key); }
    boolean retired(String key) { return state.action(key) != null; }
    boolean restored(String key) { return state.action(key) == Action.RESTORE; }
    boolean restored(Object entry, StatusBarNotification item) {
        return restored(item.getKey()) && state.matches(message(item, entry));
    }

    private boolean eligible(Session session) {
        return session != null && (session.finished == null || session.finished == Action.YIELD && !session.manual)
                && options.kinds().contains(session.kind)
                && !(session.manual && feature.module.config.keepCapsuleSelection());
    }

    void manual(String key) {
        if (!observing || yielding || !feature.unlocked()) return;
        resurfacing = null;
        var session = state.get(key);
        if (session != null && (session.finished == Action.YIELD || feature.module.config.keepCapsuleSelection())) {
            session.manual = true;
            pause();
        }
    }

    boolean yielding() { return yielding; }
    boolean tracking() { return observing; }

    private NativeCapsuleSelection.Pill visible() {
        if (!observing || touching || expanded || !feature.unlocked() || !enabled()
                || root.getDisplay() == null || root.getDisplay().getState() != Display.STATE_ON) return null;
        String key = selection.key();
        if (key == null || !eligible(state.get(key)) || !feature.store.ready(key)) return null;
        var pill = selection.selected();
        if (pill == null || !key.equals(pill.key()) || pill.view().isLayoutRequested()
                || !feature.module.mediaWaveVisible(pill.view()) || !feature.isConvertedCapsule(pill.view())) return null;
        Object content = Reflect.get(contentState, pill.view().getParent());
        return content instanceof Enum<?> value && "NORMAL".equals(value.name()) ? pill : null;
    }

    private void check(boolean timeout) {
        try {
            var pill = visible();
            if (pill == null) {
                if (lastYield != null && observing && state.get(selection.key()) != lastYield) lastYield = null;
                if (current != null) pause();
                return;
            }
            Session session = state.get(pill.key());
            if (session.finished == Action.YIELD) {
                if (current != null) pause();
                if (lastYield != session) {
                    lastYield = session;
                    feature.main.post(() -> yieldAgain(session));
                }
                return;
            }
            lastYield = null;
            long now = SystemClock.uptimeMillis();
            if (session != current || shown != pill.view()) {
                pause();
                current = session;
                shown = pill.view();
                current.start(now);
                if (marquee.enabled()) feature.module.capsuleTextChanged();
                schedule(now);
            } else if (timeout) {
                if (session.remaining(now, options) == 0) finish(pill, session);
                else schedule(now);
            }
        } catch (RuntimeException | LinkageError failure) {
            observe(false);
            feature.failure("Notification auto-hide stopped", failure);
        }
    }

    private void schedule(long now) {
        long delay = current.remaining(now, options);
        if (delay < 0) { cancel(); return; }
        if (scheduled == now + delay) return;
        cancel();
        scheduled = now + delay;
        feature.main.postAtTime(timer, scheduled);
    }

    private void yieldAgain(Session session) {
        try {
            var pill = visible();
            if (pill != null && state.get(pill.key()) == session) yieldPill(pill);
        } catch (RuntimeException | LinkageError unavailable) {
            feature.failure("Notification capsule idle selection unavailable", unavailable);
        }
    }

    private boolean yieldPill(NativeCapsuleSelection.Pill pill) {
        var tasks = feature.module.capsuleTasks(pill.view());
        yielding = true;
        try {
            return tasks != null && tasks.yieldNotification(pill, key -> state.action(key) == Action.YIELD);
        } finally { yielding = false; }
    }

    Session timing(View capsule) { return shown == capsule && !expanded && !touching ? current : null; }
    int loopLimit() { return options.afterScroll() < 0 ? 0 : options.loops(); }

    void frame(Session session, long now, boolean moving, boolean last) {
        if (session != current) return;
        session.frame(now, moving, last);
        if (moving && !last) cancel();
        else schedule(now);
    }

    private void finish(NativeCapsuleSelection.Pill pill, Session session) {
        var group = feature.group(pill.key());
        if (group.isEmpty()) return;
        // The notification listener runs before the coalesced renderer update.
        for (var member : group) {
            Object live = feature.liveEntry(member.key());
            if (state.get(member.key()) != session || live == null || feature.notification(live) != member.value()
                    || !feature.store.ready(member.key())) {
                pause();
                feature.changed();
                return;
            }
        }
        Action action = options.resolve(feature.rules().original(), options.action() == Action.HIDE
                && feature.rules().original() == NotificationCloudRules.Original.HIDE && feature.hasShadeCard(pill.key()));
        if (action == Action.YIELD) {
            if (!yieldPill(pill)) {
                feature.module.report(DiagnosticPoint.CAPSULE_AUTO_HIDE, DiagnosticPoint.State.UNSUPPORTED);
                return;
            }
            lastYield = session;
        }
        session.finished = action;
        pause();
        feature.autoHideChanged();
        DiagnosticPoint.CAPSULE_AUTO_HIDE.observed(action.name());
    }
}
