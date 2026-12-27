package dev.lsposed.fluidcloud;

import android.service.notification.StatusBarNotification;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

/** Coordinates shade rows, status icons and banners with native card and collection readiness. */
final class NotificationCloudPresentation {
    private static final boolean TRACE = NotificationFolderTrace.ENABLED;
    private final NotificationCloudFeature feature;
    private final NotificationIconDeferral icons;
    private final NotificationConversionHold hold;
    private Object builder;
    private final Method rebuild;
    private boolean rebuildQueued;
    private final Runnable rebuildShade = this::rebuildShade;
    private NativeNotificationCollectionEntry collectionEntry;
    private NotificationFolderHomeRows homeRows;
    private Object renderRoot;
    android.view.ViewGroup notificationStack() {
        return collectionEntry == null ? null : collectionEntry.listFor(renderRoot);
    }
    private boolean grouping, unavailable;
    void unavailable() {
        unavailable = true;
        lockFolders();
        feature.module.report(dev.howard.colorosenhance.diagnostics.DiagnosticPoint.NOTIFICATION_FOLDERS,
                dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State.UNSUPPORTED);
        invalidate();
    }
    private NotificationFolderIndex index = NotificationFolderIndex.EMPTY;
    private final NotificationFolderRail rail;
    NotificationFolderIndex index() { return index; }
    void endSession() { rail.endSession(); }
    boolean folderGestureActive() { return rail.gestureActive(); }
    void configurationChanged() {
        unavailable = false;
        connectShade();
        queueRebuild();
    }
    private android.view.ViewGroup connectShade() {
        var list = notificationStack();
        if (list != null) feature.shadeContext(list.getContext());
        return list;
    }
    void lockFolders() {
        rail.detach();
        feature.folderSession.reset();
        if (collectionEntry != null) collectionEntry.releaseRows();
        if (grouping || index != NotificationFolderIndex.EMPTY) {
            grouping = false;
            index = NotificationFolderIndex.EMPTY;
            queueRebuild();
        }
    }
    private final ReadyRows rows = new ReadyRows();

    // A removal can reach NodeSpecBuilder between two coalesced projections.
    // A repost then has exactly the old key set, but no collection row to own it.
    static final class ReadyRows {
        private Set<String> keys = Set.of();
        private NotificationCloudRules.Original original;
        private boolean removed;

        void removed(String key) { removed |= keys.contains(key); }

        boolean publish(Set<String> next, NotificationCloudRules.Original mode) {
            if (!removed && mode == original && keys.equals(next)) return false;
            removed = false;
            keys = Set.copyOf(next);
            original = mode;
            return true;
        }
    }
    private boolean lastReplaceHeadsUp;
    private Object headsUp;
    private Method removeHeadsUp;
    private final java.util.Map<String, Object> deferredBinds = new java.util.HashMap<>();
    private boolean replaying;

