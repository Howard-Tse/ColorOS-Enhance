package dev.lsposed.fluidcloud;

import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.view.View;
import dev.howard.colorosenhance.notifications.NotificationCloudRules;
import dev.howard.colorosenhance.notifications.NotificationCloudStore;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Feed ordinary notifications into the OEM notification renderer, rather than cloning its window. */
final class NativeNotificationCloud implements NotificationCloudRenderer {
    final ClassLoader loader;
    private final Context host;
    private final NotificationCloudFeature feature;
    private final boolean flattened, originalLayout;
    private final CommonViews commonViews;
    private final Object parser, entry, listener;
    private final Object shadeEntry, shadeListener;
    private final Constructor<?> modelConstructor;
    private final Method parse, changed, prepare, updateViews, wrappers, releaseModel;
    private final Field source, ui, wrapperSize, wrapperView;
    private final Method rebindWrapper;
    private final Field placementMetadata;
    private final Map<String, Object> models = new LinkedHashMap<>();
    private final Map<String, Object> shadeModels = new LinkedHashMap<>();
    private List<String> statusKeys = List.of();
    private final Map<String, NotificationCloudGrouping.RenderVersion> versions = new LinkedHashMap<>();
    private final Map<String, String> captions = new LinkedHashMap<>();
    private final NotificationCapsuleFallback fallback;
    private final java.util.Set<String> waitingForTouch = new java.util.HashSet<>();
    private final Map<String, List<NotificationCloudStore.Entry<StatusBarNotification>>> coverage = new LinkedHashMap<>();
    private final Map<String, String> representatives = new LinkedHashMap<>();
    private final NativeNotificationControls controls;
    private final NativeNotificationReminders reminders;
    private final Runnable readinessCheck = this::pollReadiness;
    private int readinessChecksLeft;
    private boolean readinessQueued;
    private final NativeNotificationCapsule capsule;
    private final NativeShadeNotificationDismissal shadeDismissal;
    private final NativeNotificationShadePaging paging;
    private record Appearance(NotificationCloudRules.Style style, NotificationCloudRules.CapsuleText text,
            NotificationCloudRules.CapsuleIcon icon, Map<String, NotificationCloudRules.CapsuleAppearance> appCapsule,
            int limit, boolean marquee,
            boolean floating, Map<String, NotificationCloudRules.Floating> appFloating,
            Map<String, NotificationCloudRules.CloneRule> clones) { }
    private Appearance appearance;
    private boolean shadeShown, grouped, lockedPlacement;
    private boolean projectedUnlocked;
    private long projectedHistory;
    private List<NotificationCloudStore.Entry<StatusBarNotification>> projected;

