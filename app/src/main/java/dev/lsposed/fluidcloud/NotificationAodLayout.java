package dev.lsposed.fluidcloud;

import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Reconcile converted rows with ColorOS's clock and notification stack during panoramic AOD. */
final class NotificationAodLayout implements View.OnAttachStateChangeListener {
    private record Row(View view, String key, int height) { }

    private final Method panel, keyguard, position, updateChildren, entry, key, height;
    private final Field dozing;
    private final Consumer<Throwable> failure;
    private final Runnable reconcile = this::reconcile;
    // The stack can enter doze before the plugin publishes the lockscreen projection.
    private WeakReference<ViewGroup> host = new WeakReference<>(null);
    private Boolean stackDozing;
    private boolean panoramic;
    private float progress;
    private Set<String> published = Set.of();
    private List<Row> measured = List.of();
    private boolean queued, dirty, failed;
    private boolean reportedPublish, reportedLayout, reportedRefresh, reportedNative;

    static NotificationAodLayout install(HookEntry module, ClassLoader loader, Consumer<Throwable> failure)
            throws ReflectiveOperationException {
        Class<?> row = Reflect.type(loader, "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow");
        Class<?> list = Reflect.type(loader, "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout");
        var observer = new NotificationAodLayout(list,
                Reflect.type(loader, "com.android.systemui.shade.NotificationPanelViewController"),
                row, Reflect.type(loader, "com.android.systemui.plugins.custom.CustomRowEntry"), failure);
        Method layout = row.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
        module.hook(layout).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (!observer.published.isEmpty()) observer.laidOut((View) chain.getThisObject());
            return result;
        });
        try {
            Method change = Reflect.method(list, "setDozing", void.class, boolean.class);
            module.hook(change).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                observer.dozingChanged((ViewGroup) chain.getThisObject(), (boolean) chain.getArg(0));
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            module.info("AOD stack transition unavailable, retaining row layout observation");
        }
        try {
            Class<?> transition = Reflect.type(loader, "com.oplus.systemui.notification.aod.notification.NotificationAodTransition");
            Class<?> repository = Reflect.type(loader, "com.oplus.systemui.notification.aod.OplusPanoramicAodRepository");
            Class<?> listener = Reflect.type(loader, repository.getName() + "$PanoramicAodProgressChangeListener");
            Field stack = Reflect.field(transition, "nssl", list);
            Field events = Reflect.field(transition, "oplusPanoramicAodRepository", repository);
            Method start = Reflect.method(transition, "start", void.class);
            Method add = Reflect.method(repository, "addCallback", void.class, listener);
            Method read = Reflect.method(repository, "getPanoramicAodProgress", float.class);
            Method changed = Reflect.method(listener, "onProgressChanged", void.class, float.class);
            Method state = Reflect.method(listener, "onPanoramicAodStateChanged", void.class, boolean.class, boolean.class);
            module.hook(start).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                Object target = chain.getThisObject();
                try {
                    observer.subscribe((ViewGroup) Reflect.get(stack, target), Reflect.get(events, target), add, read, changed, state);
                } catch (RuntimeException | LinkageError unavailable) {
                    module.info("Panoramic AOD progress listener unavailable");
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            module.info("Panoramic AOD progress unavailable, retaining stack and row layout observation");
        }
        try {
            module.hook(observer.position).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (observer.queued) observer.positioned(chain.getThisObject());
                return result;
            });
        } catch (RuntimeException | LinkageError missing) {
            module.info("AOD native clock layout observation unavailable");
        }
        return observer;
    }

    NotificationAodLayout(Class<?> list, Class<?> controller, Class<?> row, Class<?> model,
                          Consumer<Throwable> failure) throws ReflectiveOperationException {
        this.failure = failure;
        panel = Reflect.method(list, "getNotificationPanelController", controller);
        dozing = Reflect.field(controller, "mDozing", boolean.class);
        keyguard = Reflect.method(controller, "isKeyguardShowing", boolean.class);
        position = Reflect.method(controller, "positionClockAndNotifications", void.class, boolean.class);
        Method update;
        try { update = Reflect.method(list, "requestChildrenUpdate", void.class); }
        catch (NoSuchMethodException renamed) { update = Reflect.method(list, "requestChildrenUpdate$1", void.class); }
        updateChildren = update;
        entry = Reflect.method(row, "getEntry", model);
        key = Reflect.method(model, "getKey", String.class);
        height = Reflect.method(row, "getIntrinsicHeight", int.class);
    }

    // One listener alongside ColorOS's own NotificationAodTransition for the SystemUI lifetime.
    void subscribe(ViewGroup list, Object events, Method add, Method read, Method changed, Method state) {
        observe(list);
        var source = new WeakReference<>(list);
        Object callback = Reflect.listener(changed.getDeclaringClass(), (event, args) -> {
            if (failed || source.get() != host.get()) return;
            // This callback runs directly in SystemUI, outside the protective hook.
            try {
                if (event.equals(changed)) progressChanged((float) args[0]);
                else if (event.equals(state)) panoramicChanged((boolean) args[0], (boolean) args[1]);
            } catch (RuntimeException | LinkageError error) { disable(error); }
        });
        Reflect.call(add, events, callback);
        progressChanged((float) Reflect.call(read, events));
    }

    void dozingChanged(ViewGroup list, boolean asleep) {
        if (failed) return;
        observe(list);
        if (Boolean.valueOf(asleep).equals(stackDozing)) return;
        stackDozing = asleep;
        if (asleep) invalidate();
        else resetTransition();
    }

    private void panoramicChanged(boolean active, boolean updateUi) {
        // The state change precedes the first animation frame. ColorOS can also
        // resume UI updates after progress has already reached its final value.
        if (!active && !panoramic) return;
        panoramic = active;
        if (!active || progress != 1f) cancel();
        else if (updateUi && dirty) schedule();
    }

    private void progressChanged(float value) {
        if (value == progress) return;
        progress = value;
        // Do not reposition in the middle of the stock animation, including its reverse.
        if (value == 1f) invalidate();
        else if (queued) cancel();
    }

    private void invalidate() {
        if (published.isEmpty()) return;
        dirty = true;
        schedule();
    }

    // The lockscreen plugin can mount a card before the independent status-bar capsule is ready.
    void publish(Set<String> keys, boolean rebound) {
        if (failed) return;
        if (keys.isEmpty()) { clear(); return; }
        if (!keys.equals(published)) {
            published = Set.copyOf(keys);
            if (!reportedPublish) {
                reportedPublish = true;
                android.util.Log.i("COSCloudAod", "published rows=" + keys.size());
            }
            rebound = true;
        }
        if (rebound) invalidate();
    }

    void laidOut(View child) {
        if (published.isEmpty() || !(child.getParent() instanceof ViewGroup list)
                || !panel.getDeclaringClass().isInstance(list)) return;
        try {
            Row row = current(child);
            if (row == null) return;
            observe(list);
            if (dirty || !measured.contains(row)) schedule();
        } catch (RuntimeException | LinkageError error) { disable(error); }
    }

    private Row current(View child) {
        if (child.getVisibility() != View.VISIBLE || !entry.getDeclaringClass().isInstance(child)) return null;
        Object model = Reflect.call(entry, child);
        if (model == null || !(Reflect.call(key, model) instanceof String id) || !published.contains(id)) return null;
        int h = (int) Reflect.call(height, child);
        return h > 0 ? new Row(child, id, h) : null;
    }

    private Object activePanel(ViewGroup list) {
        if (list == null || !list.isAttachedToWindow()) return null;
        Object owner = Reflect.call(panel, list);
        if (owner == null || !Boolean.TRUE.equals(Reflect.call(keyguard, owner))) return null;
        Display display = list.getDisplay();
        int state = display == null ? Display.STATE_UNKNOWN : display.getState();
        boolean asleep = state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND
                || Boolean.TRUE.equals(Reflect.get(dozing, owner));
        return asleep ? owner : null;
    }

    private void schedule() {
        ViewGroup stack = host.get();
        if (queued || stack == null || !stack.isAttachedToWindow() || Boolean.FALSE.equals(stackDozing)
                || (progress != 1f && (panoramic || progress != 0f))) return;
        queued = true;
        stack.postOnAnimation(reconcile);
    }

    private void reconcile() {
        queued = false;
        positioned(null);
    }

    // A native pass after publication or transition already accounts for the current rows.
    // Only request the missing pass on the next frame if SystemUI did not run it itself.
    void positioned(Object nativePanel) {
        try {
            ViewGroup stack = host.get();
            if (stack == null) return;
            Object owner = activePanel(stack);
            if (owner == null || nativePanel != null && nativePanel != owner) return;
            var rows = new ArrayList<Row>();
            for (int i = 0; i < stack.getChildCount(); i++) {
                Row row = current(stack.getChildAt(i));
                if (row != null) rows.add(row);
            }
            boolean layoutChanged = !rows.equals(measured);
            if (!dirty && !layoutChanged) return;
            measured = rows;
            if (rows.isEmpty()) return;
            dirty = false;
            if (nativePanel != null) {
                if (!reportedNative) {
                    reportedNative = true;
                    android.util.Log.i("COSCloudAod", "native layout rows=" + rows.size());
                }
                return;
            }
            // In-place template updates need not cause a layout. Conversely, on first layout
            // OplusCustomRow can skip its height callback. Let the stack rebuild view states
            // and let the panel use its own clock, widget and burn-in offsets.
            Reflect.call(updateChildren, stack);
            Reflect.call(position, owner, true);
            // One aggregate per path per SystemUI process. Never log keys or notification data.
            if (layoutChanged ? !reportedLayout : !reportedRefresh) {
                if (layoutChanged) reportedLayout = true;
                else reportedRefresh = true;
                android.util.Log.i("COSCloudAod", (layoutChanged ? "layout" : "refresh") + " rows=" + rows.size());
            }
        } catch (RuntimeException | LinkageError error) { disable(error); }
    }

    private void disable(Throwable error) {
        failed = true;
        clear();
        failure.accept(error);
    }

    void clear() {
        published = Set.of();
        dirty = false;
        cancel();
        measured = List.of();
    }

    private void cancel() {
        ViewGroup stack = host.get();
        if (queued && stack != null) stack.removeCallbacks(reconcile);
        queued = false;
    }

    private void observe(ViewGroup list) {
        ViewGroup previous = host.get();
        if (previous == list) return;
        resetTransition();
        if (previous != null) previous.removeOnAttachStateChangeListener(this);
        host = new WeakReference<>(list);
        stackDozing = null;
        list.addOnAttachStateChangeListener(this);
    }

    private void resetTransition() {
        cancel();
        measured = List.of();
        panoramic = false;
        progress = 0;
    }

    @Override public void onViewDetachedFromWindow(View view) {
        if (view != host.get()) return;
        resetTransition();
        stackDozing = null;
    }
    @Override public void onViewAttachedToWindow(View view) { if (view == host.get()) invalidate(); }
}
