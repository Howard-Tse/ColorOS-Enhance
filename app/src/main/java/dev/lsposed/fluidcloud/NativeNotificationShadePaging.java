package dev.lsposed.fluidcloud;

import android.content.Context;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import dalvik.system.PathClassLoader;
import dev.howard.colorosenhance.BuildConfig;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Uses the installed plugin's media layout, gesture arbitration, snap physics and moving dots. */
final class NativeNotificationShadePaging {
    private static final String PLUGIN = "com.oplus.systemui.plugins";
    private final NotificationCloudFeature feature;
    private final NativeNotificationCloud cloud;
    private final NativeNotificationPageTemplates templates;
    private final Context plugin;
    private final int layout, pagerId, dotsId, gap;
    private final Method entry, key, content, rowTranslation, swipeHelper;
    private final Method rowLongClick;
    private final Field manager, disallow, translatedViews;
    private final Method setAdapter, limit, transformer, current, scrollState, jump;
    private final Method count, selected, offset, replace, location, closeAdapter;
    private final Constructor<?> adapter, spacing;
    private final boolean flattened;
    private final NotificationPagerPreview.Bounds previewBounds;
    private final NotificationStackProjection stackProjection;
    private final NativePluginRecord nativeSpacing;
    private final Field spacingGap;
    private final Map<ViewGroup, Host> hosts = new IdentityHashMap<>();
    // SystemUI can keep a measured custom row across sleep, even when the
    // unlocked pager was removed before the privacy-filtered pages arrived.
    private final java.util.Set<ViewGroup> shadeRows =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private ExpandedRow expandedRow;
    private ExpandedActions expandedActions;
    private View expandedWindow;
    private final View.OnAttachStateChangeListener windowAttachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) {
            if (view == expandedWindow) releaseExpandedWindow();
        }
    };
    private final View.OnAttachStateChangeListener pendingCardAttachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) {
            view.removeOnAttachStateChangeListener(this);
            observeExpanded((FrameLayout) view, true);
        }
        @Override public void onViewDetachedFromWindow(View view) { }
    };
    private final List<XposedInterface.HookHandle> hooks = new ArrayList<>();

    NativeNotificationShadePaging(NotificationCloudFeature feature, NativeNotificationCloud cloud, Context system,
            Context plugin, ClassLoader loader) throws ReflectiveOperationException {
        this.feature = feature;
        this.cloud = cloud;
        this.plugin = plugin;
        Resources res = plugin.getResources();
        layout = id(res, "layout", "media_multi_card_section");
        pagerId = id(res, "id", "music_viewpager");
        dotsId = id(res, "id", "page_indicator");
        gap = res.getDimensionPixelSize(id(res, "dimen", "media_card_view_pager_item_spacing"));
        Class<?> capsule = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        flattened = CapsulePluginContract.flattened(capsule);
        Class<?> pager = Reflect.type(loader, "androidx.viewpager2.widget.ViewPager2");
        Class<?> dots = Reflect.type(loader, "com.coui.appcompat.indicator.COUIPageIndicator");
        Class<?> nativeAdapter = Reflect.type(loader, "androidx.recyclerview.widget.RecyclerView$Adapter");
        setAdapter = Reflect.method(pager, "setAdapter", void.class, nativeAdapter);
        limit = Reflect.method(pager, "setOffscreenPageLimit", void.class, int.class);
        transformer = Reflect.uniqueMethod(pager, m -> m.getName().equals("setPageTransformer") && m.getParameterCount() == 1);
        if (flattened) {
            Class<?> spacingType = Reflect.type(loader, CapsulePluginContract.FLATTENED + "s90");
            if (!transformer.getParameterTypes()[0].isAssignableFrom(spacingType))
                throw new NoSuchMethodException("Native media page spacing");
            spacingGap = Reflect.field(spacingType, "c", int.class);
            nativeSpacing = NativePluginRecord.bind(spacingType, spacingGap);
            spacing = null;
        } else {
            spacing = mediaTransformer(loader, transformer.getParameterTypes()[0]);
            nativeSpacing = null;
            spacingGap = null;
        }
        current = Reflect.method(pager, "getCurrentItem", int.class);
        scrollState = Reflect.method(pager, "getScrollState", int.class);
        jump = Reflect.method(pager, flattened ? "d" : "c", void.class, int.class, boolean.class);
        count = Reflect.method(dots, "setDotsCount", void.class, int.class);
        selected = Reflect.method(dots, "setCurrentPosition", void.class, int.class);
        offset = flattened ? Reflect.method(dots, "a", void.class, int.class, float.class)
                : Reflect.method(dots, "a", void.class, float.class, int.class);
        Class<?> bridge;
        try {
            String apk = system.getPackageManager().getApplicationInfo(BuildConfig.PUBLIC_APPLICATION_ID, 0).sourceDir;
            bridge = Reflect.type(new PathClassLoader(apk, loader), "dev.lsposed.fluidcloud.pager.GroupPageAdapter");
        } catch (PackageManager.NameNotFoundException missing) { throw new ClassNotFoundException("Group page adapter", missing); }
        if (!nativeAdapter.isAssignableFrom(bridge)) throw new ClassNotFoundException("Plugin RecyclerView adapter");
        adapter = bridge.getConstructor(View.class, BiConsumer.class, Consumer.class, Runnable.class, Consumer.class);
        replace = bridge.getMethod("replace", List.class);
        location = bridge.getMethod("location");
        closeAdapter = bridge.getMethod("close");
        ClassLoader systemLoader = system.getClassLoader();
        Class<?> row = Reflect.type(systemLoader, "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow");
        previewBounds = NotificationPagerPreview.Bounds.resolve(systemLoader, row);
        stackProjection = previewBounds == null ? null : NotificationStackProjection.resolve(system);
        Class<?> model = Reflect.type(systemLoader, "com.android.systemui.plugins.custom.CustomRowEntry");
        entry = Reflect.method(row, "getEntry", model);
        key = Reflect.method(model, "getKey", String.class);
        content = Reflect.method(model, "getCustomView", View.class);
        rowTranslation = Reflect.method(row, "getTranslation", float.class);
        Method longClick = null;
        try { longClick = Reflect.method(row, "doLongClick", void.class, String.class); }
        catch (NoSuchMethodException unavailable) { /* Retain the firmware's View long-click fallback. */ }
        rowLongClick = longClick;
        manager = Reflect.field(row, "customManager", Object.class);
        translatedViews = Reflect.field(row, "mTranslateableViews", List.class);
        swipeHelper = manager.getType().getMethod("getSwipeHepler");
        disallow = Reflect.field(swipeHelper.getReturnType(), "requestDisallowInterceptTouchEvent", boolean.class);
        var rowLayout = row.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
        var intercept = row.getDeclaredMethod("requestDisallowInterceptTouchEvent", boolean.class);
        templates = new NativeNotificationPageTemplates(feature, loader, flattened);
        try {
            for (String name : List.of("childNeedsClipping", "getCustomClipPath")) {
                var clip = row.getDeclaredMethod(name, View.class);
                hooks.add(feature.module.hook(clip).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Host host = hosts.get(chain.getThisObject());
                    return host != null && host.shell == chain.getArg(0) && host.mount != null
                            ? chain.proceed(new Object[]{host.body}) : chain.proceed();
                }));
            }
            hooks.add(feature.module.hook(rowLayout).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = layoutCard(chain);
                observe((ViewGroup) chain.getThisObject());
                return result;
            }));
            try {
                var attached = row.getDeclaredMethod("onAttachedToWindow");
                hooks.add(feature.module.hook(attached).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    observe((ViewGroup) chain.getThisObject());
                    return result;
                }));
            } catch (NoSuchMethodException older) { /* Observe the first layout instead. */ }
            hooks.add(feature.module.hook(intercept).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                ViewGroup view = (ViewGroup) chain.getThisObject();
                Host host = hosts.get(view);
                if (host == null || host.shell == null) return chain.proceed();
                boolean requested = (boolean) chain.getArg(0);
                boolean block = requested && Math.abs((float) Reflect.call(rowTranslation, view)) < 1f;
                Object helper = Reflect.call(swipeHelper, Reflect.get(manager, view));
                if (helper != null) disallow.setBoolean(helper, block);
                return block == requested ? chain.proceed() : chain.proceed(new Object[]{false});
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { close(); throw failure; }
        try {
            expandedRow = ExpandedRow.resolve(loader, flattened);
            hooks.add(feature.module.hook(expandedRow.layout()).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = layoutCard(chain);
                observeExpanded((FrameLayout) chain.getThisObject(), false);
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            expandedRow = null;
            feature.failure("Expanded notification group pager unavailable", unavailable);
        }
        if (expandedRow != null) try {
            // These SDKs bind a CardView with its typed card item before the first layout.
            Class<?> owner = expandedRow.item().getDeclaringClass();
            Method bind = Reflect.signature(owner, void.class, expandedRow.item().getType());
            hooks.add(feature.module.hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                observeExpanded((FrameLayout) chain.getThisObject(), true);
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // The layout observer still handles SDKs without a unique content binder.
        }
        if (expandedRow != null) try {
            expandedActions = ExpandedActions.resolve(loader, expandedRow, flattened);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Expanded notification group native actions unavailable", unavailable);
        }
    }

    private Object layoutCard(XposedInterface.Chain chain) throws Throwable {
        Host host = hosts.get(chain.getThisObject());
        if (host == null || host.mount == null || !host.mount.bound()) return chain.proceed();
        boolean direct = host.expanded ? host.expandedGeometry.followsPage() : host.lockCommit;
        host.lockCommit = false;
        if (!direct) return chain.proceed();
        // The pager already provided the animation frames. CardView and
        // OplusCustomRow opt into a second height animator via this tag.
        Object tag = host.body.getTag();
        if (tag != null && !NativeCardHeightReflow.STOCK_HEIGHT_ANIMATION.equals(tag)) return chain.proceed();
        var marker = host.mount;
        host.body.setTag(marker);
        try { return chain.proceed(); }
        finally { if (host.body.getTag() == marker) host.body.setTag(tag); }
    }

    private interface CardEvent {
        Object create(Object item) throws ReflectiveOperationException;

        static CardEvent bind(Class<?> event, Class<?> item, boolean flat) throws ReflectiveOperationException {
            if (!flat) {
                Constructor<?> constructor = event.getConstructor(item);
                return constructor::newInstance;
            }
            Field itemField = Reflect.field(event, "V0", item);
            NativePluginRecord allocate = NativePluginRecord.bind(event, itemField);
            return row -> {
                Object action = allocate.create();
                itemField.set(action, row);
                return action;
            };
        }
    }

    private record ExpandedActions(CardEvent longPress, CardEvent click, Field item, Field owner,
                                   Method blocked, Method dispatch) {
        static ExpandedActions resolve(ClassLoader loader, ExpandedRow card, boolean flat) throws ReflectiveOperationException {
            String base = PLUGIN + ".seedling.card.ui.";
            String r8 = CapsulePluginContract.FLATTENED;
            Class<?> hold = Reflect.type(loader, flat ? r8 + "lr" : base + "model.e");
            Class<?> tap = Reflect.type(loader, flat ? r8 + "jr" : base + "model.c");
            Field owner = Reflect.field(Reflect.type(loader, base + "view.CardContainer"),
                    flat ? "c" : "b", Object.class);
            Class<?> model = card.item().getType();
            return new ExpandedActions(CardEvent.bind(hold, model, flat), CardEvent.bind(tap, model, flat),
                    card.item(), owner, card.blocked(), Reflect.method(owner.getType(), flat ? "t" : "f", void.class,
                            hold.getSuperclass()));
        }
        boolean send(View row, boolean menu) throws ReflectiveOperationException {
            if (!(row.getParent() instanceof View list) || !owner.getDeclaringClass().isInstance(list)
                    || Boolean.TRUE.equals(Reflect.call(blocked, row))) return false;
            Object viewModel = Reflect.get(owner, list), rowItem = Reflect.get(item, row);
            if (viewModel == null || rowItem == null) return false;
            if (menu) row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            Reflect.call(dispatch, viewModel, (menu ? longPress : click).create(rowItem));
            return true;
        }
    }

    private record ExpandedRow(Method layout, Method content, Method blocked, Field item, Field key) {
        static ExpandedRow resolve(ClassLoader loader, boolean flat) throws ReflectiveOperationException {
            String base = PLUGIN + ".seedling.card.ui.";
            Class<?> card = Reflect.type(loader, base + "view.CardView");
            Class<?> model = flat ? FlattenedPlugin.row(name -> Reflect.type(loader, name))
                    : Reflect.type(loader, base + "model.o");
            return new ExpandedRow(Reflect.method(card, "onLayout", void.class, boolean.class,
                    int.class, int.class, int.class, int.class),
                     Reflect.method(card, "getContentView", View.class),
                     Reflect.method(card, "getBlockViewState", boolean.class), Reflect.field(card, flat ? "i" : "h", model),
                    Reflect.field(model, "a", String.class));
        }
    }

    boolean supportsExpanded() { return expandedRow != null; }

    private void observeExpanded(FrameLayout row, boolean binding) {
        if (expandedRow == null || hosts.get(row) == null && feature.expandedPages.isEmpty()) return;
        Object item = Reflect.get(expandedRow.item(), row);
        String key = item == null ? null : (String) Reflect.get(expandedRow.key(), item);
        if (!row.isAttachedToWindow()) {
            row.removeOnAttachStateChangeListener(pendingCardAttachment);
            if (binding && key != null && feature.expandedPages.current(key) != null)
                row.addOnAttachStateChangeListener(pendingCardAttachment);
            return;
        }
        trackExpandedWindow(row);
        var page = key == null ? null : feature.expandedPages.current(key);
        bindHost(row, page, Reflect.call(expandedRow.content(), row), true, binding);
    }

    private void trackExpandedWindow(View row) {
        View root = row.getRootView();
        if (root == row || root == expandedWindow) return;
        if (expandedWindow != null) releaseExpandedWindow();
        expandedWindow = root;
        root.addOnAttachStateChangeListener(windowAttachment);
    }

    private void releaseExpandedWindow() {
        if (expandedWindow == null) return;
        expandedWindow.removeOnAttachStateChangeListener(windowAttachment);
        expandedWindow = null;
        feature.expandedPages.resetSelection();
    }

    NotificationShadePages.Page expandedPage(String key) {
        for (Host host : hosts.values()) if (host.expanded && host.active() && host.page.rowKey().equals(key))
            return feature.expandedPages.current(key);
        return null;
    }

    boolean handlesExpandedSwipe(View row, int direction) {
        Host host = hosts.get(row);
        if (host == null || !host.expanded || !host.active()) return false;
        int currentPage = (int) Reflect.call(current, host.pager);
        int next = currentPage + (host.pager.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -direction : direction);
        return (int) Reflect.call(scrollState, host.pager) != 0 || next >= 0 && next < host.keys.size();
    }

    private static int id(Resources res, String type, String name) {
        int value = res.getIdentifier(name, type, PLUGIN);
        if (value == 0) throw new Resources.NotFoundException(name);
        return value;
    }
    private Object newSpacing() throws ReflectiveOperationException {
        if (!flattened) return spacing.newInstance(gap, 1);
        Object nativeTransformer = nativeSpacing.create();
        spacingGap.setInt(nativeTransformer, gap);
        return nativeTransformer;
    }

    private static Constructor<?> mediaTransformer(ClassLoader loader, Class<?> contract) throws NoSuchMethodException {
        for (String owner : List.of("j1", "e1")) try {
            Class<?> section = Reflect.type(loader, PLUGIN + ".shared.template.section.media." + owner);
            var field = Reflect.uniqueField(section, f -> Reflect.instance(f) && contract.isAssignableFrom(f.getType()));
            return field.getType().getConstructor(int.class, int.class);
        } catch (ReflectiveOperationException ignored) { }
        throw new NoSuchMethodException("Media page spacing transformer");
    }
    private void observe(ViewGroup row) {
        if (row.isAttachedToWindow()) shadeRows.add(row);
        Host host = hosts.get(row);
        if (host == null && feature.shadePages.isEmpty()) return;
        Object model = Reflect.call(entry, row);
        var page = model == null ? null : feature.shadePages.current((String) Reflect.call(key, model));
        bindHost(row, page, model == null ? null : Reflect.call(content, model), false, false);
    }

    private void bindHost(ViewGroup row, NotificationShadePages.Page page, Object contentView,
                          boolean expanded, boolean binding) {
        Host host = hosts.get(row);
        if (page == null || page.locked() == feature.unlocked() || !row.isAttachedToWindow()
                || !(contentView instanceof FrameLayout body)
                || body.getParent() != row || !(row instanceof FrameLayout)) {
            if (host != null) host.close();
            return;
        }
        if (host != null && (host.body != body || host.page.locked() != page.locked()
                || !host.page.rowKey().equals(page.rowKey()) || host.mount != null && !host.mount.bound())) {
            host.close();
            host = null;
        }
        if (host == null) {
            host = new Host(row, body, page, expanded);
            hosts.put(row, host);
            row.addOnAttachStateChangeListener(host);
        }
        if (host.page == page && host.mount != null && !host.configurationChanged()) return;
        if (expanded) host.pendingPage = page;
        else host.page = page;
        if (binding && host.mount == null) host.sync();
        else host.schedule();
    }
    void refresh() {
        for (Host host : List.copyOf(hosts.values())) {
            if (host.expanded) observeExpanded((FrameLayout) host.row, false); else observe(host.row);
        }
        if (!feature.shadePages.isEmpty()) for (ViewGroup row : List.copyOf(shadeRows)) {
            if (!hosts.containsKey(row) && row.isAttachedToWindow()) observe(row);
        }
    }
    void close() {
        hooks.forEach(XposedInterface.HookHandle::unhook);
        for (Host host : List.copyOf(hosts.values())) host.close();
        shadeRows.clear();
        releaseExpandedWindow();
        expandedRow = null;
        templates.close();
    }

    private record Cell(String key, long revision, NativeNotificationPageTemplates.Template template) { }
    private final class Host implements View.OnAttachStateChangeListener {
        final ViewGroup row;
        final FrameLayout body;
        final boolean expanded;
        final NotificationPagerMount.Expanded expandedGeometry;
        final Map<FrameLayout, Cell> cells = new IdentityHashMap<>();
        final Runnable syncTask = this::sync, commitTask = this::commit;
        final Runnable resizeTask = this::resize;
        final ViewTreeObserver.OnPreDrawListener mirror = this::mirrorBody;
        final View.OnLayoutChangeListener measured = (v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol || b-t != ob-ot) queueResize();
        };
        NotificationPagerMount mount;
        NotificationPagerPreview preview;
        boolean scrolling, lockCommit;
        NotificationShadePages.Page page, pendingPage;
        ViewGroup shell, pager;
        View dots;
        Configuration configuration;
        Object prototype, bridge;
        List<String> keys = List.of();
        boolean queued, resizeQueued, waitingForCard, disposed, failed, changing;
        float position;
        Host(ViewGroup row, FrameLayout body, NotificationShadePages.Page page, boolean expanded) {
            this.row = row; this.body = body; this.page = page; this.expanded = expanded;
            expandedGeometry = expanded ? new NotificationPagerMount.Expanded(row, body) : null;
        }
        boolean active() { return !failed && !disposed && mount != null && mount.bound() && shell.isShown(); }
        boolean configurationChanged() {
            return configuration != null && !configuration.equals(body.getResources().getConfiguration());
        }
        void schedule() {
            if (queued || disposed || failed) return;
            queued = true; body.post(syncTask);
        }
        @SuppressWarnings("unchecked")
        void sync() {
            queued = false;
            if (disposed || failed || !expanded && !body.isAttachedToWindow()) return;
            if (mount != null && !mount.bound()) { close(); return; }
            boolean recreate = configurationChanged();
            if (!recreate && expanded && pager != null && (int) Reflect.call(scrollState, pager) != 0) return;
            if (pendingPage != null) { page = pendingPage; pendingPage = null; }
            changing = true;
            try {
                if (recreate) {
                    unmount();
                    keys = List.of();
                }
                if (shell == null) {
                    var wrappers = expanded ? cloud.expandedWrappers(page.rowKey()) : cloud.shadeWrappers(page.rowKey());
                    prototype = templates.prototype(wrappers, body);
                    if (prototype == null) return;
                    configuration = new Configuration(body.getResources().getConfiguration());
                    shell = (ViewGroup) LayoutInflater.from(plugin).inflate(layout, body, false);
                    pager = shell.findViewById(pagerId);
                    dots = shell.findViewById(dotsId);
                    Consumer<String> longPress = page.locked() ? null : this::longPress;
                    bridge = adapter.newInstance(pager.getChildAt(0), (BiConsumer<FrameLayout, String>) this::bind,
                            (Consumer<FrameLayout>) this::release, (Runnable) this::moved, longPress);
                    Reflect.call(setAdapter, pager, bridge);
                    Reflect.call(limit, pager, expanded ? 1 : 3);
                    pager.setClipChildren(false);
                    Reflect.call(transformer, pager, newSpacing());
                    dots.setVisibility(View.VISIBLE);
                }
                if (mount == null) {
                    if ((!expanded && body.getHeight() <= 0) || body.getVisibility() != View.VISIBLE) return;
                    mount = new NotificationPagerMount((FrameLayout) row, body, shell,
                            expanded ? new ArrayList<>() : (List<View>) Reflect.get(translatedViews, row), expanded);
                    if (page.locked() && previewBounds != null)
                        preview = new NotificationPagerPreview(previewBounds, row, shell, stackProjection);
                    if (expandedGeometry != null) {
                        expandedGeometry.mount(shell);
                        row.getViewTreeObserver().addOnPreDrawListener(mirror);
                    }
                }
                List<String> ordered = page.members().reversed().stream().map(e -> e.key()).toList();
                boolean orderChanged = !keys.equals(ordered);
                if (orderChanged) {
                    keys = ordered;
                    Reflect.call(count, dots, keys.size());
                    Reflect.call(replace, bridge, keys);
                }
                int next = page.number() - 1;
                if (orderChanged || expanded && (int) Reflect.call(current, pager) != next) {
                    finishPreview();
                    scrolling = false;
                    body.removeCallbacks(commitTask);
                    position = next;
                    Reflect.call(jump, pager, next, false);
                    Reflect.call(selected, dots, next);
                }
                for (var holder : List.copyOf(cells.keySet())) {
                    Cell cell = cells.get(holder);
                    if (cell != null && keys.contains(cell.key())) bind(holder, cell.key());
                }
                queueResize();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { fail(error); }
            finally { changing = false; }
        }
        boolean mirrorBody() {
            if (failed || mount == null || !mount.bound()) return true;
            try {
                if (mount.layoutWithinNativeBody()) {
                    int index = page.number() - 1;
                    if (!failed && (int) Reflect.call(current, pager) == index && pageHeight(index) > 0)
                        mount.showWithinNativeBody();
                }
                expandedGeometry.matchBody();
                if ((waitingForCard || mount.waitingForLayout()) && cardSettled()) {
                    if (waitingForCard) {
                        waitingForCard = false;
                        queueResize();
                    }
                    mount.showLaidOut();
                }
            } catch (RuntimeException | LinkageError error) { fail(error); }
            return true;
        }
        private boolean cardSettled() {
            return row.isShown() && row.getAlpha() == 1f && row.getScaleX() == 1f && row.getScaleY() == 1f
                    && !Boolean.TRUE.equals(Reflect.call(expandedRow.blocked(), row));
        }
        void queueResize() {
            if (!disposed && !failed && !resizeQueued) {
                resizeQueued = true;
                row.postOnAnimation(resizeTask);
            }
        }
        int pageHeight(int index) {
            if (index < 0 || index >= keys.size()) return 0;
            String wanted = keys.get(index);
            for (Cell cell : cells.values())
                if (cell.key().equals(wanted)) return cell.template().view().getHeight();
            return 0;
        }
        void resize() {
            resizeQueued = false;
            if (mount == null || disposed || failed) return;
            if (expanded && !cardSettled()) {
                waitingForCard = true;
                return;
            }
            int index = (int) position;
            float fraction = position - index;
            int height = NotificationPagerMount.between(pageHeight(index),
                    fraction == 0f ? 0 : pageHeight(index + 1), fraction);
            if (page.locked()) {
                if (!NotificationPagerMount.settled(position, (int) Reflect.call(current, pager),
                        (int) Reflect.call(scrollState, pager))) {
                    if (preview != null && active() && !feature.unlocked()) try {
                        int target = position > page.number() - 1 ? (int) Math.ceil(position) : index;
                        preview.move(height, pageHeight(target));
                    } catch (RuntimeException | LinkageError unavailable) {
                        finishPreview();
                        preview = null;
                    }
                    return;
                }
                finishPreview(height);
                if (scrolling && height > 0 && height != body.getHeight()) lockCommit = true;
            }
            if (expanded) expandedGeometry.pageResize(height, scrolling);
            mount.present(height, expanded);
        }
        void finishPreview() { finishPreview(0); }
        void finishPreview(int height) {
            if (preview != null) try { preview.finish(height); }
            catch (RuntimeException | LinkageError unavailable) { preview = null; }
        }
        void bind(FrameLayout holder, String member) {
            if (disposed || failed) return;
            int pos = keys.indexOf(member);
            if (pos < 0) { release(holder); return; }
            var target = page.at(pos);
            Cell old = cells.get(holder);
            if (old != null && old.key().equals(member) && old.revision() == target.member().revision()) return;
            boolean reuse = old != null && old.key().equals(member);
            if (!reuse) release(holder);
            try {
                var item = cloud.createPage(templates, prototype, target, reuse ? old.template() : null, expanded);
                cells.put(holder, new Cell(member, target.member().revision(), item));
                if (reuse) return;
                item.view().addOnLayoutChangeListener(measured);
                holder.addView(item.view(), new FrameLayout.LayoutParams(-1, -2));
                holder.setOnClickListener(v -> {
                    int index = keys.indexOf(member);
                    if (index < 0) return;
                    var visible = page.at(index);
                    if (visible.historical()) return;
                    if (expanded) {
                        if ((int) Reflect.call(scrollState, pager) == 0 && selectExpanded(member))
                            clickExpanded(member, item.view());
                    } else if (feature.selectShadePage(page, index)) row.performClick();
                });
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { fail(error); }
        }
        private void clickExpanded(String member, View anchor) {
            try {
                if (expandedActions != null) {
                    expandedActions.send(row, false);
                    return;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                feature.failure("Native grouped notification card click unavailable", unavailable);
                return;
            }
            feature.open(member, anchor);
        }
        void longPress(String member) {
            if (disposed || failed || changing || page.locked() || !row.isShown()) return;
            int index = keys.indexOf(member);
            try {
                if (index < 0 || index != (int) Reflect.call(current, pager)
                        || (int) Reflect.call(scrollState, pager) != 0) return;
                if (expanded) {
                    if (selectExpanded(member)) {
                        if (expandedActions != null) expandedActions.send(row, true);
                        else if (!body.performLongClick()) row.performLongClick();
                    }
                    return;
                }
                if (!feature.selectShadePage(page, index)) return;
                // Same entry point as OplusSwipeHelperExImpl.doLongClickCallback. The row
                // owns haptics, cancellation of the current touch and the ColorOS popup.
                if (rowLongClick != null) {
                    row.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_LONG_CLICKED);
                    Reflect.call(rowLongClick, row, (Object) null);
                } else row.performLongClick();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                feature.failure("Grouped notification long press unavailable", unavailable);
            }
        }
        boolean selectExpanded(String member) {
            var live = feature.expandedPages.current(page.rowKey());
            if (live == null) return false;
            for (int i = 0; i < live.members().size(); i++) {
                if (!member.equals(live.members().get(i).key())) continue;
                var target = live.at(live.members().size() - 1 - i);
                if (!feature.canRenderExpandedPage(target)) return false;
                feature.expandedPages.turned(target);
                if (live != page) {
                    pendingPage = target;
                    schedule();
                } else page = target;
                return true;
            }
            return false;
        }
        void moved() {
            if (disposed || failed || changing || keys.isEmpty() || bridge == null
                    || preview != null && preview.updating()) return;
            float at = (float) Reflect.call(location, bridge);
            if (at >= 0) {
                at = Math.min(keys.size() - 1, at);
                if (at != position || (int) Reflect.call(scrollState, pager) != 0) scrolling = true;
                position = at;
                if (page.locked() || row.isInLayout()) queueResize();
                else resize();
                float fraction = at - (int) at;
                if (flattened) Reflect.call(offset, dots, (int) at, fraction);
                else Reflect.call(offset, dots, fraction, (int) at);
                View pages = pager.getChildAt(0);
                float scale = mediaScale(fraction);
                if (pages.getScaleX() != scale) {
                    pages.setScaleX(scale);
                    pages.setScaleY(scale);
                }
            }
            // RecyclerView may deliver its final offset before ViewPager2 sets IDLE.
            // Check the authoritative selection after both scroll listeners have returned.
            if (at == Math.round(at) || (int) Reflect.call(scrollState, pager) == 0) {
                body.removeCallbacks(commitTask); body.post(commitTask);
            }
        }
        void commit() {
            if (disposed || failed || changing || (int) Reflect.call(scrollState, pager) != 0) return;
            int index = (int) Reflect.call(current, pager);
            if (index < 0 || index >= keys.size()) return;
            position = index;
            resize();
            scrolling = false;
            Reflect.call(selected, dots, index);
            if (expanded) {
                selectExpanded(keys.get(index));
                if (pendingPage != null) schedule();
                return;
            }
            var live = feature.shadePages.current(page.rowKey());
            if (live != null && live.number() != index + 1 && feature.selectShadePage(page, index))
                page = feature.shadePages.current(page.rowKey());
        }
        void release(FrameLayout holder) {
            Cell old = cells.remove(holder);
            if (old == null) return;
            holder.setOnClickListener(null);
            old.template().view().removeOnLayoutChangeListener(measured);
            holder.removeView(old.template().view());
            templates.release(old.template());
        }
        void fail(Throwable error) {
            if (failed) return;
            failed = true;
            feature.failure("Notification media pager binding unavailable", error);
            body.post(this::unmount); // RecyclerView may be computing a layout.
        }
        void unmount() {
            finishPreview();
            preview = null;
            scrolling = lockCommit = false;
            row.removeCallbacks(resizeTask);
            body.removeCallbacks(commitTask);
            resizeQueued = false;
            waitingForCard = false;
            if (expandedGeometry != null) {
                row.getViewTreeObserver().removeOnPreDrawListener(mirror);
                expandedGeometry.close();
            }
            if (bridge != null) {
                Reflect.call(closeAdapter, bridge);
                Reflect.call(setAdapter, pager, new Object[]{null});
                bridge = null;
            }
            for (FrameLayout host : List.copyOf(cells.keySet())) release(host);
            if (mount != null) { mount.remove(); mount = null; }
            shell = null;
            pager = null;
            configuration = null;
        }
        void close() {
            if (disposed) return;
            disposed = true;
            hosts.remove(row, this);
            row.removeOnAttachStateChangeListener(this);
            body.removeCallbacks(syncTask); body.removeCallbacks(commitTask);
            unmount();
        }
        @Override public void onViewAttachedToWindow(View v) { }
        @Override public void onViewDetachedFromWindow(View v) { close(); }
    }

    // MediaPlayerMultiCardSection scales its scrolling child. Its adapter and stroke view
    // are tied to media sessions, but the same position curve also applies to notification pages.
    static float mediaScale(float fraction) {
        float edge = Math.abs(fraction - .5f) * 2f;
        return .8f + .2f * Math.max(0f, (edge - .7f) / .3f);
    }
}