    NativeNotificationCloud(NotificationCloudFeature feature, View root, Context host) throws ReflectiveOperationException {
        this.feature = feature; this.host = host; loader = root.getClass().getClassLoader();
        fallback = new NotificationCapsuleFallback(feature.main, key -> {
            // A real removal without a repost. Re-read the live members once.
            versions.remove(key);
            projected = null;
            feature.changed();
        });
        Class<?> container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        originalLayout = ColorOs16Plugin.originalCapsule(container);
        Class<?> entryType = originalLayout ? ColorOs16Plugin.originalEntry(loader)
                : Reflect.type(loader, "com.oplus.systemui.plugins.livealert.lib.EntryType");
        entry = enumValue(entryType, "ENTRY_STATUS_BAR");
        flattened = CapsulePluginContract.flattened(container);
        String r8 = CapsulePluginContract.FLATTENED;
        Class<?> data = Reflect.type(loader, originalLayout ? "l6.e" : flattened ? r8 + "yi0" : "com.oplus.systemui.plugins.shared.api.d");
        Class<?> model = Reflect.type(loader, originalLayout ? "t3.d" : flattened ? r8 + "ix0" : "com.oplus.systemui.livealert.notification.origin.d");
        // The notification and classic sources have their own lifecycles. Only publish
        // the common template model built by the default view builder.
        if (originalLayout && !Reflect.type(loader, "p4.o").isAssignableFrom(model))
            throw new NoSuchMethodException("Native common notification model");
        commonViews = originalLayout ? CommonViews.resolve(model, Reflect.type(loader, "t3.g"),
                Reflect.type(loader, "p4.q"), Reflect.type(loader, "p4.r")) : null;
        modelConstructor = model.getDeclaredConstructor(StatusBarNotification.class, data, entryType);
        Class<?> parserType = Reflect.type(loader, originalLayout ? "p6.q" : flattened ? r8 + "yw0" : "com.oplus.systemui.plugins.shared.data.parse.r");
        parser = parserType.getDeclaredConstructor(Context.class, Context.class).newInstance(root.getContext(), host);
        parse = Reflect.signature(parserType, data, StatusBarNotification.class);
        source = Reflect.field(model, "a", StatusBarNotification.class); ui = Reflect.field(model, "b", data);
        placementMetadata = Reflect.field(model, "d", org.json.JSONObject.class);
        prepare = Reflect.method(model, "A", void.class); updateViews = Reflect.method(model, "B", void.class);
        wrappers = flattened ? Reflect.signature(model, List.class) : Reflect.method(model, "j", List.class);
        releaseModel = Reflect.method(model, originalLayout ? "y" : flattened ? "v" : "x", void.class);
        Field size = null, view = null;
        Method rebind = null;
        try {
            Class<?> wrapper = Reflect.type(loader, originalLayout ? "t3.g" : flattened ? r8 + "by0" : "com.oplus.systemui.livealert.notification.origin.e");
            size = Reflect.field(wrapper, originalLayout ? "c" : "d",
                    Reflect.type(loader, originalLayout ? "p4.r" : "com.oplus.systemui.plugins.livealert.lib.ViewSize"));
            view = Reflect.field(wrapper, originalLayout ? "b" : "c", Object.class);
            Class<?> template = originalLayout ? Reflect.type(loader, "h7.x") : view.getType();
            if (view.getType().isAssignableFrom(template))
                rebind = Reflect.method(template, flattened ? "r" : "o", void.class, data);
        } catch (ReflectiveOperationException unavailable) { /* The stock whole-model refresh remains available. */ }
        wrapperSize = size;
        wrapperView = view;
        rebindWrapper = rebind;
        var binding = NotificationPluginRepository.resolve(loader, entryType);
        Object repository = Reflect.get(binding.singleton(), null);
        if (repository == null) throw new NoSuchFieldException("Native notification repository not initialized");
        listener = binding.listener().newInstance(repository, entry);
        changed = binding.publish();
        // Validate interaction before installing any optional hooks on the original layout.
        NativeNotificationControls originalControls = originalLayout
                ? new NativeNotificationControls(feature, this, root, binding) : null;
        Object shade = null, shadeUpdates = null;
        try {
            shade = enumValue(entryType, "ENTRY_NOTIFICATION");
            shadeUpdates = binding.listener().newInstance(repository, shade);
            installShadeLaunchObserver(feature, loader, flattened, originalLayout, entryType);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Notification-center native card entry unavailable", unavailable);
        }
        shadeEntry = shade;
        shadeListener = shadeUpdates;
        NativeShadeNotificationDismissal shadeSwipe = null;
        if (shadeListener != null) try {
            shadeSwipe = new NativeShadeNotificationDismissal(feature, loader, host.getClassLoader(), binding.wrapped());
            feature.module.info("Native notification-center swipe dismissal installed");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Native notification-center swipe dismissal unavailable", unavailable);
        }
        shadeDismissal = shadeSwipe;
        NativeNotificationCapsule capsuleOptions = null;
        try { capsuleOptions = new NativeNotificationCapsule(feature, loader, root.getContext()); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Converted capsule caption and width unavailable", unavailable);
        }
        capsule = capsuleOptions;
        // The two ColorOS 16 layouts use their own scheduler, installed with their controls.
        if (!originalLayout) try { NativeNotificationBuilds.install(feature, loader, binding, entryType); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Extended notification build queue unavailable; unprepared originals retained", unavailable);
        }
        NativeNotificationControls optional;
        try { optional = originalLayout ? originalControls : new NativeNotificationControls(feature, this, root, binding); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            optional = null; feature.failure("Notification capsule controls unavailable; original notifications retained", failure);
        }
        controls = optional;
        NativeNotificationReminders nativeReminders = null;
        if (controls != null) try {
            nativeReminders = new NativeNotificationReminders(model, placementMetadata);
            nativeReminders.installDuration(feature, loader, binding.wrapped());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure(nativeReminders == null ? "Native notification auto-expansion unavailable"
                    : "Native notification auto-expansion uses the system duration", unavailable);
        }
        reminders = nativeReminders;
        NativeNotificationShadePaging pager = null;
        if (shadeListener != null && !originalLayout) try {
            pager = new NativeNotificationShadePaging(feature, this, host, root.getContext(), loader);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            feature.failure("Stock media group pager unavailable", failure);
        }
        paging = pager;
    }
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValue(Class<?> type, String name) { return Enum.valueOf((Class) type, name); }

    @Override public ClassLoader loader() { return loader; }

