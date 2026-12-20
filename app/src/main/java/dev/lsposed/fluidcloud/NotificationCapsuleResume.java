package dev.lsposed.fluidcloud;

import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One-shot handoff for the selected status-bar notification. Keyguard keeps its own renderer. */
final class NotificationCapsuleResume {
    private static final long KEYGUARD_EXIT_LIMIT_MS = 3000;
    private static final long CAPSULE_RESTORE_LIMIT_MS = 850;
    private static final long NATIVE_SELECTION_RESTORE_LIMIT_MS = 1500;
    private final NotificationCloudFeature feature;
    private final Class<?> container;
    private final Field key, state, owner, candidates, selectedKey, candidateKey, service, urgent, callStyle, uiKey;
    private final Method select, selectedCapsule, create, bind;
    private final Method updateSelection;
    private final Object normalState;
    private final XposedInterface.HookHandle createHook, bindHook, entryHook;
    private final List<XposedInterface.HookHandle> restoredCandidateHooks;
    private final CapsuleUnlockEvent entry;
    private WeakReference<View> host = new WeakReference<>(null);
    private String saved;
    private boolean sampledBeforeSleep;
    private boolean unlockConfirmed;
    private View waiting;
    private CapsuleRestoredCandidates nativeSelection;
    private long nativeSelectionUntil;
    private CandidateBatch applyingRestoredCandidates;
    private final Runnable timeout = this::reset;
    private final android.view.ViewTreeObserver.OnPreDrawListener checkDisplayed = () -> {
        finishIfDisplayed();
        return true;
    };
    private record CandidateBatch(Object owner, String selected, Set<String> restored) { }