    NotificationCloudPresentation(NotificationCloudFeature feature, ClassLoader loader, Class<?> entry) throws ReflectiveOperationException {
        this.feature = feature;
        rail = new NotificationFolderRail(feature, this::queueRebuild);
        hold = new NotificationConversionHold(feature.main, this::expired);
        Class<?> list = Reflect.type(loader, "com.android.systemui.statusbar.notification.collection.ShadeListBuilder");
        rebuild = Reflect.method(list, "rebuildListIfBefore", void.class, int.class);
        NotificationIconDeferral iconDeferral;
        try { iconDeferral = new NotificationIconDeferral(feature, loader, this::hidden); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Status-bar notification icon deferral unavailable", unavailable);
            iconDeferral = null;
        }
        icons = iconDeferral;
        for (var constructor : list.getDeclaredConstructors()) feature.module.hook(constructor)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed(); builder = chain.getThisObject(); return result;
                });
        Method filters = Reflect.method(list, "applyFilters", boolean.class, entry, long.class, List.class);
        boolean staticFilters = java.lang.reflect.Modifier.isStatic(filters.getModifiers());
        feature.module.hook(filters).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            // Static applyFilters has no receiver. Keep the ShadeListBuilder
            // captured by the constructor so opening the collection can rebuild.
            if (!staticFilters) builder = chain.getThisObject();
            var timing = TRACE ? feature.folderTrace.rendering : null;
            long start = TRACE && timing != null ? System.nanoTime() : 0;
            Object result = chain.proceed();
            long nativeEnd = TRACE && timing != null ? System.nanoTime() : 0;
            try {
                if (Boolean.TRUE.equals(result)) return result;
                Object entryRow = chain.getArg(0);
                StatusBarNotification notification = feature.notification(entryRow);
                if (notification != null && feature.listenerRemoved(notification)) return true;
                if (feature.collectionPageShowing() && feature.unlocked()) {
                    if (notification == null) return true;
                    if (feature.collectionContains(notification)) return false;
                    return !keepHomeRow(entryRow, notification, chain.getArg(2));
                }
                if (notification != null) {
                    beforeRender(entryRow, notification);
                    if (hidden(notification.getKey()) || collected(notification.getKey())) return true;
                    if (grouping && feature.unlocked() && NotificationFolderIndex.summary(notification)
                            && index.mixedGroups().contains(notification.getGroupKey())) return true;
                }
                return result;
            } finally {
                if (TRACE && timing != null) timing.filter(start, nativeEnd);
            }
        });
        try { installCollectionRendering(loader, list); }
        catch (ReflectiveOperationException unavailable) { feature.module.info("Notification collection render callback unavailable"); }
        try { installHeadsUp(loader, entry); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { feature.module.info("Notification banner replacement contract unavailable"); }
        try { deferInitialBanner(loader, entry); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { feature.module.info("Notification banner deferral unavailable"); }
    }
    static Method renderMethod(Class<?> builder, Class<?> spec, Class<?> node) throws NoSuchMethodException {
        try { return Reflect.method(builder, "buildNodeSpec", spec, node, List.class, java.util.Map.class); }
        catch (NoSuchMethodException older) {
            return Reflect.method(builder, "buildNodeSpec", spec, node, List.class, List.class);
        }
    }

    private boolean keepHomeRow(Object entry, StatusBarNotification item, Object filters) {
        // Leave the current folder, native exclusions and cross-page groups entirely to the
        // existing filter. Only already mounted home rows can reach the native GONE pass.
        if (homeRows == null || !grouping) return false;
        try {
            if (!NotificationFolderHomeRows.homeOnly(index, item.getKey(), item.isGroup() ? item.getGroupKey() : null)
                    || !feature.folders().rail() || !feature.showRail() || feature.selectedFolder() == null
                    || !homeRows.earlyPass(builder, filters) || hidden(item.getKey())
                    || feature.liveEntry(item.getKey()) != entry) return false;
            var view = feature.notificationRow(entry);
            return view != null && view.isAttachedToWindow();
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private void installCollectionRendering(ClassLoader loader, Class<?> listType) throws ReflectiveOperationException {
        String base = "com.android.systemui.statusbar.notification.collection.render.";
        Class<?> manager = Reflect.type(loader, base + "RenderStageManager");
        Class<?> renderer = Reflect.type(loader, base + "NotifViewRenderer");
        Method committed = Reflect.method(manager, "dispatchOnAfterRenderEntries", void.class, renderer, List.class);
        feature.module.hook(committed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (TRACE && feature.folderTrace.rendering != null)
                feature.folderTrace.rendering.dispatch = System.nanoTime();
            Object result = chain.proceed();
            feature.collectionRendered();
            return result;
        });

        Class<?> builder = Reflect.type(loader, base + "NodeSpecBuilder");
        Class<?> spec = Reflect.type(loader, base + "NodeSpec");
        Class<?> node = Reflect.type(loader, base + "NodeController");
        Class<?> media = Reflect.type(loader, base + "MediaContainerController");
        Class<?> custom = Reflect.type(loader,
                "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRowController");
        Method children = Reflect.method(spec, "getChildren", List.class);
        Method controller = Reflect.method(spec, "getController", node);
        Method build = renderMethod(builder,spec,node);
        homeRows = NotificationFolderHomeRows.resolve(listType, build);
        collectionEntry = new NativeNotificationCollectionEntry(feature, loader, spec, node);
        feature.module.hook(build).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            var timing = TRACE ? feature.folderTrace.rendering : null;
            long start = TRACE && timing != null ? System.nanoTime() : 0;
            Object result = chain.proceed();
            if (TRACE && timing != null) {
                if (timing.specs++ == 0) timing.spec = start;
                timing.specNs += System.nanoTime() - start;
            }
            renderRoot = chain.getArg(0);
            List<?> nodes = (List<?>) Reflect.call(children, result);
            var list = connectShade();
            long railStart = TRACE && timing != null ? System.nanoTime() : 0;
            boolean side = shouldCollect() && feature.folders().rail() && list != null
                    && rail.bind(list,index);
            if (!shouldCollect() || !feature.folders().rail() || list == null) rail.detach();
            if (TRACE && timing != null) timing.railNs += System.nanoTime() - railStart;
            if (feature.collectionPageShowing()) {
                collectionEntry.restoreEmptyShade();
                nodes.removeIf(child -> {
                    Object owner = Reflect.call(controller, child);
                    return media.isInstance(owner) || custom.isInstance(owner);
                });
            }
            else {
                boolean ready = false;
                if (shouldCollect()) try {
                    ready = collectionEntry.append(list, result, nodes, index, side);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    feature.failure("Notification collection row unavailable; originals retained", failure);
                }
                if (!ready) collectionEntry.releaseRows();
                if (grouping != ready) {
                    grouping = ready;
                    feature.main.post(() -> {
                        if (grouping) {
                            dev.howard.colorosenhance.diagnostics.DiagnosticPoint.NOTIFICATION_FOLDERS.observed("rows");
                            removeReplacedBanners(rows.keys);
                        }
                        invalidate();
                    });
                }
            }
            if (TRACE && timing != null) {
                timing.nodes = nodes.size();
                timing.specDone = System.nanoTime();
            }
            return result;
        });
    }
    private void deferInitialBanner(ClassLoader loader, Class<?> entry) throws ReflectiveOperationException {
        String name = "com.android.systemui.statusbar.notification.collection.coordinator.HeadsUpCoordinator";
        Class<?> coordinator = Reflect.type(loader, name);
        Class<?> pending = Reflect.type(loader, name + "$PostedEntry");
        Method item = Reflect.method(pending, "getEntry", entry);
        var binders = new java.util.LinkedHashSet<Method>();
        binders.add(Reflect.method(coordinator, "bindForAsyncHeadsUp", void.class, pending));
        try {
            Class<?> oplus = Reflect.type(loader, "com.oplus.systemui.statusbar.notification.collection.coordinator.OplusHeadsUpCoordinator");
            binders.add(Reflect.method(oplus, "bindForAsyncHeadsUp", void.class, pending));
        } catch (ReflectiveOperationException unavailable) { /* The AOSP coordinator remains available. */ }
        for (Method bind : binders) feature.module.hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (replaying || !feature.enabled() || !feature.rules().replaceHeadsUp()) return chain.proceed();
            Object posted = chain.getArg(0);
            Object current = Reflect.call(item, posted);
            StatusBarNotification source = current == null ? null : feature.notification(current);
            if (!feature.mayReplaceBanner(current, source)) return chain.proceed();
            String key = source.getKey();
            if (bannerReplaced(source)) return null;
            Object owner = chain.getThisObject();
            Object token = new Object();
            deferredBinds.put(key, token);
            feature.main.postDelayed(() -> {
                if (!deferredBinds.remove(key, token) || bannerReplaced(source) || !feature.unlocked()) return;
                Object live = feature.liveEntry(key);
                if (live != current || feature.notification(live) != source) return;
                replaying = true;
                try { Reflect.call(bind, owner, posted); }
                catch (RuntimeException | LinkageError failure) { feature.failure("Deferred notification banner unavailable", failure); }
                finally { replaying = false; }
            }, NotificationConversionHold.TIMEOUT_MS + 50);
            return null;
        });
    }
    private void installHeadsUp(ClassLoader loader, Class<?> entry) throws ReflectiveOperationException {
        Class<?> provider = Reflect.type(loader, "com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProviderImpl");
        Class<?> decision = Reflect.type(loader, provider.getName() + "$DecisionImpl");
        var ctor = decision.getDeclaredConstructor(boolean.class, String.class);
        ctor.setAccessible(true);
        Object suppressed = ctor.newInstance(false, "Converted notification card ready");
        Class<?> manager = Reflect.type(loader, "com.android.systemui.statusbar.notification.headsup.HeadsUpManager");
        FieldCapture capture = new FieldCapture(Reflect.uniqueField(provider, field -> Reflect.instance(field) && field.getType() == manager));
        removeHeadsUp = Reflect.method(manager, "removeNotification", boolean.class, String.class, boolean.class, String.class);
        for (Method method : provider.getDeclaredMethods()) if (method.getName().equals("makeUnloggedHeadsUpDecision")
                && java.util.Arrays.equals(method.getParameterTypes(), new Class<?>[]{entry})) feature.module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    headsUp = Reflect.get(capture.field, chain.getThisObject());
                    StatusBarNotification source = feature.notification(chain.getArg(0));
                    return bannerReplaced(source) ? suppressed : chain.proceed();
                });
    }
    private record FieldCapture(java.lang.reflect.Field field) { }
    private boolean shouldCollect() {
        return !unavailable && collectionEntry != null && feature.collectionSupported() && feature.foldersEnabled() && feature.unlocked();
    }
    private boolean ready(String key) {
        var item = feature.store.get(key);
        return feature.enabled() && feature.unlocked() && item != null
                && feature.store.ready(key);
    }
    boolean collected(String key) {
        return grouping && shouldCollect() && index.destinations().containsKey(key);
    }
    List<String> collectedKeys() {
        return grouping && shouldCollect() ? List.copyOf(index.destinations().keySet()) : List.of();
    }
    // Reserve the row and its icon together, before the first shade pass. The
    // heads-up binder is deferred separately so a failed conversion can replay it.
    void beforeRender(Object entry, StatusBarNotification notification) {
        if (notification == null) return;
        String key = notification.getKey();
        if (replaced(key)) {
            hold.finish(key);
            return;
        }
        if (!feature.mayHoldOriginal(entry, notification)
                || feature.unlocked() && feature.rules().original() == NotificationCloudRules.Original.COLLECT
                        && !shouldCollect()) {
            if (hold.finish(key) && icons != null) icons.reconcile();
            return;
        }
        if (hold.start(key)) {
            feature.changed();
            if (icons != null) icons.reconcile();
        }
    }
    private boolean hidden(String key) {
        return replaced(key) || hold.pending(key) && feature.enabled() && feature.rules().hideOriginal();
    }
    private void expired(String key) {
        try {
            if (replaced(key)) return;
            var item = feature.store.get(key);
            if (item != null) {
                android.util.Log.w("COSNotificationCloud", "Conversion timed out, ready=" + item.ready()
                        + " collect=" + shouldCollect() + " row=" + grouping);
                feature.conversionFailed(key, item.revision());
            }
            invalidate();
        } catch (RuntimeException | LinkageError failure) {
            feature.failure("Notification conversion fallback unavailable", failure);
        }
    }
    void failed(String key) {
        if (hold.finish(key)) queueRebuild();
    }
    private boolean replaced(String key) {
        if (!feature.unlocked()) return feature.enabled() && feature.rules().retainOnLock()
                && (!feature.autoHide.hidden(key) || feature.rules().lockCards())
                && (feature.rules().original() == NotificationCloudRules.Original.HIDE
                    || feature.rules().original() == NotificationCloudRules.Original.COLLECT
                    && feature.folders().get(dev.howard.colorosenhance.notifications.NotificationFolders.CLOUD).enabled())
                && feature.store.ready(key);
        return ready(key) && (feature.rules().original() == NotificationCloudRules.Original.HIDE || collected(key));
    }
    private boolean bannerReplaced(StatusBarNotification source) {
        if (source == null) return false;
        String key = source.getKey();
        var rules = feature.rules();
        if (rules.hideOriginal()) return replaced(key);
        // A repost can reuse the key before its new payload reaches the renderer.
        return rules.suppressOriginalBanner() && ready(key) && feature.store.get(key).value() == source;
    }
    void refresh() {
        refresh(null);
    }
    void refresh(List<StatusBarNotification> live) {
        var next = shouldCollect() ? NotificationFolderIndex.build(feature,
                live == null ? feature.liveNotifications() : live, index) : NotificationFolderIndex.EMPTY;
        boolean changed = !next.equals(index);
        if (changed) {
            index = next;
            queueRebuild();
        }
        if (hold.finishIf(key -> replaced(key) || !feature.enabled() || !feature.rules().hideOriginal()
                || feature.store.suppressed(key) || feature.autoHide.restored(key) || feature.liveEntry(key) == null)) queueRebuild();
        if (icons != null) {
            if (live == null) icons.reconcile(); else icons.reconcile(live);
        }
        java.util.Set<String> keys = feature.store.entries().stream().filter(entry -> ready(entry.key())
                        || !feature.unlocked() && replaced(entry.key()))
                .map(dev.howard.colorosenhance.notifications.NotificationCloudStore.Entry::key).collect(java.util.stream.Collectors.toSet());
        var rules = feature.rules();
        boolean shadeChanged = rows.publish(keys, rules.original());
        if (!changed && !shadeChanged && lastReplaceHeadsUp == rules.replaceHeadsUp()) return;
        lastReplaceHeadsUp = rules.replaceHeadsUp();
        if (shadeChanged) {
            if (index.sections().isEmpty() || !shouldCollect()) grouping = false;
            queueRebuild();
        }
        removeReplacedBanners(keys);
    }
    private void removeReplacedBanners(java.util.Set<String> keys) {
        if (!feature.rules().replaceHeadsUp() || headsUp == null || removeHeadsUp == null) return;
        for (String key : keys) {
            var item = feature.store.get(key);
            if (item != null && bannerReplaced(item.value()))
                Reflect.call(removeHeadsUp, headsUp, key, false, "Converted notification ready");
        }
    }
    void invalidate() {
        var timing = TRACE ? feature.folderTrace.rendering : null;
        long start = TRACE && timing != null ? System.nanoTime() : 0;
        if (icons != null) icons.reconcile();
        if (TRACE && timing != null && icons != null) timing.iconsNs += System.nanoTime() - start;
        queueRebuild();
    }
    void startUnlock() { if (icons != null) icons.startUnlock(); }
    void finishUnlock() { if (icons != null) icons.finishUnlock(); }
    void removed(String key) {
        rows.removed(key);
        hold.finish(key);
        deferredBinds.remove(key);
        if (icons != null) icons.removed(key);
    }
    private void queueRebuild() {
        var timing = TRACE ? feature.folderTrace.rendering : null;
        if (TRACE && timing != null && timing.requests++ == 0) timing.queued = System.nanoTime();
        if (builder != null && !rebuildQueued) {
            rebuildQueued = feature.main.post(rebuildShade);
            if (TRACE && timing != null && rebuildQueued) timing.posts++;
        }
    }
    private void rebuildShade() {
        rebuildQueued = false;
        var timing = TRACE ? feature.folderTrace.rendering : null;
        if (TRACE && timing != null && timing.rebuilds++ == 0) timing.rebuild = System.nanoTime();
        Reflect.call(rebuild, builder, 9);
    }
    void clear() {
        lockFolders();
        if (hold.finishIf(key -> true)) queueRebuild();
        if (icons != null) icons.reconcile();
        if (grouping || !rows.keys.isEmpty()) {
            grouping = false;
            rows.publish(Set.of(), null);
            queueRebuild();
        }
    }
}