    @Override public void update(List<NotificationCloudStore.Entry<StatusBarNotification>> notifications, NotificationCloudRules rules,
            Set<String> autoExpand) {
        Appearance rendering = new Appearance(rules.style(), rules.capsuleText(), rules.capsuleIcon(), rules.appCapsule(),
                feature.capsuleMaxDp(), feature.capsuleMarquee(), rules.floating(), rules.appFloating(), rules.clones());
        boolean changedAppearance = !rendering.equals(appearance);
        boolean expandedPager = paging != null && paging.supportsExpanded();
        boolean lockCards = !feature.unlocked() && rules.retainOnLock() && rules.lockCards();
        boolean placementChanged = lockCards != lockedPlacement;
        boolean showShade = (feature.unlocked() ? rules.shadeCards() : lockCards) && shadeListener != null && !notifications.isEmpty();
        long historyVersion = feature.history.generation();
        if (!placementChanged && autoExpand.isEmpty() && !changedAppearance && showShade == shadeShown && grouped == rules.groupApps()
                && projectedHistory == historyVersion && projectedUnlocked == feature.unlocked()
                && notifications.equals(projected)
                && statusKeys.equals(models.keySet().stream().filter(key -> !feature.autoHide.hidden(key)).toList())) return;
        boolean enteringLockWithCards = placementChanged && lockCards && showShade && projectedUnlocked
                && projected != null && !changedAppearance;
        projected = null;
        boolean complete = true;
        boolean reminderChanged = false;
        boolean lockRebound = false;
        String incomingRow = null;
        long incomingTime = Long.MIN_VALUE;
        List<Object> next = new ArrayList<>();
        List<Object> shadeNext = new ArrayList<>();
        Map<String, NotificationCloudGrouping.RenderVersion> nextVersions = new LinkedHashMap<>();
        List<Object> removed = new ArrayList<>(models.values());
        List<Object> removedFromShade = new ArrayList<>(shadeModels.values());
        List<String> previousShade = List.copyOf(shadeModels.keySet());
        coverage.clear(); representatives.clear();
        for (var group : NotificationCloudGrouping.groups(notifications, rules.groupApps())) {
            var item = group.get(0);
            var version = NotificationCloudGrouping.renderVersion(group);
            try {
                Object model = models.get(item.key());
                Object panelModel = shadeModels.get(item.key());
                var expanded = expandedPager ? feature.expandPage(group) : null;
                // Keep the native views when only the permitted list host changes. A paged
                // or historical template has its own source and must be rendered afresh.
                boolean reuse = enteringLockWithCards && model != null && panelModel != null
                        && !waitingForTouch.contains(item.key()) && feature.shadePages.current(item.key()) == null
                        && source.get(model) instanceof StatusBarNotification existing && existing == source.get(panelModel)
                        && NotificationLockscreenCards.canReusePreview(versions.get(item.key()), version,
                                existing.getNotification(), rules.floating(item.app(), feature.cloneSerial(item.value())));
                boolean rebindPlacement = placementChanged && !reuse;
                boolean rerender = rebindPlacement || changedAppearance || waitingForTouch.contains(item.key())
                        || !version.equals(versions.get(item.key()))
                        || expandedPager && group.size() > 1 && projectedUnlocked != feature.unlocked();
                if (!lockCards && !placementChanged && rerender && model != null && controls != null && controls.holds(item.key())) {
                    waitingForTouch.add(item.key());
                    rerender = false;
                    version = versions.get(item.key());
                } else waitingForTouch.remove(item.key());
                var newest = NotificationCloudGrouping.latest(group);
                if (rerender && model != null && NotificationCloudGrouping.newerContent(versions.get(item.key()), version)
                        && !placementChanged && !changedAppearance && feature.unlocked()
                        && !newest.value().isOngoing() && !autoExpand.contains(newest.key())
                        && capsule != null && capsule.deferUpdate(item.key())) {
                    complete = false;
                    rerender = false;
                    version = versions.get(item.key());
                }
                var page = feature.shadePage(group, showShade, lockCards);
                boolean panelChanged = showShade && (panelModel == null || changedAppearance || rebindPlacement
                        || (page == null ? rerender || feature.shadePages.current(item.key()) != null
                                : !page.sameContent(feature.shadePages.current(item.key()))));
                StatusBarNotification render = null;
                Object template = null;
                if (model == null || rerender || panelChanged && page == null) {
                    // ColorOS measures the native template before the pager can draw.
                    // A summary count appended to the title can add a line that the
                    // opening page never displays. Keep the capsule on the newest live
                    // member even when the open pager is on another page or history.
                    render = feature.renderNotification(group, expanded == null ? null : expanded.firstPage());
                    StatusBarNotification latest = newest.value();
                    var look = feature.capsuleAppearance(latest, rules);
                    String label = capsule == null ? "" : capsule.caption(render, host, look.text(),
                            rendering.limit(), rendering.marquee());
                    Icon icon = capsule != null && capsule.supportsIconOverride() && (model == null || rerender)
                            ? feature.capsuleIcon(latest, look.icon()) : null;
                    template = capsule == null ? Reflect.call(parse, parser, render)
                            : capsule.parse(parse, parser, render, label, icon);
                    if (template == null) {
                        complete = false;
                        for (var member : group) feature.conversionFailed(member.key(), member.revision());
                        continue;
                    }
                    if (model == null || rerender) {
                        String previous = captions.get(item.key());
                        boolean animate = capsule != null && model != null && previous != null && !label.isEmpty()
                                && !latest.isOngoing() && !placementChanged && !changedAppearance && feature.unlocked()
                                && !autoExpand.contains(latest.getKey());
                        boolean hold = fallback.hold(item.key(), versions.get(item.key()), version,
                                animate && rebindWrapper != null);
                        if (android.util.Log.isLoggable("COSCapsuleMarquee", android.util.Log.DEBUG))
                            android.util.Log.d("COSCapsuleMarquee", "bind members=" + group.size()
                                    + " source=" + group.indexOf(newest) + " changed=" + !label.equals(previous)
                                    + " hold=" + hold);
                        if (animate && !hold && !label.equals(previous))
                            capsule.contentChanged(item.key(), label);
                        boolean keepCapsule = model != null && versions.containsKey(item.key())
                                && (rendering.limit() > 0 || rendering.marquee()) && !label.isEmpty()
                                && look.icon() == NotificationCloudRules.CapsuleIcon.AUTO
                                && !placementChanged && !changedAppearance && label.equals(captions.get(item.key()))
                                && sameResourceIcon((StatusBarNotification) Reflect.get(source, model), render);
                        // Refresh the live source, actions and cards immediately.
                        // Only the already displayed small wrapper may wait.
                        model = updateModel(model, render, template, entry, hold || keepCapsule);
                        models.put(item.key(), model);
                        if (animate && !hold && latest.getPostTime() >= incomingTime
                                && NotificationCloudGrouping.newerContent(versions.get(item.key()), version)
                                && feature.incomingMessage(latest)) {
                            incomingRow = item.key();
                            incomingTime = latest.getPostTime();
                        }
                        if (!hold) {
                            captions.put(item.key(), label);
                            if (rendering.marquee() && !label.equals(previous)) feature.module.capsuleTextChanged();
                        }
                    }
                }
                if (panelChanged) try {
                    panelModel = page == null ? updateModel(panelModel, render, template, shadeEntry, false)
                            : renderShadePage(panelModel, page);
                    shadeModels.put(item.key(), panelModel);
                    lockRebound |= lockCards;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    complete = false;
                    panelModel = null;
                    feature.failure("Native shade card unavailable", failure);
                }
                feature.shadePages.bind(item.key(), panelModel == null ? null : page);
                if (reminders != null && !waitingForTouch.contains(item.key())) {
                    var latest = newest;
                    boolean request = autoExpand.contains(latest.key());
                    Object seconds = request ? feature.module.cloudValues().get("notification_popup_seconds") : null;
                    try {
                        reminderChanged |= reminders.update(model, latest.key(), latest.value().getPostTime(), request, seconds);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                        feature.failure("Native notification reminder unavailable", failure);
                    }
                }
                updatePlacement(model, false, lockCards);
                if (showShade && panelModel != null) updatePlacement(panelModel, true, lockCards);
                boolean missingPanel = (lockCards || originalLayout && showShade) && panelModel == null;
                if (missingPanel && originalLayout)
                    for (var member : group) feature.conversionFailed(member.key(), member.revision());
                else if (missingPanel || lockCards && placementChanged)
                    for (var member : group) feature.store.failed(member.key());
                if (!feature.autoHide.hidden(item.key())) next.add(model);
                removed.remove(model); nextVersions.put(item.key(), version);
                if (showShade && panelModel != null) { shadeNext.add(panelModel); removedFromShade.remove(panelModel); }
                coverage.put(item.key(), group); for (var member : group) representatives.put(member.key(), item.key());
                if (expandedPager) feature.expandedPages.bind(item.key(), expanded);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                complete = false;
                for (var member : group) feature.conversionFailed(member.key(), member.revision());
                feature.failure("Notification template unavailable; original retained", failure);
            }
        }
        var visibleKeys = nextVersions.keySet().stream().filter(key -> !feature.autoHide.hidden(key)).toList();
        boolean listChanged = !visibleKeys.equals(statusKeys);
        // A repost may reuse the same model key after the old preparation budget
        // was exhausted. Give the new revision its own checks, within the hold.
        boolean checkViews = listChanged || placementChanged || !nextVersions.equals(versions)
                && notifications.stream().anyMatch(item -> !item.ready());
        appearance = rendering;
        models.keySet().retainAll(nextVersions.keySet());
        captions.keySet().retainAll(nextVersions.keySet());
        fallback.retain(nextVersions.keySet());
        waitingForTouch.retainAll(nextVersions.keySet());
        shadeModels.values().removeAll(removedFromShade);
        feature.shadePages.retain(shadeModels.keySet());
        feature.expandedPages.retain(coverage.keySet());
        if (paging != null) paging.refresh();
        versions.clear(); versions.putAll(nextVersions);
        feature.lockCardsPublished(lockCards ? shadeModels.keySet() : Set.of(), lockRebound);
        if (placementChanged || listChanged || reminderChanged) Reflect.call(changed, listener, next);
        statusKeys = visibleKeys;
        if (shadeDismissal != null) shadeDismissal.publish(shadeModels, coverage);
        if (shadeListener != null && (!previousShade.equals(List.copyOf(shadeModels.keySet())) || shadeShown != showShade || placementChanged))
            Reflect.call(changed, shadeListener, shadeNext);
        lockedPlacement = lockCards;
        shadeShown = showShade;
        grouped = rules.groupApps();
        projectedUnlocked = feature.unlocked();
        projectedHistory = historyVersion;
        removed.addAll(removedFromShade);
        for (Object obsolete : removed) {
            if (reminders != null) reminders.forget(obsolete);
            try { Reflect.call(releaseModel, obsolete); }
            catch (RuntimeException unavailable) { feature.module.info("Notification template cleanup deferred to native renderer"); }
        }
        if (checkViews) {
            cancelReadiness();
            readinessChecksLeft = 24;
        }
        if (!readinessQueued) pollReadiness();
        if (incomingRow != null && autoExpand.isEmpty() && capsule != null) {
            String row = incomingRow;
            var revision = versions.get(row);
            if (revision != null) capsule.showIncoming(row, captions.get(row), () -> revision.equals(versions.get(row)));
        }
        // Keep retrying failed projections and revisions deferred during card touches.
        if (complete && waitingForTouch.isEmpty() && notifications.stream().allMatch(item -> feature.store.ready(item.key())))
            projected = notifications;
    }
    private Object updateModel(Object model, StatusBarNotification sbn, Object template, Object placement, boolean keepCapsule)
            throws ReflectiveOperationException {
        if (model == null) {
            model = modelConstructor.newInstance(sbn, template, placement);
            if (commonViews != null && !commonViews.accepts(model))
                throw new IllegalStateException("Unexpected native notification source");
            Reflect.call(prepare, model);
        } else {
            source.set(model, sbn); ui.set(model, template);
            // The source's identity and placement are unchanged. Preparing again resets
            // the native priority/timing even for text-only updates.
            List<?> existing = keepCapsule && rebindWrapper != null ? (List<?>) Reflect.call(wrappers, model) : null;
            if (existing != null && existing.stream().allMatch(wrapper -> wrapperView.getDeclaringClass().isInstance(wrapper)
                    && rebindWrapper.getDeclaringClass().isInstance(Reflect.get(wrapperView, wrapper)))) {
                for (Object wrapper : existing) {
                    if (!"VIEW_SIZE_SM".equals(Reflect.get(wrapperSize, wrapper).toString()))
                        Reflect.call(rebindWrapper, Reflect.get(wrapperView, wrapper), template);
                }
            } else Reflect.call(updateViews, model);
        }
        return model;
    }
    private Object renderShadePage(Object model, NotificationShadePages.Page page) throws ReflectiveOperationException {
        var render = feature.renderNotification(page.members(), page.historical() ? page.at(0) : page);
        Object template = Reflect.call(parse, parser, render);
        if (template == null) throw new IllegalStateException("Missing notification page template");
        return updateModel(model, render, template, shadeEntry, false);
    }
    @Override public void showShadePage(NotificationShadePages.Page page) throws ReflectiveOperationException {
        Object model = shadeModels.get(page.rowKey());
        if (model == null) throw new IllegalStateException("Missing notification row");
        renderShadePage(model, page);
    }
    @Override public boolean supportsGroupPager() { return paging != null; }
    @Override public void hideHistoricalPages() {
        feature.shadePages.clearUnlocked();
        feature.expandedPages.clear();
        if (paging != null) paging.refresh();
        projected = null;
    }
    @Override public NotificationShadePages.Page expandedPage(String key) {
        return paging == null ? null : paging.expandedPage(key);
    }
    @Override public boolean handlesExpandedSwipe(View row, int direction) {
        return paging != null && paging.handlesExpandedSwipe(row, direction);
    }
    List<?> shadeWrappers(String key) {
        Object model = shadeModels.get(key);
        return model == null ? List.of() : (List<?>) Reflect.call(wrappers, model);
    }
    List<?> expandedWrappers(String key) {
        Object model = models.get(key);
        return model == null ? List.of() : (List<?>) Reflect.call(wrappers, model);
    }
    NativeNotificationPageTemplates.Template createPage(NativeNotificationPageTemplates templates,
            Object prototype, NotificationShadePages.Page page, NativeNotificationPageTemplates.Template existing,
            boolean expanded)
            throws ReflectiveOperationException {
        if (!(expanded ? feature.canRenderExpandedPage(page) : feature.canRenderShadePage(page)))
            throw new IllegalStateException("Page outside allowed notification projection");
        var render = feature.renderNotification(page.members(), page);
        Object data = Reflect.call(parse, parser, render);
        if (data == null) throw new IllegalStateException("Missing notification page");
        if (existing != null) {
            source.set(existing.model(), render);
            ui.set(existing.model(), data);
            templates.update(existing, data);
            return existing;
        }
        Object model = modelConstructor.newInstance(render, data, expanded ? entry : shadeEntry);
        Reflect.call(prepare, model);
        if (!expanded) updatePlacement(model, true, page.locked());
        return templates.inflate(prototype, model, data);
    }
    private static boolean sameResourceIcon(StatusBarNotification old, StatusBarNotification next) {
        Icon oldLarge = old.getNotification().getLargeIcon(), newLarge = next.getNotification().getLargeIcon();
        if (oldLarge != newLarge && !sameResource(oldLarge, newLarge)) return false;
        Icon before = old.getNotification().getSmallIcon(), after = next.getNotification().getSmallIcon();
        var oldExtras = old.getNotification().extras;
        var newExtras = next.getNotification().extras;
        Icon oldOverride = oldExtras == null ? null : oldExtras.getParcelable(NotificationCloneBadge.CAPSULE_ICON, Icon.class);
        Icon newOverride = newExtras == null ? null : newExtras.getParcelable(NotificationCloneBadge.CAPSULE_ICON, Icon.class);
        if (oldOverride != newOverride && !sameResource(oldOverride, newOverride)) return false;
        return sameResource(before, after);
    }

