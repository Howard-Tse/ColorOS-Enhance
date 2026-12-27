package dev.lsposed.fluidcloud;

import android.app.KeyguardManager;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import dev.howard.colorosenhance.notifications.NotificationFolderSamples;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.view.View;
import dev.howard.colorosenhance.notifications.NotificationCloudPolicy;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Uses SystemUI's existing notification collection; never binds a second listener service. */
final class NotificationCloudFeature {
    final HookEntry module;
    final Handler main = new Handler(Looper.getMainLooper());
    final NotificationCloudStore<StatusBarNotification> store = new NotificationCloudStore<>();
    final NotificationCapsuleAutoHide autoHide = new NotificationCapsuleAutoHide(this);
    final NotificationShadePages shadePages = new NotificationShadePages();
    final NotificationShadePages expandedPages = new NotificationShadePages();
    final NotificationCloudHistory history = new NotificationCloudHistory();
    private final Map<String, Object> entries = new LinkedHashMap<>();
    // A platform removal can precede or bypass the display collection callback.
    private final Map<String, Long> listenerRemovals = new LinkedHashMap<>();
    private final Method all, sbn, ranking, findEntry;
    private Object collection;
    private Context context;
    private NotificationCloudRenderer nativeCloud;
    private NotificationCloudPresentation presentation;
    private NotificationCapsuleResume capsuleResume;
    private NotificationLockscreenPolicy lockPolicy;
    private NotificationAodLayout aodLayout;
    private boolean scheduled, active, updatingNative;
    private volatile boolean configured;
    private NotificationFolders folders = NotificationFolders.DEFAULT;
    private NotificationFolders savedFolders = NotificationFolders.DEFAULT;
    private NotificationFolderSamples.Mode preview;
    private final Runnable readSamples = this::refreshSamples;
    final NotificationFolderIndex.Session folderSession = new NotificationFolderIndex.Session();
    final NotificationFolderTrace folderTrace = NotificationFolderTrace.ENABLED ? new NotificationFolderTrace() : null;
    private boolean standaloneFolders, foldersActive;
    private Method getRow;
    private final Runnable afterInteraction = this::changed;
    private boolean screenBlocked;
    private String beforeLock;
    private boolean unlockedSnapshot;
    private boolean preparingUnlock;
    private boolean nativeKeyguardExit;
    private boolean historySeedPending;
    private Object observedCollection, collectionObserver;
    private final Set<String> newNotificationKeys = new HashSet<>();
    private final Set<StatusBarNotification> incoming =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private NotificationCloudActions actions;
    private NotificationCloneBadge cloneBadge;
    private NotificationCollectionPage collectionPage;
    private final NotificationOpenCleanup openCleanup;
    private int capsuleMaxDp;
    private int capsuleMinDp;
    private boolean capsuleMarquee;
    private final android.os.Binder alertRenderer = new android.os.Binder();
    private final java.util.concurrent.ExecutorService alertStatusWorker = java.util.concurrent.Executors.newSingleThreadExecutor(
            task -> new Thread(task, "coloros-notification-alert-status"));
    private record AlertStatus(boolean available, boolean lockscreen, boolean allowPrivate, Map<UserHandle, Integer> clones) { }
    private AlertStatus lastAlertStatus;
    private volatile int alertStatusGeneration;
    private NotificationCloudRules rules = NotificationCloudRules.DEFAULT;
    private final Runnable refreshTask = () -> { scheduled = false; refresh(); };