    NotificationCapsuleResume(NotificationCloudFeature feature, ClassLoader loader) throws ReflectiveOperationException {
        this.feature = feature;
        entry = new CapsuleUnlockEvent(feature.main);
        container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        boolean original = ColorOs16Plugin.originalCapsule(container);
        boolean legacy = original || ColorOs16Plugin.capsule(container);
        boolean flattened = CapsulePluginContract.flattened(container);
        CapsulePluginContract nativeCapsule = flattened || original
                ? CapsulePluginContract.resolve(container, original, name -> Reflect.type(loader, name)) : null;
        state = CapsulePluginContract.state(container, legacy);
        normalState = ColorOs16Plugin.state(state.getType(), "NORMAL");
        key = nativeCapsule != null ? nativeCapsule.key() : Reflect.field(container, legacy ? "u" : "l", String.class);
        owner = nativeCapsule != null ? nativeCapsule.owner() : Reflect.field(container, legacy ? "w" : "n", Object.class);
        Class<?> vm = owner.getType();
        Class<?> item = Reflect.type(loader, flattened ? CapsulePluginContract.FLATTENED + "el"
                : original ? "v4.a" : legacy ? "h4.a" : "com.oplus.systemui.plugins.seedling.capsule.data.model.a");
        Class<?> ui = nativeCapsule != null ? nativeCapsule.bind().getParameterTypes()[0]
                : Reflect.type(loader, legacy ? "k4.f" : "com.oplus.systemui.plugins.seedling.capsule.ui.model.f");
        boolean earlier = !legacy && vm.getSimpleName().equals("u");
        candidates = Reflect.field(vm, earlier ? "m" : "l", List.class);
        selectedKey = Reflect.field(vm, earlier ? "n" : "m", String.class);
        candidateKey = Reflect.field(item, "a", String.class);
        service = Reflect.field(item, "v", String.class);
        urgent = Reflect.field(item, "e", boolean.class);
        callStyle = Reflect.field(item, "E", boolean.class);
        uiKey = Reflect.field(ui, "b", String.class);
        Method findSelected = null;
        try {
            Class<?> capsule = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleView");
            findSelected = Reflect.signature(container, capsule, String.class);
        } catch (ReflectiveOperationException unavailable) { /* Older contracts still confirm the selection on pre-draw. */ }
        selectedCapsule = findSelected;
        select = flattened ? Reflect.signature(vm, void.class, String.class, String.class, boolean.class, boolean.class)
                : Reflect.method(vm, "G", void.class, String.class, String.class, boolean.class, boolean.class);
        Method update = null;
        if (flattened || earlier || vm.getSimpleName().equals("A") || vm.getName().equals(ColorOs16Plugin.CAPSULE_MODEL)) try {
            update = Reflect.method(vm, flattened ? "N" : "A", void.class, int.class);
        } catch (NoSuchMethodException unsupported) { /* Keep native candidate selection. */ }
        updateSelection = update;
        create = flattened ? Reflect.signature(vm, ui, state.getType())
                : Reflect.method(vm, legacy ? "i" : "j", ui, state.getType());
        bind = nativeCapsule != null ? nativeCapsule.bind() : Reflect.method(container, legacy ? "i" : "h", void.class, ui, boolean.class);
        createHook = feature.module.hook(create).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (waiting != null && normal(chain.getArg(0)) && Reflect.get(owner, waiting) == chain.getThisObject())
                restoreSelection(chain.getThisObject());
            return chain.proceed();
        });
        try {
            bindHook = feature.module.hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (waiting == null || chain.getThisObject() != waiting || !feature.unlocked()
                        || !saved.equals(Reflect.get(uiKey, chain.getArg(0)))) return chain.proceed();
                return chain.proceed(new Object[]{chain.getArg(0), false});
            });
        } catch (RuntimeException | LinkageError failure) {
            createHook.unhook();
            throw failure;
        }
        entryHook = installNativeEntry(loader, flattened);
        restoredCandidateHooks = flattened ? List.of() : installRestoredCandidateGuard(vm, legacy, earlier);
    }

    private List<XposedInterface.HookHandle> installRestoredCandidateGuard(Class<?> vm, boolean legacy, boolean earlier) {
        var installed = new ArrayList<XposedInterface.HookHandle>(2);
        try {
            Field incoming = Reflect.field(vm, legacy || earlier ? "h" : "g", List.class);
            Method apply = Reflect.method(vm, legacy ? "g" : "h", void.class, int.class);
            installed.add(feature.module.hook(apply).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        var restore = nativeSelection;
                        if (restore == null || !feature.unlocked() || Looper.myLooper() != feature.main.getLooper()
                                || SystemClock.uptimeMillis() >= nativeSelectionUntil) return chain.proceed();
                        Object vmInstance = chain.getThisObject();
                        String selected = (String) Reflect.get(selectedKey, vmInstance);
                        if (!restore.selected.equals(selected)) return chain.proceed();
                        View containerView = findContainer(host.get());
                        if (containerView == null || Reflect.get(owner, containerView) != vmInstance) return chain.proceed();
                        var previous = new HashSet<String>();
                        for (Object candidate : (List<?>) Reflect.get(candidates, vmInstance))
                            previous.add((String) Reflect.get(candidateKey, candidate));
                        var next = new ArrayList<CapsuleRestoredCandidates.Candidate>();
                        for (Object candidate : (List<?>) Reflect.get(incoming, vmInstance))
                            next.add(new CapsuleRestoredCandidates.Candidate((String) Reflect.get(candidateKey, candidate),
                                    urgent.getBoolean(candidate) || callStyle.getBoolean(candidate)));
                        Set<String> restored = restore.silentAdds(selected, previous, next);
                        if (restored.isEmpty()) return chain.proceed();
                        CandidateBatch prior = applyingRestoredCandidates;
                        applyingRestoredCandidates = new CandidateBatch(vmInstance, selected, restored);
                        try {
                            Object result = chain.proceed();
                            restore.consumed(restored);
                            return result;
                        } finally { applyingRestoredCandidates = prior; }
                    }));
            installed.add(feature.module.hook(select).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        CandidateBatch batch = applyingRestoredCandidates;
                        if (batch != null && batch.owner() == chain.getThisObject()
                                && Boolean.TRUE.equals(chain.getArg(3)) && batch.restored().contains(chain.getArg(0))
                                && batch.selected().equals(Reflect.get(selectedKey, batch.owner()))) {
                            feature.module.info("Native capsule unlock kept current selection during converted candidate restoration");
                            return null;
                        }
                        return chain.proceed();
                    }));
            return installed;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            for (var hook : installed) hook.unhook();
            feature.failure("Native capsule unlock restored-candidate guard unavailable", unavailable);
            return List.of();
        }
    }

    private XposedInterface.HookHandle installNativeEntry(ClassLoader loader, boolean flattened) {
        try {
            String process = "com.oplus.systemui.plugins.seedling.plugin.process.";
            Class<?> handler = Reflect.type(loader, process + (flattened ? "b" : "RequestHandler"));
            Method change = flattened ? Reflect.signature(handler.getSuperclass(), Object.class, Bundle.class)
                    : Reflect.method(handler, "onKeyguardStateChanged", Bundle.class, Bundle.class);
            return feature.module.hook(change).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (entry.replaying() || Looper.myLooper() != feature.main.getLooper()
                        || !(chain.getArg(0) instanceof Bundle args)
                        || flattened && (!handler.isInstance(chain.getThisObject()) || !"keyguardChanged".equals(args.getString("method")))
                        || !args.containsKey("isKeyguardVisible") || !args.containsKey("isKeyguardOccluded"))
                    return chain.proceed();
                if (args.getBoolean("isKeyguardVisible") || args.getBoolean("isKeyguardOccluded")) {
                    entry.cancel();
                    return chain.proceed();
                }
                if (entry.pending()) return null;
                if (waiting == null || !feature.rules().retainOnLock() || !feature.nativeKeyguardExit()
                        || readyForNativeEntry()) return chain.proceed();
                // SystemUI is still dispatching the unlock callback. Let the queued
                // projection finish before the plugin chooses its first animated item.
                Object target = chain.getThisObject();
                Bundle value = new Bundle(args);
                entry.defer(this::readyForNativeEntry, () -> {
                    try { Reflect.call(change, target, value); }
                    catch (RuntimeException | LinkageError failure) {
                        feature.failure("Native capsule unlock event failed", failure);
                    }
                });
                return null;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Native capsule unlock event unavailable", unavailable);
            return null;
        }
    }

    private boolean readyForNativeEntry() {
        if (waiting == null) return true;
        try {
            Object vm = Reflect.get(owner, waiting);
            if (!restoreSelection(vm)) return false;
            if (waiting == null) return true; // The notification disappeared or a priority alert won.
            if (!saved.equals(Reflect.get(key, waiting)) || !normal(Reflect.get(state, waiting))) {
                // The entry scene reads bounds from the bound container, not just
                // the view model's selection. Prepare the normal native layout first.
                Object ui = Reflect.call(create, vm, normalState);
                if (ui == null || !saved.equals(Reflect.get(uiKey, ui))) return false;
                Reflect.call(bind, waiting, ui, false);
            }
            return laidOutSelection();
        } catch (RuntimeException | LinkageError unavailable) {
            reset();
            feature.failure("Native capsule unlock selection failed", unavailable);
            return true;
        }
    }

    private boolean restoreSelection(Object vm) {
        if (vm == null || !feature.unlocked()) return false;
        if (!feature.enabled() || feature.store.suppressed(saved) || feature.autoHide.hidden(saved) || feature.liveEntry(saved) == null) {
            reset();
            return true;
        }
        Object match = null;
        for (Object model : (List<?>) Reflect.get(candidates, vm)) {
            if (saved.equals(Reflect.get(candidateKey, model))) match = model;
            else if (Boolean.TRUE.equals(Reflect.get(urgent, model)) || Boolean.TRUE.equals(Reflect.get(callStyle, model))) {
                reset(); // A priority alert can take over from the remembered notification.
                return true;
            }
        }
        if (match == null || feature.store.get(saved) == null) return false;
        if (!saved.equals(Reflect.get(selectedKey, vm)))
            Reflect.call(select, vm, saved, Reflect.get(service, match), false, false);
        return true;
    }

    // Reusing an existing row changes neither the candidate list nor its key.
    // Ask the stock view model to select and animate an existing candidate,
    // without rebinding the container or pretending a swipe took place.
    void showIncoming(Object vm, String updated) {
        showIncoming(vm, updated, false);
    }

    void showYielded(String updated) {
        View view = findContainer(host.get());
        if (view == null || !view.isAttachedToWindow()) return;
        Object content = Reflect.get(state, view);
        if (!normal(content) && !(content instanceof Enum<?> value && "HIDE".equals(value.name()))) return;
        showIncoming(Reflect.get(owner, view), updated, true);
    }

    private void showIncoming(Object vm, String updated, boolean yielded) {
        if (updateSelection == null || waiting != null || !feature.unlocked()
                || !updateSelection.getDeclaringClass().isInstance(vm) || !feature.store.ready(updated)) return;
        String shown = (String) Reflect.get(selectedKey, vm);
        if (updated.equals(shown) || !yielded && !feature.store.ready(shown)) return;
        Object match = null;
        for (Object model : (List<?>) Reflect.get(candidates, vm)) {
            if (Boolean.TRUE.equals(Reflect.get(urgent, model)) || Boolean.TRUE.equals(Reflect.get(callStyle, model))) return;
            if (updated.equals(Reflect.get(candidateKey, model))) match = model;
        }
        if (match == null) return;
        Reflect.call(select, vm, updated, Reflect.get(service, match), false, true);
        Reflect.call(updateSelection, vm, 0);
    }

    void host(View root) {
        if (host.get() == root) return;
        reset();
        host = new WeakReference<>(root);
    }

    void remember() {
        if (sampledBeforeSleep) {
            sampledBeforeSleep = false;
            return;
        }
        sampleSelection();
    }

    void beforeSleep() {
        sampleSelection();
        sampledBeforeSleep = true;
    }
    String lockedSelection() { return saved; }
    boolean prefersNative() { return nativeSelection != null; }

    String displayedKey() {
        try {
            View view = findContainer(host.get());
            if (view == null || !view.isAttachedToWindow()) return null;
            String id = (String) Reflect.get(key, view);
            return id == null || id.isBlank() ? null : id;
        } catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    private void sampleSelection() {
        reset();
        View view = findContainer(host.get());
        if (view == null || !normal(Reflect.get(state, view))) return;
        String current = (String) Reflect.get(key, view);
        if (current == null || current.isEmpty()) return;
        rememberKey(current);
    }

    void selectedOnLock(String current) {
        reset();
        rememberKey(current);
    }

    private void rememberKey(String current) {
        if (feature.store.ready(current) && !feature.autoHide.retired(current)) saved = current;
        else if (feature.store.get(current) == null && feature.rules().retainOnLock() && !restoredCandidateHooks.isEmpty()) {
            var converted = new HashSet<String>();
            for (var item : feature.store.entries()) if (item.ready()) converted.add(item.key());
            if (!converted.isEmpty()) nativeSelection = new CapsuleRestoredCandidates(current, converted);
        }
    }

    void startUnlock() {
        if (saved == null || waiting != null) return;
        View view = findContainer(host.get());
        Object entry = feature.liveEntry(saved);
        if (view == null || entry == null || !feature.convertibleAfterUnlock(entry)) { reset(); return; }
        waiting = view;
        view.getViewTreeObserver().addOnPreDrawListener(checkDisplayed);
        feature.main.postDelayed(timeout, KEYGUARD_EXIT_LIMIT_MS);
    }

    void confirmUnlock() {
        if (nativeSelection != null && nativeSelectionUntil == 0)
            nativeSelectionUntil = SystemClock.uptimeMillis() + NATIVE_SELECTION_RESTORE_LIMIT_MS;
        if (waiting == null || unlockConfirmed) return;
        unlockConfirmed = true;
        feature.main.removeCallbacks(timeout);
        feature.main.postDelayed(timeout, CAPSULE_RESTORE_LIMIT_MS);
    }

    private void finishIfDisplayed() {
        if (waiting == null || !feature.unlocked() || !feature.store.ready(saved)
                || !normal(Reflect.get(state, waiting)) || !saved.equals(Reflect.get(key, waiting))) return;
        Object vm = Reflect.get(owner, waiting);
        if (vm == null || !saved.equals(Reflect.get(selectedKey, vm))) return;
        if (!laidOutSelection()) return;
        for (Object item : (List<?>) Reflect.get(candidates, vm)) {
            if (saved.equals(Reflect.get(candidateKey, item))) { reset(); break; }
        }
    }

    private boolean laidOutSelection() {
        if (waiting.isLayoutRequested()) return false;
        if (selectedCapsule != null) {
            View capsule = (View) Reflect.call(selectedCapsule, waiting, saved);
            return capsule != null && capsule.getParent() == waiting && capsule.getVisibility() == View.VISIBLE
                    && !capsule.isLayoutRequested() && capsule.getWidth() > 0 && capsule.getHeight() > 0;
        }
        return true;
    }

    void removed(String notificationKey) {
        if (nativeSelection != null) nativeSelection.removed(notificationKey);
        if (notificationKey.equals(saved)) reset();
    }
    void cancelNativeExit() { entry.cancel(); }

    void reset() {
        cancelUnlock();
        saved = null;
        nativeSelection = null;
        sampledBeforeSleep = false;
    }

    void cancelUnlock() {
        feature.main.removeCallbacks(timeout);
        if (waiting != null) {
            if (waiting.getViewTreeObserver().isAlive())
                waiting.getViewTreeObserver().removeOnPreDrawListener(checkDisplayed);
        }
        waiting = null;
        unlockConfirmed = false;
        nativeSelectionUntil = 0;
    }

    void close() {
        reset();
        entry.cancel();
        for (var hook : restoredCandidateHooks) hook.unhook();
        if (entryHook != null) entryHook.unhook();
        bindHook.unhook();
        createHook.unhook();
    }

    private static boolean normal(Object state) { return state instanceof Enum<?> value && "NORMAL".equals(value.name()); }

    private View findContainer(View view) {
        if (container.isInstance(view)) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View child = findContainer(group.getChildAt(i));
            if (child != null) return child;
        }
        return null;
    }
}
