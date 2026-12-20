package dev.lsposed.fluidcloud;

import android.graphics.drawable.Icon;
import android.os.Looper;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Read the stock, filtered lockscreen rows. Never move a view to another parent. */
final class LockCapsuleSources {
    private final HookEntry module;
    private final ClassLoader loader;
    private Rows rows;
    private Music music;
    private volatile WeakReference<Object> player = new WeakReference<>(null);
    private WeakReference<Object> manager = new WeakReference<>(null);
    private long revision;

    LockCapsuleSources(HookEntry module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
    }

    void install(Runnable rowsChanged, Runnable changed) {
        try {
            Rows binding = new Rows(loader);
            module.hook(binding.update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (module.lockOptions.enabled() && Looper.myLooper() == Looper.getMainLooper()) {
                    manager = new WeakReference<>(chain.getThisObject());
                    revision++;
                    rowsChanged.run();
                }
                return result;
            });
            rows = binding;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            module.info("Native keyguard mini card unavailable");
        }
        try {
            music = new Music(loader);
            if (music.selection.legacyUpdate != null) {
                module.hook(music.selection.legacyUpdate).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    if (module.lockOptions.enabled()) {
                        player = new WeakReference<>(chain.getThisObject());
                        changed.run();
                    }
                    return result;
                });
            }
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            module.info("Native keyguard media data unavailable");
        }
    }

    void media(Object owner, String action) {
        if (MediaShadeCard.SEND.equals(action)) player = new WeakReference<>(owner);
        else if ("cancelLiveAlert".equals(action)) player.clear();
    }
    void reset() { player.clear(); manager.clear(); }
    private int currentUser() {
        return module.notificationCloud == null ? -1 : module.notificationCloud.lockedUser();
    }

    LockCapsuleContent current(boolean ambient, NativeCapsuleSelection.Pill pill) {
        var notifications = module.notificationCloud;
        int user = currentUser();
        if (user < 0) return null;
        String selected = pill == null ? notifications.displayedKey() : pill.key();
        LockCapsuleContent converted = notifications.lockedCapsule(selected);
        if (matches(selected,converted)) return converted.original(pill);
        Object owner = manager.get();
        var row = rows == null || owner == null ? null : rows.current(owner,user,revision,notifications,selected,pill,false);
        if (matches(selected,row)) return row;
        Object sender = player.get();
        var media = sender != null && music != null ? music.current(sender, user, ambient) : null;
        if (pill != null) {
            // A media row has a separate key from its player. Never use the mere
            // existence of a player to authorize pixels from some other service.
            if (media == null) return null;
            var tasks = module.capsuleTasks(pill.view());
            var task = tasks == null ? null : tasks.current(pill);
            boolean service = task != null && MediaShadeCard.mediaService(task.service());
            var slot = module.mediaWaves == null ? null
                    : module.mediaWaves.lockSlot(pill.view(),media.mediaPlayer(),
                            service && music.selection.singlePlayer(sender));
            if (slot != null) return media.original(pill,slot);
            return service ? media.mediaFallback(pill) : null;
        }
        return choose(selected, converted, row, media, notifications.prefersNativeCapsule());
    }

    private boolean authorized(NativeCapsuleTasks.Task task, int user, boolean ambient) {
        if (user < 0 || user != currentUser()) return false;
        var notifications = module.notificationCloud;
        if (notifications.store.get(task.key()) != null)
            return matches(task.key(),notifications.lockedCapsule(task.key()));
        if (MediaShadeCard.mediaService(task.service())) {
            Object sender = player.get();
            return sender != null && music != null && music.current(sender,user,ambient) != null;
        }
        Object owner = manager.get();
        return rows != null && owner != null && matches(task.key(),
                rows.current(owner,user,revision,notifications,task.key(),null,true));
    }

    boolean showIndicators(LockCapsuleContent content, boolean ambient) {
        if (!content.nativePill() || module.config.hideCapsuleArrows()) return false;
        try {
            int user = currentUser();
            var tasks = module.capsuleTasks(content.pill().view());
            return tasks != null && tasks.hasAlternative(content.pill(),task -> authorized(task,user,ambient));
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    boolean slide(NativeCapsuleSelection.Pill pill, int gesture) {
        int user = currentUser();
        if (user < 0 || pill == null || !pill.current()) return false;
        var tasks = module.capsuleTasks(pill.view());
        if (tasks == null) return false;
        var target = tasks.slide(pill,gesture,task -> authorized(task,user,false));
        if (target == null) return false;
        module.notificationCloud.selectedOnLock(target.key());
        return true;
    }

    private static boolean matches(String selected, LockCapsuleContent content) {
        if (selected == null || content == null) return false;
        int prefix = content.key().indexOf(':') + 1;
        return prefix > 0 && content.key().length() == selected.length() + prefix
                && content.key().startsWith(selected,prefix);
    }

    static LockCapsuleContent choose(String selected, LockCapsuleContent converted, LockCapsuleContent row,
                                     LockCapsuleContent media, boolean nativeFirst) {
        if (matches(selected,converted)) return converted;
        if (matches(selected,row)) return row;
        // Media player IDs and plugin row keys are separate namespaces. An unselected
        // background task must not replace the active player with its hidden view.
        if (selected != null && media != null) return media;
        if (converted != null && !nativeFirst) return converted;
        if (row != null) return row;
        return media != null ? media : converted;
    }

    private static final class Rows {
        final Method update, visible, mini, key, user, service;
        Rows(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> owner = Reflect.type(loader,
                    "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRowControllerManager");
            Class<?> entry = Reflect.type(loader, "com.android.systemui.plugins.custom.CustomRowEntry");
            update = Reflect.method(owner, "setCustomContainerControllerList", void.class, List.class, boolean.class);
            visible = Reflect.method(owner, "getFullyVisibleCustomRowKeys", List.class);
            Method fallback;
            try { fallback = Reflect.method(entry, "getMiniCardView", View.class); }
            catch (NoSuchMethodException missing) { fallback = null; }
            mini = fallback;
            key = Reflect.method(entry, "getKey", String.class);
            service = Reflect.method(entry, "getServiceId", String.class);
            user = Reflect.method(entry, "getUserId", int.class);
        }

        LockCapsuleContent current(Object owner, int currentUser, long revision, NotificationCloudFeature notifications,
                                   String selected, NativeCapsuleSelection.Pill pill, boolean authorizeOnly) {
            LockCapsuleContent fallback = null;
            for (Object entry : (List<?>) Reflect.call(visible, owner)) {
                if (entry == null || !Integer.valueOf(currentUser).equals(Reflect.call(user, entry))) continue;
                String id = (String) Reflect.call(key, entry);
                String type = (String) Reflect.call(service, entry);
                if (id == null || id.isEmpty() || type == null || type.isEmpty()) continue;
                // Converted notifications have an independent per-entry privacy check.
                if (MediaShadeCard.mediaService(type) || notifications.store.get(id) != null
                        || type.startsWith("laid_") && !notifications.allowedNativeNotification(id)) continue;
                if (id.equals(selected) && (authorizeOnly || pill != null))
                    return new LockCapsuleContent("row:" + id, "", null, -1, revision, null, false).original(pill);
                if (authorizeOnly || pill != null) continue;
                if (mini == null) continue;
                View view = (View) Reflect.call(mini, entry);
                if (view == null || view.getVisibility() != View.VISIBLE) continue;
                var candidate = new LockCapsuleContent("row:" + id, "", null, -1, revision, view, false);
                if (id.equals(selected)) return candidate;
                if (fallback == null) fallback = candidate;
            }
            return fallback;
        }
    }

    private static final class Music {
        final MediaWaveSource selection;
        private final Field model, status, locked, visible, occluded, hidden, folded, panoramic, screen, statusShown, disabled;
        private final Method title, cover, icon, state, user;
        Music(ClassLoader loader) throws ReflectiveOperationException {
            selection = new MediaWaveSource(name -> Reflect.type(loader,name));
            boolean legacy = selection.legacyUpdate != null;
            Class<?> data = legacy ? selection.legacyUpdate.getDeclaringClass()
                    : Reflect.type(loader, "com.oplus.systemui.media.livealert.MediaLiveAlertData");
            Class<?> item = selection.data;
            model = legacy ? null : Reflect.field(Reflect.type(loader,
                    "com.oplus.systemui.media.seedling.livealert.MediaLiveAlertController"), "mediaLiveAlertData", data);
            statusShown = legacy ? null : Reflect.field(model.getDeclaringClass(),"showOnStatusBar",boolean.class);
            disabled = legacy ? Reflect.field(data,"disableSeedlingFlags",int.class) : null;
            status = Reflect.field(data, "isMediaSeedlingShowOnStatusBar", boolean.class);
            visible = Reflect.field(data, "isUmsSeedlingShowOnLockScreen", boolean.class);
            locked = Reflect.field(data, "isShowKeyguard", boolean.class);
            occluded = Reflect.field(data, "isOccluded", boolean.class);
            hidden = legacy ? null : Reflect.field(data, "shouldNotificationSeedlingCardHidden", boolean.class);
            folded = Reflect.field(data, "isFold", boolean.class);
            panoramic = Reflect.field(data, "isPanoramicAod", boolean.class);
            screen = Reflect.field(data, "isScreenOn", boolean.class);
            title = Reflect.method(item, "getSong", CharSequence.class);
            cover = Reflect.method(item, "getArtworkIcon", Icon.class);
            icon = legacy ? null : Reflect.method(item, "getAppIcon", Icon.class);
            user = Reflect.method(item, "getUserId", int.class);
            state = Reflect.method(item, "getState", int.class);
        }

        LockCapsuleContent current(Object owner, int currentUser, boolean ambient) {
            if (statusShown != null && !(boolean) Reflect.get(statusShown, owner)) return null;
            if (disabled != null && ((int)Reflect.get(disabled,owner) & 3) != 0) return null;
            Object data = model == null ? owner : Reflect.get(model, owner);
            if (data == null || !(boolean) Reflect.get(status, data) || !(boolean) Reflect.get(visible, data)
                    || !(boolean) Reflect.get(locked, data) || (boolean) Reflect.get(occluded, data)
                    || hidden != null && (boolean) Reflect.get(hidden, data) || (boolean) Reflect.get(folded, data)
                    || !(boolean) Reflect.get(ambient ? panoramic : screen, data)) return null;
            Object item = selection.selected(owner);
            if (item == null || !Integer.valueOf(currentUser).equals(Reflect.call(user, item))) return null;
            CharSequence song = (CharSequence) Reflect.call(title, item);
            String id = selection.playerId(item);
            if (id == null || song == null || song.length() == 0) return null;
            Icon artwork = (Icon) Reflect.call(cover, item);
            return new LockCapsuleContent("music:" + id, song.toString(),
                    artwork == null && icon != null ? (Icon) Reflect.call(icon, item) : artwork,
                    -1, (int) Reflect.call(state, item), null, true);
        }
    }
}