    NotificationCloudFeature(HookEntry module, ClassLoader loader) throws ReflectiveOperationException {
        this.module = module;
        Class<?> type = Reflect.type(loader, "com.android.systemui.statusbar.notification.collection.NotifCollection");
        Class<?> entry = Reflect.type(loader, "com.android.systemui.statusbar.notification.collection.NotificationEntry");
        try { getRow = Reflect.method(entry, "getRow", Reflect.type(loader,
                "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow")); }
        catch (ReflectiveOperationException ignored) { /* Older row accessors are optional. */ }
        all = Reflect.method(type, "getAllNotifs", Collection.class);
        sbn = Reflect.method(entry, "getSbn", StatusBarNotification.class);
        ranking = Reflect.method(entry, "getRanking", NotificationListenerService.Ranking.class);
        findEntry = Reflect.method(type, "getEntry", entry, String.class);
        try { lockPolicy = new NotificationLockscreenPolicy(this, loader, entry); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            failure("Lockscreen notification privacy adapter unavailable; originals retained on lock", missing);
        }
        if (lockPolicy != null) try {
            aodLayout = NotificationAodLayout.install(module, loader,
                    error -> failure("AOD notification layout refresh disabled", error));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            failure("AOD notification layout refresh unavailable", unavailable);
        }
        openCleanup = new NotificationOpenCleanup(this, loader, type, entry);
        Class<?> pipeline = Reflect.type(loader, "com.android.systemui.statusbar.notification.collection.NotifPipeline");
        Class<?> observerType = Reflect.type(loader, "com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener");
        collectionObserver = Reflect.listener(observerType, (event, args) -> {
            String name = event.getName();
            if (name.equals("onEntryRemoved")) module.lockedContentChanged(false);
            if ((name.equals("onEntryAdded") || name.equals("onEntryUpdated") || name.equals("onEntryRemoved"))
                    && NotificationFolderSamples.identify(notification(args[0]))!=null) {
                main.removeCallbacks(readSamples);
                main.post(readSamples);
            }
            if (name.equals("onEntryUpdated") && module.lockOptions.enabled() && screenBlocked && lockPolicy != null) {
                StatusBarNotification updated = notification(args[0]);
                boolean converted = store.get(updated.getKey()) != null;
                // Apply privacy changes before the normal 60 ms collection debounce.
                // Ordinary progress updates keep their current frame until the new one is ready.
                if (!lockPolicy.allows(args[0], updated, converted && rules.lockCards()))
                    module.lockedContentChanged(false);
            }
            if (!configured && !active && !standaloneFolders && !foldersActive) return;
            if ((name.equals("onEntryAdded") || name.equals("onEntryUpdated")) && enabled() && active && unlocked()) {
                StatusBarNotification posted = notification(args[0]);
                if (!posted.isOngoing()) incoming.add(posted);
                if (name.equals("onEntryAdded") && allowsAutoExpansionInOrientation())
                    newNotificationKeys.add(posted.getKey());
            }
            if (historyEnabled() && (name.equals("onEntryAdded") || name.equals("onEntryUpdated")))
                observeHistory(args[0]);
            if (presentation != null && (name.equals("onEntryAdded") || name.equals("onEntryUpdated"))) try {
                presentation.beforeRender(args[0], notification(args[0]));
            } catch (RuntimeException | LinkageError failure) {
                failure("Notification first-pass deferral unavailable", failure);
            }
            if (name.equals("onEntryRemoved")) {
                StatusBarNotification item = notification(args[0]);
                String key = item.getKey();
                var tracked = store.get(key);
                if (!listenerRemoved(item) && (tracked == null || tracked.value().getPostTime() <= item.getPostTime())) {
                    remove(item, args.length > 1 && args[1] instanceof Integer reason ? reason : -1);
                }
                listenerRemovals.remove(key, item.getPostTime());
            }
            changed();
        });
        installListenerRemoval(loader);
        for (var constructor : pipeline.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            for (int i = 0; i < parameters.length; i++) if (parameters[i] == type) {
                int argument = i;
                module.hook(constructor).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object value = chain.getArg(argument); Object result = chain.proceed(); captureCollection(value); return result;
                });
            }
        }
        module.hook(all).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (collection == null) captureCollection(chain.getThisObject());
            return chain.proceed();
        });
        try {
            Class<?> keyguard = Reflect.type(loader, "com.android.systemui.statusbar.policy.KeyguardStateControllerImpl");
            Method change = Reflect.method(keyguard, "notifyKeyguardState", void.class, boolean.class, boolean.class);
            module.hook(change).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                boolean showing = (boolean) chain.getArg(0);
                boolean entering = showing && !screenBlocked;
                if (entering) enterKeyguard();
                else if (!showing && screenBlocked) {
                    nativeKeyguardExit = !Boolean.TRUE.equals(chain.getArg(1));
                    prepareUnlock();
                }
                Object result = chain.proceed();
                if (!showing && screenBlocked) leaveKeyguard();
                else if (showing && enabled() && rules.retainOnLock()) lockPolicyChanged();
                else changed();
                return result;
            });
            try {
                Method goingAway = Reflect.method(keyguard, "notifyKeyguardGoingAway", void.class, boolean.class);
                module.hook(goingAway).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (screenBlocked) {
                        if (Boolean.TRUE.equals(chain.getArg(0))) prepareUnlock();
                        else if (preparingUnlock && context != null
                                && context.getSystemService(KeyguardManager.class).isKeyguardLocked()) cancelUnlock();
                    }
                    return chain.proceed();
                });
            } catch (NoSuchMethodException olderFirmware) { /* The showing-state callback still prepares the handoff. */ }
        } catch (ReflectiveOperationException unavailable) { module.info("Notification keyguard observer uses protected broadcasts"); }
        try {
            Method sleep = Reflect.method(Reflect.type(loader, "com.android.systemui.power.domain.interactor.PowerInteractor"),
                    "onStartedGoingToSleep", void.class, int.class);
            module.hook(sleep).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (module.lockOptions.enabled() && !screenBlocked && Looper.myLooper() == Looper.getMainLooper())
                    rememberLockSource();
                if (capsuleResume != null && enabled() && unlocked() && Looper.myLooper() == Looper.getMainLooper())
                    capsuleResume.beforeSleep();
                return chain.proceed();
            });
        } catch (ReflectiveOperationException older) { /* The keyguard callback still samples the selection. */ }
        try { presentation = new NotificationCloudPresentation(this, loader, entry); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            failure("Notification collection presentation unavailable; original notifications retained", failure);
        }
        for (var constructor : type.getDeclaredConstructors()) module.hook(constructor)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed(); captureCollection(chain.getThisObject()); return result;
                });
        for (Method method : type.getDeclaredMethods()) if (method.getName().equals("postNotification")
                || method.getName().equals("tryRemoveNotification") || method.getName().equals("dispatchEventsAndRebuildList")) {
            module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed(); collection = chain.getThisObject(); changed(); return result;
            });
        }
        configurationChanged(module.cloudValues());
    }

    private void installListenerRemoval(ClassLoader loader) {
        try {
            Class<?> type = Reflect.type(loader, "com.android.systemui.statusbar.NotificationListener");
            Method method = Reflect.method(type, "onNotificationRemoved", void.class, StatusBarNotification.class,
                    NotificationListenerService.RankingMap.class, int.class);
            module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (configured && chain.getArg(0) instanceof StatusBarNotification item
                        && chain.getArg(1) instanceof NotificationListenerService.RankingMap rankingMap
                        && chain.getArg(2) instanceof Integer reason
                        && (reason == NotificationListenerService.REASON_LISTENER_CANCEL
                            || reason == NotificationListenerService.REASON_LISTENER_CANCEL_ALL)
                        && !rankingMap.getRanking(item.getKey(), new NotificationListenerService.Ranking())) {
                    main.post(() -> {
                        try { listenerRemove(item, reason); }
                        catch (RuntimeException | LinkageError unavailable) {
                            failure("Notification listener dismissal could not be synchronized", unavailable);
                        }
                    });
                }
                return result;
            });
            module.info("Notification listener dismissal synchronization connected");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            failure("Notification listener dismissal synchronization unavailable", unavailable);
        }
    }

    private void listenerRemove(StatusBarNotification item, int reason) {
        String key = item.getKey();
        if (!enabled() || collection == null || listenerRemoved(item)) return;
        var tracked = store.get(key);
        if ((tracked == null || tracked.value().getPostTime() != item.getPostTime()) && !store.suppressed(key)) return;
        Object current = Reflect.call(findEntry, collection, key);
        if (current == null || notification(current).getPostTime() != item.getPostTime()) return;
        listenerRemovals.put(key, item.getPostTime());
        remove(item, reason);
        if (presentation != null) presentation.invalidate();
        changed();
    }

    boolean listenerRemoved(StatusBarNotification item) {
        Long removed = listenerRemovals.get(item.getKey());
        return removed != null && item.getPostTime() <= removed;
    }

    private void remove(StatusBarNotification item, int reason) {
        module.lockedContentChanged(false);
        String key = item.getKey();
        if (rules.history() && reason >= 0) {
            long now = android.os.SystemClock.elapsedRealtime();
            history.removed(item, reason, now, openCleanup.consumeOpen(item, now), historyEnabled());
        }
        folderSession.remove(key);
        newNotificationKeys.remove(key);
        autoHide.removed(key);
        if (capsuleResume != null) capsuleResume.removed(key);
        if (presentation != null) presentation.removed(key);
        store.remove(key);
    }
    private void captureCollection(Object value) {
        if (value == null) return;
        collection = value;
        main.post(() -> {
            if (observedCollection == value) return;
            try {
                if (observedCollection != null) listenerRemovals.clear();
                Object listeners = Reflect.get(Reflect.field(value.getClass(), "mNotifCollectionListeners", Object.class), value);
                Method add;
                try { add = Reflect.method(listeners.getClass(), "addIfAbsent", boolean.class, Object.class); }
                catch (NoSuchMethodException legacy) { add = Reflect.method(listeners.getClass(), "add", boolean.class, Object.class); }
                Reflect.call(add, listeners, collectionObserver); observedCollection = value;
                module.info("Notification collection lifecycle observer connected");
                refreshSamples();
                changed();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                failure("Notification lifecycle observer unavailable; originals retained", failure);
            }
        });
    }
    private void refreshSamples() {
        try {
            var next = NotificationFolderSamples.current(liveNotifications());
            if (preview == next) return;
            preview = next;
            var effective = NotificationFolderSamples.overlay(savedFolders,preview);
            if (effective.equals(folders)) return;
            folders = effective;
            standaloneFolders = effective.standalone();
            folderSession.invalidate();
            if (presentation != null) presentation.configurationChanged();
            changed();
        } catch (RuntimeException | LinkageError unavailable) {
            failure("Notification preview unavailable",unavailable);
        }
    }
    void shadeContext(Context host) {
        if (context == null && standaloneFolders) initialize(host);
    }
    private void initialize(Context host) {
        if (context == null) {
            context = host;
            actions = new NotificationCloudActions(this, host);
            cloneBadge = new NotificationCloneBadge(host);
            try { NativeNotificationMenu.install(this, actions, host.getClassLoader()); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                failure("ColorOS notification-card menu unavailable", failure);
            }
            try {
                collectionPage = new NotificationCollectionPage(this, host.getClassLoader());
                module.report(DiagnosticPoint.NOTIFICATION_FOLDERS, DiagnosticPoint.State.INSTALLED);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                module.report(DiagnosticPoint.NOTIFICATION_FOLDERS, DiagnosticPoint.State.UNSUPPORTED);
                failure("In-shade collection page unavailable; originals retained", failure);
            }
            NotificationChannelMetadata.install(this, host);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context ignored, Intent intent) {
                    if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) enterKeyguard();
                    else if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                        if (screenBlocked) prepareUnlock();
                        leaveKeyguard();
                        return;
                    } else {
                        beforeLock = null;
                        module.lockedContentChanged(true);
                        history.clear();
                        historySeedPending = true;
                        if (capsuleResume != null) capsuleResume.reset();
                        if (presentation != null) presentation.finishUnlock();
                    }
                    changed();
                }
            };
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF); filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction("android.intent.action.USER_SWITCHED"); filter.addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE);
            filter.addAction("android.intent.action.USER_ADDED"); filter.addAction("android.intent.action.USER_REMOVED");
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            changed();
        }
    }
    void context(View root, Context host) {
        initialize(host);
        ClassLoader loader = root.getClass().getClassLoader();
        if (nativeCloud == null || nativeCloud.loader() != loader) try {
            if (aodLayout != null) aodLayout.clear();
            if (capsuleResume != null) { capsuleResume.close(); capsuleResume = null; }
            if (nativeCloud != null) nativeCloud.close();
            shadePages.clear();
            expandedPages.clear();
            Class<?> container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
            var templates = ColorOs16Plugin.templates(container);
            nativeCloud = templates != null ? new LegacyNotificationCloud(this, loader, host, templates)
                    : new NativeNotificationCloud(this, root, host);
            try { capsuleResume = new NotificationCapsuleResume(this, loader); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                failure("Notification capsule unlock selection unavailable", unavailable);
            }
            changed();
            module.report(DiagnosticPoint.NOTIFICATION_RENDERER, DiagnosticPoint.State.READY);
            module.info("Notification cloud native source connected");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            nativeCloud = null;
            module.report(DiagnosticPoint.NOTIFICATION_RENDERER, DiagnosticPoint.State.UNSUPPORTED);
            failure("Notification cloud contract unavailable; original notifications retained", failure);
        }
        if (root.getDisplay() == null || root.getDisplay().getDisplayId() == android.view.Display.DEFAULT_DISPLAY) {
            if (capsuleResume != null) capsuleResume.host(root);
            autoHide.host(root);
        }
    }
    private void rememberLockSource() {
        var source = module.nativeCapsules();
        var pill = source == null ? null : source.selected();
        beforeLock = pill != null ? pill.key() : capsuleResume == null ? null : capsuleResume.displayedKey();
        if (module.mediaWaves != null) module.mediaWaves.rememberTemplate(pill == null ? null : pill.view());
    }
    private void enterKeyguard() {
        autoHide.lock();
        var marquee = module.capsuleMarquee();
        if (marquee != null) marquee.cancelFloatingReturn();
        if (module.lockOptions.enabled() && !screenBlocked && beforeLock == null) rememberLockSource();
        incoming.clear();
        nativeKeyguardExit = false;
        if (capsuleResume != null) capsuleResume.cancelNativeExit();
        if (!screenBlocked && unlocked() && capsuleResume != null) capsuleResume.remember();
        if (preparingUnlock) cancelUnlock();
        screenBlocked = true;
        unlockedSnapshot = false;
        folderSession.reset();
        if (collectionPage != null) collectionPage.endSession();
        if (presentation != null) presentation.lockFolders();
        history.forgetLive();
        historySeedPending = true;
        if (actions != null) actions.closeHistory();
        if (rules.history() && nativeCloud != null) nativeCloud.hideHistoricalPages();
    }
    private void cancelUnlock() {
        nativeKeyguardExit = false;
        preparingUnlock = false;
        module.lockedContentChanged(false);
        if (presentation != null) presentation.finishUnlock();
        if (capsuleResume != null) {
            capsuleResume.cancelNativeExit();
            capsuleResume.cancelUnlock();
        }
    }
    boolean nativeKeyguardExit() { return nativeKeyguardExit; }
    private void prepareUnlock() {
        module.lockedContentChanged(true);
        if (aodLayout != null) aodLayout.clear();
        if (preparingUnlock || !enabled() || nativeCloud == null || collection == null) return;
        preparingUnlock = true;
        if (presentation != null) presentation.startUnlock();
        if (capsuleResume != null) capsuleResume.startUnlock();
    }
    private void leaveKeyguard() {
        beforeLock = null;
        if (aodLayout != null) aodLayout.clear();
        screenBlocked = false;
        preparingUnlock = false;
        if (capsuleResume != null) capsuleResume.confirmUnlock();
        if (!configured && !active && !standaloneFolders && !foldersActive) return;
        main.removeCallbacks(refreshTask);
        scheduled = true;
        main.postAtFrontOfQueue(refreshTask);
    }
    void lockPolicyChanged() {
        module.lockedContentChanged(true);
        if (!screenBlocked || !enabled() || !rules.retainOnLock()) return;
        main.removeCallbacks(refreshTask);
        scheduled = true;
        main.postAtFrontOfQueue(refreshTask);
    }
    void lockCardsPublished(Set<String> keys, boolean rebound) {
        if (aodLayout != null) aodLayout.publish(keys, rebound);
    }
    void changed() {
        if (!configured && !active && !standaloneFolders && !foldersActive) return;
        if (!scheduled) { scheduled = true; main.postDelayed(refreshTask, 60); }
    }
    void autoHideChanged() {
        main.removeCallbacks(refreshTask);
        scheduled = true;
        main.post(refreshTask);
    }
    boolean hasShadeCard(String key) {
        return rules.shadeCards() && nativeCloud != null && nativeCloud.hasShadeCard(key);
    }
    void configurationChanged(Map<String, ?> values) {
        NotificationCloudRules next = NotificationCloudRules.from(values);
        NotificationFolders nextFolders = NotificationFolders.from(values);
        boolean enabled = Boolean.TRUE.equals(values.get("enabled")) && Boolean.TRUE.equals(values.get(NotificationCloudRules.ENABLED));
        CapsuleSize sizing = module.config.capsuleSize();
        int max = sizing.mode() == CapsuleSize.Mode.FIXED ? sizing.width()
                : values.get("notification_capsule_max_dp") instanceof Number n ? Math.max(0, Math.min(240, n.intValue())) : 0;
        int min = !enabled || sizing.mode() == CapsuleSize.Mode.FIXED ? 0
                : values.get("notification_capsule_min_dp") instanceof Number n ? Math.max(0, Math.min(240, n.intValue())) : 120;
        boolean marquee = enabled && Boolean.TRUE.equals(values.get(CapsuleMarqueeOptions.ENABLED));
        var hide = NotificationAutoHideOptions.from(values);
        var scroll = CapsuleMarqueeOptions.from(values);
        main.post(() -> {
            boolean hideChanged = autoHide.configure(hide, scroll, configured != enabled || !rules.equals(next));
            boolean foldersChanged = !savedFolders.equals(nextFolders);
            if (!foldersChanged && configured == enabled && capsuleMaxDp == max && capsuleMinDp == min
                    && capsuleMarquee == marquee && rules.equals(next) && !hideChanged) return;
            if (!enabled || !rules.equals(next)) {
                if (capsuleResume != null) capsuleResume.reset();
                if (presentation != null) presentation.finishUnlock();
            }
            if (!enabled || !next.groupApps()) {
                shadePages.clear();
                expandedPages.clear();
            }
            if (!enabled || !next.history() || !rules.history() || !sameHistoryScope(rules, next)) {
                history.clear();
                historySeedPending = true;
                if (actions != null) actions.closeHistory();
            }
            folderSession.invalidate();
            savedFolders = nextFolders;
            folders = NotificationFolderSamples.overlay(savedFolders,preview);
            standaloneFolders = folders.standalone();
            if (foldersChanged && presentation != null) presentation.configurationChanged();
            rules = next; configured = enabled; capsuleMaxDp = max; capsuleMinDp = min; capsuleMarquee = marquee;
            if (enabled) module.report(DiagnosticPoint.CAPSULE_BOUNDS, DiagnosticPoint.State.WAITING);
            changed();
        });
    }
    boolean enabled() {
        return configured;
    }
    boolean unlocked() {
        return unlockedSnapshot && !screenBlocked;
    }
    NotificationCloudRules rules() { return rules; }
    private boolean historyEnabled() { return enabled() && unlocked() && rules.history() && nativeCloud != null; }

    private static boolean sameHistoryScope(NotificationCloudRules current, NotificationCloudRules next) {
        return current.systemNotifications() == next.systemNotifications()
                && current.denylist() == next.denylist() && current.allowed().equals(next.allowed())
                && current.denied().equals(next.denied()) && current.clones().equals(next.clones())
                && current.overrides().equals(next.overrides()) && current.ordinary() == next.ordinary()
                && current.silent() == next.silent();
    }

    private void observeHistory(Object entry) {
        try {
            StatusBarNotification item = notification(entry);
            if (!store.suppressed(item.getKey()) && eligible(entry, item))
                history.observe(item, android.os.SystemClock.elapsedRealtime());
        } catch (RuntimeException | LinkageError unavailable) {
            // Malformed application extras must not prevent an ordinary live notification from rendering.
        }
    }
    int capsuleMaxDp() { return capsuleMaxDp; }
    int capsuleMinimum(View view) {
        if (capsuleMinDp <= 0 || !isConvertedCapsule(view)) return 0;
        DiagnosticPoint.CAPSULE_BOUNDS.observed("minimum");
        return Math.round(capsuleMinDp * view.getResources().getDisplayMetrics().density);
    }
    int drawableWidth(View view, int requested, int limit) {
        return CapsuleSize.boundedWidth(requested, capsuleMinimum(view), module.capsuleDrawableLimit(view, limit));
    }
    boolean capsuleMarquee() { return capsuleMarquee; }
    int capsuleWidthLimit(View view) { return nativeCloud == null ? Integer.MAX_VALUE : nativeCloud.capsuleWidthLimit(view); }
    boolean isConvertedCapsule(View view) { return nativeCloud != null && nativeCloud.isConvertedCapsule(view); }
    String ongoingCapsuleKey(View view) { return nativeCloud == null ? null : nativeCloud.ongoingCapsuleKey(view); }
    private void refresh() {
        module.lockedContentChanged(false);
        KeyguardManager keyguard = context == null ? null : context.getSystemService(KeyguardManager.class);
        unlockedSnapshot = !screenBlocked && keyguard != null && !keyguard.isKeyguardLocked();
        boolean awake = unlocked();
        foldersActive = standaloneFolders && awake;
        boolean nextActive = enabled() && (awake || rules.retainOnLock() && lockPolicy != null) && nativeCloud != null;
        publishAlertStatus(nextActive && collection != null && nativeCloud.available() && rules.muteAlerts(!awake), !awake);
        if (!nextActive || collection == null) {
            autoHide.pause();
            if (aodLayout != null) aodLayout.clear();
            boolean standalone = standaloneFolders && awake && collection != null && presentation != null;
            if (!standalone) {
                folderSession.reset();
                if (presentation != null) presentation.clear();
                if (collectionPage != null) collectionPage.endSession();
            }
            if (active && nativeCloud != null) nativeCloud.update(java.util.List.of(), rules);
            // A successful open stays cleared until the source notification is removed, including across lock/unlock.
            if (!enabled()) { store.clear(); listenerRemovals.clear(); } else store.forgetViews();
            if (actions != null) actions.retainFloatingButtons(java.util.Set.of());
            entries.clear(); newNotificationKeys.clear(); incoming.clear(); active = false;
            foldersActive = standalone;
            if (standalone) try {
                presentation.refresh(liveNotifications());
                if (collectionPage != null) collectionPage.refresh();
            } catch (RuntimeException | LinkageError failure) {
                presentation.clear();
                if (collectionPage != null) collectionPage.endSession();
                failure("Standalone collection unavailable; originals retained", failure);
            }
            return;
        }
        try {
            var next = new LinkedHashMap<String, Object>();
            Set<String> reminders = newNotificationKeys.isEmpty() ? Set.of() : new HashSet<>();
            java.util.Set<String> liveKeys = new java.util.HashSet<>();
            var live = new ArrayList<StatusBarNotification>();
            var stillPending = listenerRemovals.isEmpty() ? null : new HashSet<String>();
            for (Object entry : (Collection<?>) Reflect.call(all, collection)) {
                StatusBarNotification notification = notification(entry);
                if (listenerRemoved(notification)) {
                    if (stillPending != null) stillPending.add(notification.getKey());
                    continue;
                }
                live.add(notification);
                String key = notification.getKey();
                liveKeys.add(key);
                var mode = mode(entry, notification);
                if (mode == NotificationCloudRules.Mode.NATIVE || !awake && !lockPolicy.allows(entry, notification, rules.lockCards())) continue;
                next.put(key, entry);
                var current = store.get(key);
                if (mode == NotificationCloudRules.Mode.EXPAND && newNotificationKeys.contains(key)) reminders.add(key);
                if (historyEnabled() && (historySeedPending || current == null || current.value() != notification))
                    observeHistory(entry);
                if (current == null || current.value() != notification) {
                    store.put(key, notification.getPackageName(), notification.getNotification().getChannelId(), notification);
                }
            }
            if (stillPending != null) listenerRemovals.keySet().retainAll(stillPending);
            if (historyEnabled()) {
                history.retainLive(next.keySet());
                historySeedPending = false;
            }
            store.retainSuppressed(liveKeys);
            newNotificationKeys.clear();
            Set<String> autoExpand = awake && !reminders.isEmpty() && permitsAutoExpansion() ? reminders : Set.of();
            if (actions != null) actions.retainFloatingButtons(next.keySet());
            for (var entry : store.entries()) if (!next.containsKey(entry.key())) store.forgetView(entry.key());
            entries.clear(); entries.putAll(next);
            updatingNative = true;
            try {
                var shown = store.entries().stream().filter(e -> !store.suppressed(e.key())).toList();
                nativeCloud.update(autoHide.update(shown, liveKeys), rules, autoExpand);
                autoHide.refresh();
            }
            finally { updatingNative = false; }
            if (presentation != null) presentation.refresh(live);
            if (collectionPage != null) collectionPage.refresh();
            active = true;
        } catch (RuntimeException | LinkageError failure) {
            newNotificationKeys.clear();
            // A late callback from the failed projection must not hide originals again.
            for (var item : store.entries()) store.expire(item.key(), item.revision());
            if (presentation != null) presentation.clear();
            try {
                if (nativeCloud != null) nativeCloud.update(java.util.List.of(), rules);
            } catch (RuntimeException | LinkageError cleanup) {
                failure("Failed notification projection cleanup unavailable", cleanup);
            }
            readinessChanged();
            failure("Notification conversion failed; originals retained", failure);
        } finally {
            incoming.clear();
        }
    }
    boolean incomingMessage(StatusBarNotification item) {
        if (!incoming.contains(item) || !unlocked() || capsuleResume == null) return false;
        Object entry = entries.get(item.getKey());
        if (entry == null) return false;
        return kind(entry, item) == NotificationCloudRules.Kind.ORDINARY && permitsAutoExpansion();
    }

    NotificationCloudRules.Kind kind(Object entry, StatusBarNotification item) {
        var rank = (NotificationListenerService.Ranking) Reflect.call(ranking, entry);
        return NotificationCloudPolicy.kind(item, rank.getImportance(),
                rank.getChannel() == null ? NotificationManager.IMPORTANCE_UNSPECIFIED : rank.getChannel().getImportance());
    }

    void showIncoming(Object owner, String key) {
        if (capsuleResume != null) capsuleResume.showIncoming(owner, key);
    }
    void showYielded(String key) {
        if (capsuleResume != null && unlocked() && permitsAutoExpansion()) capsuleResume.showYielded(key);
    }
    private boolean permitsAutoExpansion() {
        if (!allowsAutoExpansionInOrientation()) return false;
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            return manager != null && manager.getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL;
        } catch (SecurityException unavailable) {
            return false;
        }
    }
    private boolean allowsAutoExpansionInOrientation() {
        return context != null && NotificationCloudPolicy.allowsAutoExpansion(
                context.getResources().getConfiguration().orientation,
                Boolean.TRUE.equals(module.cloudValues().get(NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND)));
    }
    private void publishAlertStatus(boolean available, boolean lockscreen) {
        if (context == null) return;
        Boolean allowPrivate = available && lockscreen ? lockPolicy.alertPrivateContentAllowed() : null;
        if (lockscreen && allowPrivate == null) available = false;
        Map<UserHandle, Integer> clones = available && !lockscreen ? cloneUsers() : Map.of();
        var status = new AlertStatus(available, available && lockscreen, Boolean.TRUE.equals(allowPrivate), clones);
        if (status.equals(lastAlertStatus)) return;
        lastAlertStatus = status;
        int generation = ++alertStatusGeneration;
        android.os.Bundle args = new android.os.Bundle();
        args.putBinder("renderer", available ? alertRenderer : null);
        args.putBoolean("lockscreen", status.lockscreen());
        args.putBoolean("allow_private", status.allowPrivate());
        var users = new ArrayList<>(clones.keySet());
        args.putParcelableArrayList("clone_users", users);
        args.putIntArray("clone_serials", users.stream().mapToInt(clones::get).toArray());
        alertStatusWorker.execute(() -> {
            if (generation != alertStatusGeneration) return;
            try { context.getContentResolver().call(dev.howard.colorosenhance.notifications.NotificationMetadataProvider.URI,
                    "publish_alert_renderer", null, args); }
            catch (RuntimeException unavailable) {
                main.post(() -> {
                    if (generation == alertStatusGeneration) lastAlertStatus = null;
                });
            }
        });
    }
    void failure(String message, Throwable error) {
        // Parser exception messages can include application-supplied notification text.
        Throwable cause = error;
        for (int i = 0; i < 8 && cause.getCause() != null && cause.getCause() != cause; i++) cause = cause.getCause();
        module.info(message + " (" + cause.getClass().getSimpleName() + ")");
    }
    private boolean eligible(Object entry, StatusBarNotification sbn) {
        return mode(entry, sbn) != NotificationCloudRules.Mode.NATIVE;
    }
    NotificationFolders folders() { return folders; }
    NotificationFolders savedFolders() { return savedFolders; }
    boolean foldersEnabled() { return enabled() || standaloneFolders; }
    NotificationListenerService.Ranking ranking(Object entry) {
        return (NotificationListenerService.Ranking) Reflect.call(ranking,entry);
    }
    View notificationRow(Object entry) {
        return getRow == null ? null : (View) Reflect.call(getRow, entry);
    }
    boolean interacting(Object entry) {
        var row = notificationRow(entry);
        if (row == null || !(row.isPressed() || row.hasFocus() && row.findFocus() instanceof android.widget.EditText
                || row.getTranslationX() != 0f)) return false;
        if (!main.hasCallbacks(afterInteraction)) main.postDelayed(afterInteraction,300);
        return true;
    }
    boolean conversionOwns(Object entry, StatusBarNotification item) {
        return enabled() && (store.suppressed(item.getKey()) || store.get(item.getKey()) != null
                || eligible(entry,item));
    }
    boolean routeConverted(Object entry, StatusBarNotification item) {
        if (rules.original() != NotificationCloudRules.Original.COLLECT) return true;
        if (!unlocked()) return folders.get(NotificationFolders.CLOUD).enabled();
        try { return folderSession.destination(this,entry,item,true) != null; }
        catch (RuntimeException | LinkageError unavailable) { return false; }
    }
    boolean mayReplaceBanner(Object entry, StatusBarNotification notification) {
        if (!enabled() || !unlocked() || nativeCloud == null || !nativeCloud.available() || notification == null
                || !rules.replaceHeadsUp()) return false;
        return !store.suppressed(notification.getKey(), notification) && !autoHide.restored(entry, notification)
                && eligible(entry, notification) && routeConverted(entry,notification);
    }
    boolean mayHoldOriginal(Object entry, StatusBarNotification notification) {
        return canConvertForIcon(entry, notification) && (unlocked() || rules.retainOnLock()
                && lockPolicy != null && lockPolicy.allows(entry, notification, rules.lockCards()));
    }
    boolean canConvertForIcon(Object entry, StatusBarNotification notification) {
        return enabled() && nativeCloud != null && nativeCloud.available() && rules.hideOriginal()
                && !listenerRemoved(notification) && !store.suppressed(notification.getKey(), notification)
                && !autoHide.restored(entry, notification) && eligible(entry, notification)
                && (rules.original() != NotificationCloudRules.Original.COLLECT || collectionSupported() && routeConverted(entry,notification));
    }
    boolean convertibleAfterUnlock(Object entry) {
        StatusBarNotification source = notification(entry);
        return enabled() && !store.suppressed(source.getKey()) && !autoHide.hidden(source.getKey()) && eligible(entry, source);
    }
    void conversionFailed(String key, long generation) {
        if (store.expire(key, generation)) {
            if (presentation != null) presentation.failed(key);
            changed();
        }
    }
    boolean ready(String key, long generation) {
        if (autoHide.restored(key)) return false;
        var item = store.get(key);
        if (item == null || !store.ready(key, generation) || item.ready()) return false;
        DiagnosticPoint.NOTIFICATION_CLOUD.observed();
        DiagnosticPoint.NOTIFICATION_RENDERER.observed();
        DiagnosticPoint.CLOUD_EXTRAS.observed();
        return true;
    }
    void readinessChanged() {
        module.lockedContentChanged(false);
        // Synchronous readiness is picked up by refresh() with its collection snapshot.
        if (updatingNative) return;
        autoHide.refresh();
        if (presentation != null) presentation.refresh();
        if (collectionPage != null) collectionPage.refresh();
    }
    private NotificationCloudRules.Mode mode(Object entry, StatusBarNotification sbn) {
        if (NotificationFolderSamples.identify(sbn)!=null) return NotificationCloudRules.Mode.NATIVE;
        int serial = cloneSerial(sbn);
        if (!NotificationCloudPolicy.acceptsUser(sbn, serial, rules))
            return NotificationCloudRules.Mode.NATIVE;
        if (!rules.accepts(sbn.getPackageName(), serial))
            return NotificationCloudRules.Mode.NATIVE;
        if (Notification.CATEGORY_CALL.equals(sbn.getNotification().category)) try {
            var app = context.getPackageManager().getApplicationInfo(sbn.getPackageName(), 0);
            if ((app.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) return NotificationCloudRules.Mode.NATIVE;
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) { return NotificationCloudRules.Mode.NATIVE; }
        var rank = (NotificationListenerService.Ranking) Reflect.call(ranking, entry);
        return NotificationCloudPolicy.evaluate(sbn, true, serial,
                rank.getImportance(), rank.getChannel() == null ? NotificationManager.IMPORTANCE_UNSPECIFIED : rank.getChannel().getImportance(), rank.isSuspended(), rules);
    }
    Map<UserHandle, Integer> cloneUsers() { return lockPolicy == null ? Map.of() : lockPolicy.cloneUsers(); }
    int lockedUser() { return lockPolicy == null || preparingUnlock || nativeKeyguardExit ? -1 : lockPolicy.lockedUser(); }
    boolean prefersNativeCapsule() { return capsuleResume != null && capsuleResume.prefersNative(); }
    void selectedOnLock(String key) {
        beforeLock = key;
        if (capsuleResume != null) capsuleResume.selectedOnLock(key);
    }
    String displayedKey() {
        var source = module.nativeCapsules();
        String current = source == null ? null : source.selectedKey();
        if (current == null && capsuleResume != null) current = capsuleResume.displayedKey();
        return current != null ? current : beforeLock;
    }
    boolean allowedNativeNotification(String key) {
        if (collection == null || lockPolicy == null) return false;
        Object entry = Reflect.call(findEntry, collection, key);
        return entry != null && !listenerRemoved(notification(entry)) && lockPolicy.allows(entry, notification(entry), false);
    }
    LockCapsuleContent lockedCapsule(String selected) {
        if (!active || !enabled() || unlocked() || !rules.retainOnLock() || lockPolicy == null
                || preparingUnlock || nativeKeyguardExit || collection == null || context == null) return null;
        StatusBarNotification latest = null;
        long revision = 0;
        if (selected == null && capsuleResume != null) selected = capsuleResume.lockedSelection();
        for (var item : store.entries()) {
            if (!item.ready() || store.suppressed(item.key()) || autoHide.hidden(item.key()) || listenerRemoved(item.value())) continue;
            Object entry = entries.get(item.key());
            if (entry == null || Reflect.call(findEntry, collection, item.key()) != entry
                    || notification(entry) != item.value() || !lockPolicy.allows(entry, item.value(), rules.lockCards())) continue;
            if (latest == null || item.key().equals(selected) || item.value().getPostTime() > latest.getPostTime()) {
                latest = item.value();
                revision = item.revision();
                if (item.key().equals(selected)) break;
            }
        }
        if (latest == null) return null;
        var appearance = capsuleAppearance(latest, rules);
        var n = latest.getNotification();
        var icon = capsuleIcon(latest, appearance.icon());
        String label = NativeNotificationCapsule.captionText(latest, context, appearance.text());
        int max = n.extras == null ? 0 : n.extras.getInt(Notification.EXTRA_PROGRESS_MAX);
        int progress = max > 0 ? Math.clamp(n.extras.getInt(Notification.EXTRA_PROGRESS) * 100L / max, 0, 100) : -1;
        return new LockCapsuleContent("notification:" + latest.getKey(), label,
                icon != null ? icon : n.getSmallIcon(), progress, revision, null, progress < 0 && !latest.isOngoing());
    }
    int cloneSerial(StatusBarNotification sbn) {
        return lockPolicy == null || android.os.Process.myUserHandle().equals(sbn.getUser()) || NotificationCloudPolicy.forAllUsers(sbn)
                ? NotificationCloudRules.MAIN_APP : lockPolicy.cloneSerial(sbn.getUser());
    }
    NotificationCloudRules.CapsuleAppearance capsuleAppearance(StatusBarNotification source, NotificationCloudRules rules) {
        return rules.capsuleAppearance(source.getPackageName(), cloneSerial(source));
    }
    Icon capsuleIcon(StatusBarNotification source, NotificationCloudRules.CapsuleIcon choice) {
        return cloneBadge == null ? null : cloneBadge.selectCapsuleIcon(source, choice, cloneSerial(source));
    }
    StatusBarNotification renderNotification(java.util.List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        return renderNotification(group, null);
    }
    StatusBarNotification renderNotification(java.util.List<NotificationCloudStore.Entry<StatusBarNotification>> group,
            NotificationShadePages.Page page) {
        StatusBarNotification render = actions == null ? group.getFirst().value().clone() : actions.decorate(group, rules, page);
        if (page != null ? page.locked() : !unlocked() && rules.lockCards()) {
            NotificationLockscreenCards.preparePreview(render.getNotification());
        }
        if (cloneBadge != null) cloneBadge.decorate(render, cloneSerial(render));
        return render;
    }
    NotificationShadePages.Page shadePage(java.util.List<NotificationCloudStore.Entry<StatusBarNotification>> group,
            boolean showShade, boolean locked) {
        return showShade && nativeCloud != null && nativeCloud.supportsGroupPager()
                ? shadePages.resolve(group, locked ? java.util.List.of() : historicalMembers(group), locked) : null;
    }
    NotificationShadePages.Page expandPage(java.util.List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        return unlocked() ? expandedPages.resolve(group, historicalMembers(group), false) : null;
    }
    java.util.List<NotificationCloudStore.Entry<StatusBarNotification>> historicalMembers(
            java.util.List<NotificationCloudStore.Entry<StatusBarNotification>> group) {
        return historyEnabled() ? history.forGroup(group) : java.util.List.of();
    }
    boolean selectShadePage(NotificationShadePages.Page from, int position) {
        var live = shadePages.current(from.rowKey());
        if (live == null || live.locked() != from.locked() || position < 0 || position >= from.members().size()
                || position >= live.members().size()) return false;
        var next = live.at(position);
        if (!next.member().key().equals(from.at(position).member().key())) return false;
        if (nativeCloud == null || !canRenderShadePage(next)) return false;
        if (live.member().key().equals(next.member().key())) return true;
        try {
            nativeCloud.showShadePage(next);
            shadePages.turned(next);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            failure("Grouped notification page unavailable", failure);
            changed();
            return false;
        }
    }
    boolean canRenderShadePage(NotificationShadePages.Page page) {
        if (!enabled() || page.locked() == unlocked()) return false;
        if (page.historical()) return !page.locked() && rules.shadeCards() && canRenderHistoricalPage(page);
        var member = page.member();
        Object entry = liveEntry(member.key());
        if (entry == null || notification(entry) != member.value() || store.suppressed(member.key())) return false;
        return page.locked()
                ? rules.retainOnLock() && rules.lockCards() && lockPolicy != null && lockPolicy.allows(entry, member.value(), true)
                : rules.shadeCards() && !context.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    boolean canRenderExpandedPage(NotificationShadePages.Page page) {
        if (!enabled() || !unlocked()) return false;
        if (page.historical()) return canRenderHistoricalPage(page);
        var member = page.member();
        Object entry = liveEntry(member.key());
        return entry != null && notification(entry) == member.value() && !store.suppressed(member.key());
    }
    private boolean canRenderHistoricalPage(NotificationShadePages.Page page) {
        var source = liveEntry(page.rowKey());
        return historyEnabled() && history.contains(page.member()) && source != null
                && notification(source) == page.anchor().value() && !store.suppressed(page.rowKey());
    }
    NotificationShadePages.Page expandedPage(String key) {
        return nativeCloud == null ? null : nativeCloud.expandedPage(key);
    }
    boolean handlesExpandedSwipe(View row, int direction) {
        return nativeCloud != null && nativeCloud.handlesExpandedSwipe(row, direction);
    }
    String menuMember(String key) {
        var page = expandedPage(key);
        if (page == null) page = shadePages.current(key);
        if (page != null) return page.historical() ? page.rowKey() : page.member().key();
        var group = group(key);
        return group.isEmpty() ? key : NotificationCloudGrouping.latest(group).key();
    }
    boolean historicalMenu(String key) {
        var page = expandedPage(key);
        if (page == null) page = shadePages.current(key);
        return page != null && page.historical();
    }
    java.util.List<NotificationCloudStore.Entry<StatusBarNotification>> group(String key) {
        var item = store.get(key); if (item == null) return java.util.List.of();
        if (!rules.groupApps()) return java.util.List.of(item);
        NotificationCloudGrouping.Identity identity = NotificationCloudGrouping.identity(item.value());
        return store.entries().stream().filter(entry -> !store.suppressed(entry.key()) && NotificationCloudGrouping.identity(entry.value()).equals(identity)).toList();
    }
    void dismissCard(String key) {
        dismissCard(key, null);
    }
    void dismissCard(String key, Set<String> startedWith) {
        if (!enabled() || !unlocked() || !rules.swipeDismiss() || !store.ready(key)) return;
        var members = group(key);
        if (rules.history()) history.clearGroup(members);
        for (var entry : members) {
            if (startedWith != null && !startedWith.contains(entry.key())) continue;
            if (!dismissOriginal(entry.key())) returnOriginal(entry.key());
        }
    }
    boolean open(String key) {
        return open(key, null);
    }
    boolean open(String key, View anchor) {
        if (nativeCloud == null || !unlocked()) return false;
        var item = store.get(key);
        if (item == null) return false;
        armOpen(key, item.value().getNotification().contentIntent);
        return nativeCloud.open(key, anchor);
    }
    Runnable prepareFloatingReturn(String key) {
        var marquee = module.capsuleMarquee();
        if (!capsuleMarquee || marquee == null || nativeCloud == null) return null;
        var members = group(key);
        if (members.isEmpty()) return null;
        // The button may belong to an older page. The capsule always represents
        // the latest live member, even if no compact view has been drawn yet.
        var latest = NotificationCloudGrouping.latest(members);
        String source = latest.key();
        long revision = latest.revision();
        var renderer = nativeCloud;
        var caption = renderer.returningCaption(members.getFirst().key(), revision);
        if (caption == null) return null;
        return marquee.beginFloatingReturn(view -> {
            if (!unlocked() || !enabled() || nativeCloud != renderer) return null;
            var current = store.get(source);
            // Dispatch can dismiss the row before the plugin finishes drawing
            // its exit. Only the still visible original label is eligible.
            return current == null || current.revision() == revision ? caption.apply(view) : null;
        });
    }

    void armOpen(String key, PendingIntent target) { openCleanup.arm(key, target); }
    void armGroupOpen(String key) {
        var page = expandedPage(key);
        if (page != null) {
            var member = page.member();
            armOpen(member.key(), member.value().getNotification().contentIntent);
            return;
        }
        var group = group(key);
        if (group.isEmpty()) return;
        var item = NotificationCloudGrouping.latest(group);
        armOpen(item.key(), item.value().getNotification().contentIntent);
    }
    void armGroupOpen(String key, PendingIntent target) {
        var page = shadePages.current(key);
        if (page != null && target.equals(page.member().value().getNotification().contentIntent)) {
            armOpen(page.member().key(), target);
            return;
        }
        var group = group(key);
        if (group.isEmpty()) return;
        var item = NotificationCloudGrouping.latest(group);
        if (target.equals(item.value().getNotification().contentIntent)) armOpen(item.key(), target);
    }
    Object liveEntry(String key) { return collection == null ? null : Reflect.call(findEntry, collection, key); }
    java.util.List<StatusBarNotification> liveNotifications() {
        if (collection == null) return java.util.List.of();
        return ((Collection<?>) Reflect.call(all, collection)).stream().map(this::notification).toList();
    }
    boolean dismissOriginal(String key) { return openCleanup.dismiss(collection, liveEntry(key)); }
    void closeCard(Runnable continuation) { if (nativeCloud != null) nativeCloud.closeCard(continuation); }
    void original(String key) {
        if (collectionPage != null) collectionPage.close();
        returnOriginal(key);
        if (actions != null) actions.showOriginal(key);
    }
    Object originalEntry(String key) { return entries.get(key); }
    StatusBarNotification notification(Object entry) { return (StatusBarNotification) Reflect.call(sbn, entry); }
    void openCollection(View anchor, android.view.ViewGroup stack, String id) {
        if (collectionPage == null) return;
        try {
            collectionPage.select(anchor,stack,id);
        } catch (RuntimeException | LinkageError error) {
            failure("Notification selection failed; restoring originals",error);
            collectionPage.endSession();
            collectionUnavailable();
        }
    }
    NotificationFolderIndex index() {
        return presentation == null ? NotificationFolderIndex.EMPTY : presentation.index();
    }
    void endCollectionSession() {
        if (presentation != null) presentation.endSession();
    }
    boolean collectionSwitching() { return collectionPage != null && collectionPage.switching(); }
    boolean folderGestureActive() { return presentation != null && presentation.folderGestureActive(); }
    String selectedFolder() { return collectionPage == null ? null : collectionPage.selected(); }
    boolean showRail() { return collectionPage != null && collectionPage.showRail(); }
    void collectionUnavailable() {
        if (presentation != null) presentation.unavailable();
    }
    boolean groupNavigationSupported() {
        return collectionPage != null && collectionPage.canNavigateGroups() && presentation != null
                && presentation.notificationStack() != null;
    }
    void openCollectionGroup(NotificationCloudGrouping.Identity identity) {
        closeCard(() -> {
            if (enabled() && unlocked() && rules.groupApps() && groupNavigationSupported())
                collectionPage.requestGroup(presentation.notificationStack(), identity);
        });
    }
    java.util.Set<String> displayedCollectionKeys() { return collectionPage.displayedKeys(); }
    boolean collectionSupported() { return collectionPage != null; }
    boolean collectionPageShowing() { return collectionPage != null && collectionPage.projected(); }
    boolean collectionContains(StatusBarNotification notification) {
        return collectionPage != null && collectionPage.contains(notification);
    }
    void collectionChanged() { if (presentation != null) presentation.invalidate(); }
    void collectionRendered() { if (collectionPage != null) collectionPage.rendered(); }
    java.util.List<String> collectedKeys() {
        if (presentation == null) return java.util.List.of();
        return presentation.collectedKeys();
    }
    void returnOriginal(String key) { store.returnOriginal(key); if (presentation != null) presentation.refresh(); changed(); }
}