    private static boolean sameResource(Icon before, Icon after) {
        return before != null && after != null && before.getType() == Icon.TYPE_RESOURCE
                && after.getType() == Icon.TYPE_RESOURCE && before.getResId() == after.getResId()
                && java.util.Objects.equals(before.getResPackage(), after.getResPackage());
    }
    private void updatePlacement(Object model, boolean shade, boolean lockCards) throws IllegalAccessException {
        var current = (org.json.JSONObject) placementMetadata.get(model);
        var updated = NotificationLockscreenCards.placement(current, shade, lockCards);
        if (updated != current) placementMetadata.set(model, updated);
    }
    private static void installShadeLaunchObserver(NotificationCloudFeature feature, ClassLoader loader, boolean flattened,
                                                   boolean original, Class<?> entrance)
            throws ReflectiveOperationException {
        String r8 = CapsulePluginContract.FLATTENED;
        Class<?> callback = Reflect.type(loader, original ? "w5.l" : flattened ? r8 + "cw0" : "com.oplus.systemui.plugins.seedling.notification.l");
        Class<?> model = Reflect.type(loader, original ? "p4.o" : flattened ? r8 + "rl0" : "com.oplus.systemui.plugins.livealert.lib.m");
        Method launch = Reflect.method(callback, original ? "a" : flattened ? "g" : "f", boolean.class, model, View.class, List.class, boolean.class,
                android.app.PendingIntent.class, Bundle.class);
        Method key = Reflect.method(model, "getKey", String.class);
        Method origin = Reflect.signature(model, entrance);
        Object notification = enumValue(entrance, "ENTRY_NOTIFICATION");
        feature.module.hook(launch).setExceptionMode(io.github.libxposed.api.XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            if (feature.enabled() && feature.rules().shadeCards() && chain.getArg(4) instanceof android.app.PendingIntent target
                    && notification == Reflect.call(origin, chain.getArg(0)))
                feature.armGroupOpen((String) Reflect.call(key, chain.getArg(0)), target);
            return chain.proceed();
        });
    }
    @Override public boolean available() { return controls != null; }
    @Override public boolean hasShadeCard(String key) { return viewsReady(shadeModels.get(key), true); }
    boolean owns(String key, Object candidate) {
        return candidate != null && (models.get(key) == candidate || shadeModels.get(key) == candidate);
    }
    @Override public int capsuleWidthLimit(View view) { return capsule == null ? Integer.MAX_VALUE : capsule.widthLimit(view); }
    @Override public boolean isConvertedCapsule(View view) { return capsule != null && capsule.isConverted(view); }
    @Override public Function<View, String> returningCaption(String key, long revision) {
        var version = versions.get(key);
        String caption = captions.get(key);
        if (capsule == null || version == null || version.latest() != revision || caption == null) return null;
        return view -> {
            var current = versions.get(key);
            return (current == null || current.equals(version)) && key.equals(capsule.displayedKey(view))
                    ? caption : null;
        };
    }
    @Override public String ongoingCapsuleKey(View view) {
        String key = capsule == null ? null : capsule.convertedKey(view);
        return key == null ? null : NotificationCloudGrouping.ongoingSourceKey(coverage.get(key));
    }
    @Override public void closeCard(Runnable continuation) { if (controls != null) controls.closeCard(continuation); }
    Object openFromNativeCard(String rowKey, android.app.PendingIntent target,
            io.github.libxposed.api.XposedInterface.Chain chain) throws Throwable {
        Object model = models.get(rowKey);
        if (model == null) return null;
        var displayed = (StatusBarNotification) Reflect.get(source, model);
        if (target.equals(displayed.getNotification().contentIntent)) return chain.proceed();
        // ColorOS starts the card-to-app scene using the original row and its
        // service ID. Substitute only the click target for the synchronous dispatch.
        var clickSource = displayed.clone();
        clickSource.getNotification().contentIntent = target;
        source.set(model, clickSource);
        try { return chain.proceed(); }
        finally { source.set(model, displayed); }
    }
    @Override public boolean open(String key) { return open(key, null); }
    @Override public boolean open(String key, View anchor) {
        Object model = models.get(representatives.getOrDefault(key, key)); if (model == null) return openWithActivityStarter(feature, host, key);
        try {
            List<?> views = (List<?>) Reflect.call(wrappers, model);
            for (String preferred : List.of("VIEW_SIZE_LG", "VIEW_SIZE_SM")) for (Object view : views) {
                Object size = Reflect.call(Reflect.method(view.getClass(), originalLayout ? "l" : "d",
                        Reflect.type(loader, originalLayout ? "p4.r" : "com.oplus.systemui.plugins.livealert.lib.ViewSize")), view);
                if (!size.toString().equals(preferred)) continue;
                String r8 = CapsulePluginContract.FLATTENED;
                Class<?> action = Reflect.type(loader, originalLayout ? "p4.j" : flattened ? r8 + "nc0" : "com.oplus.systemui.plugins.livealert.lib.i");
                Object callback = Reflect.get(Reflect.field(view.getClass(), originalLayout ? "d" : "e", action), view);
                if (callback == null) continue;
                Object nativeView = anchor == null
                        ? Reflect.call(Reflect.method(view.getClass(), originalLayout ? "n" : "f", View.class, boolean.class), view, true) : anchor;
                var original = feature.store.get(key); if (original == null || original.value().getNotification().contentIntent == null) return false;
                Class<?> base = Reflect.type(loader, originalLayout ? "p4.o" : flattened ? r8 + "rl0" : "com.oplus.systemui.plugins.livealert.lib.m");
                Method launch = Reflect.signature(callback.getClass(), boolean.class, base, View.class, List.class, boolean.class, android.app.PendingIntent.class, Bundle.class);
                // OEM callback's Bundle is a distinct launch command, not ActivityOptions.
                // A non-null options bundle masks the PendingIntent and opens nothing.
                if (Boolean.TRUE.equals(Reflect.call(launch, callback, model, nativeView, new ArrayList<>(), true, original.value().getNotification().contentIntent, null))) return true;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            feature.failure("Notification destination unavailable; original retained", failure);
        }
        return openWithActivityStarter(feature, host, key);
    }
    static boolean openWithActivityStarter(NotificationCloudFeature feature, Context host, String key) {
        var item = feature.store.get(key);
        if (item == null || !feature.unlocked()) return false;
        android.app.PendingIntent target = item.value().getNotification().contentIntent;
        if (target == null) return false;
        try {
            // Menus outlive the card view's click callback. Use the same authenticated
            // SystemUI launcher as QS instead of sending an activity behind the panel.
            Class<?> dependency = Class.forName("com.android.systemui.Dependency", false, host.getClassLoader());
            Object owner = Reflect.get(Reflect.field(dependency, "sDependency", dependency), null);
            Class<?> starterType = Class.forName("com.android.systemui.plugins.ActivityStarter", false, host.getClassLoader());
            Object starter = Reflect.call(Reflect.method(dependency, "getDependencyInner", Object.class, Object.class), owner, starterType);
            Reflect.call(Reflect.method(starter.getClass(), "startPendingIntentDismissingKeyguard", void.class, android.app.PendingIntent.class), starter, target);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("SystemUI notification launcher unavailable; original retained", unavailable);
            return false;
        }
    }
    // t3.d counts wrappers, including optional immersive content. Two wrappers alone
    // do not establish that both the capsule and its expanded card can be drawn.
    record CommonViews(Method sourceType, Object common, Method complete, Method size,
                       Method view, Object small, Object large) {
        static CommonViews resolve(Class<?> model, Class<?> wrapper, Class<?> source, Class<?> sizes)
                throws ReflectiveOperationException {
            return new CommonViews(Reflect.method(model, "getSourceType", source),
                    ColorOs16Plugin.state(source, "SOURCE_COMMON"), Reflect.method(model, "m", boolean.class),
                    Reflect.method(wrapper, "l", sizes), Reflect.method(wrapper, "n", View.class, boolean.class),
                    ColorOs16Plugin.state(sizes, "VIEW_SIZE_SM"), ColorOs16Plugin.state(sizes, "VIEW_SIZE_LG"));
        }
        boolean accepts(Object model) { return Reflect.call(sourceType, model) == common; }
        boolean ready(Object model, List<?> views) {
            if (views.size() < 2 || !Boolean.TRUE.equals(Reflect.call(complete, model))) return false;
            boolean capsule = false, card = false;
            for (Object wrapper : views) {
                if (!size.getDeclaringClass().isInstance(wrapper)) continue;
                Object kind = Reflect.call(size, wrapper);
                if (kind == small) capsule |= Reflect.call(view, wrapper, true) != null;
                if (kind == large) card |= Reflect.call(view, wrapper, true) != null;
            }
            return capsule && card;
        }
    }
    private boolean viewsReady(Object model, boolean panel) {
        if (model == null) return false;
        List<?> views = (List<?>) Reflect.call(wrappers, model);
        return commonViews != null ? commonViews.ready(model, views) : views.size() >= (panel ? 1 : 2);
    }
    private void pollReadiness() {
        readinessQueued = false;
        if (controls == null) return;
        boolean waiting = false, changed = false;
        for (var item : models.entrySet()) {
            var members = coverage.get(item.getKey());
            if (members == null || members.stream().allMatch(member -> feature.store.ready(member.key()))) continue;
            try {
                boolean hidden = feature.autoHide.hidden(item.getKey());
                boolean needPanel = lockedPlacement || (originalLayout || hidden) && shadeShown;
                if ((hidden || viewsReady(item.getValue(), false)) && (!needPanel || hasShadeCard(item.getKey()))) {
                    for (var member : members) changed |= feature.ready(member.key(), member.revision());
                } else waiting = true;
            } catch (RuntimeException | LinkageError unavailable) {
                // Also runs asynchronously on the SystemUI main thread, outside the hook boundary.
                feature.failure("Native notification views unavailable; original retained", unavailable);
            }
        }
        if (changed) feature.readinessChanged();
        if (waiting && readinessChecksLeft > 0) {
            readinessChecksLeft--;
            readinessQueued = feature.main.postDelayed(readinessCheck, 50);
        }
    }
    private void cancelReadiness() {
        if (readinessQueued) feature.main.removeCallbacks(readinessCheck);
        readinessQueued = false;
        readinessChecksLeft = 0;
    }
    @Override public void close() {
        fallback.retain(Set.of());
        if (paging != null) paging.close();
        cancelReadiness();
        projected = null;
        if (shadeDismissal != null) shadeDismissal.close();
        Reflect.call(changed, listener, List.of());
        if (shadeListener != null) Reflect.call(changed, shadeListener, List.of());
        models.clear(); shadeModels.clear(); versions.clear(); captions.clear(); waitingForTouch.clear();
        coverage.clear(); representatives.clear();
        if (controls != null) controls.close();
        if (reminders != null) reminders.close();
        if (capsule != null) capsule.close();
    }
}
