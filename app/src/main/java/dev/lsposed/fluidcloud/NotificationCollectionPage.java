package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.SettingsCatalog;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.content.Context;
import android.graphics.Rect;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/** A focused view of the existing shade. The original rows stay in the stock notification pipeline. */
final class NotificationCollectionPage {
    private final NotificationCloudFeature feature;
    private final Class<?> shadeType;
    private final Class<?> stackType;
    private final Class<?> headerType;
    private final Field settingsButton;
    private final Field settingsStyleCache;
    private final Method styleButton, blurManager, releaseBlur;
    private final Method getScroll, setScroll, setStackAnimations;
    private final Field stackAnimations;
    private final OnBackInvokedCallback back = () -> exit(true);
    private FrameLayout shade;
    private ViewGroup stack;
    private ImageView returnButton, settingsAnchor;
    private View settingsHeader;
    private boolean stylingReturnButton, opened, projected;
    private float buttonReveal;
    private int savedScroll;
    private final java.util.Map<String,Integer> scrolls = new java.util.HashMap<>();
    private String selected;
    private int direction = 1;
    private boolean panelClosed;
    String selected() { return selected; }
    boolean switching() { return swap != null; }
    boolean showRail() { return !panelClosed && groupIdentity == null; }
    void endSession() {
        close();
        scrolls.clear();
        feature.endCollectionSession();
    }
    private final ViewTreeObserver.OnPreDrawListener updateControls = this::updateControls;
    private OnBackInvokedDispatcher dispatcher;
    private Set<String> keys = Set.of(), groups = Set.of();
    private Swap swap;
    private final NotificationGroupNavigation navigation;
    private NotificationCloudGrouping.Identity groupIdentity;
    private boolean focusOnly;
    private Set<String> targetKeys = Set.of();

    NotificationCollectionPage(NotificationCloudFeature feature, ClassLoader loader) throws ReflectiveOperationException {
        this.feature = feature;
        shadeType = Reflect.type(loader, "com.android.systemui.shade.NotificationShadeWindowView");
        stackType = Reflect.type(loader, "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout");
        headerType = Reflect.type(loader, "com.oplus.systemui.separate.OplusQSSimpleHeader");
        settingsButton = Reflect.field(headerType, "settingsButton", ImageView.class);
        Field cache;
        try { cache = Reflect.field(headerType, "lastSettingsBgApplyKey", Object.class); }
        catch (NoSuchFieldException olderFirmware) { cache = null; }
        settingsStyleCache = cache;
        Method style, blur, release;
        try {
            style = Reflect.method(headerType, "refreshSettingsButtonBackground", void.class);
            Class<?> manager = Reflect.type(loader, "com.oplus.systemui.notification.blur.ViewBlurManager");
            blur = Reflect.method(headerType, "getViewBlurManager", manager);
            release = Reflect.method(manager, "releaseBlurProxyForView", void.class, View.class, boolean.class, String.class);
        } catch (ReflectiveOperationException older) {
            style = blur = release = null;
        }
        styleButton = style;
        blurManager = blur;
        releaseBlur = release;
        getScroll = Reflect.method(stackType, "getOwnScrollY", int.class);
        setScroll = Reflect.method(stackType, "setOwnScrollY", void.class, int.class);
        setStackAnimations = Reflect.method(stackType, "setAnimationsEnabled", void.class, boolean.class);
        stackAnimations = Reflect.field(stackType, "mAnimationsEnabled", boolean.class);
        Class<?> row = Reflect.type(loader, "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow");
        Class<?> entry = Reflect.type(loader, "com.android.systemui.statusbar.notification.collection.NotificationEntry");
        Method rowEntry = Reflect.method(row, "getEntry", entry);
        NotificationGroupNavigation navigator;
        try { navigator = new NotificationGroupNavigation(feature, this, row, rowEntry, stackType); }
        catch (ReflectiveOperationException unavailable) {
            feature.failure("Native notification group navigation unavailable", unavailable);
            navigator = null;
        }
        navigation = navigator;
        Class<?> window = Reflect.type(loader, "com.android.systemui.shade.NotificationShadeWindowControllerImpl");
        Method visible = Reflect.method(window, "setPanelVisible", void.class, boolean.class);
        new NotificationScopedClear(feature, loader, stackType, row, rowEntry);
        feature.module.hook(visible).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            boolean wasClosed = panelClosed;
            panelClosed = Boolean.FALSE.equals(chain.getArg(0));
            if (panelClosed) endSession();
            else if (wasClosed && feature.folders().rail() && feature.foldersEnabled()) feature.collectionChanged();
            return chain.proceed();
        });
        if (styleButton != null) feature.module.hook(styleButton).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (returnButton != null && !stylingReturnButton && chain.getThisObject() == settingsHeader) styleReturnButton();
            return result;
        });
        try {
            Class<?> interactor = Reflect.type(loader, "com.android.systemui.shade.domain.interactor.ShadeBackActionInteractorImpl");
            Method onBack = Reflect.method(interactor, "onBackPressed", void.class);
            feature.module.hook(onBack).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!showing()) return chain.proceed();
                exit(true);
                return null;
            });
        } catch (ReflectiveOperationException unavailable) { /* Window back dispatcher still handles Back. */ }
    }
    void select(View anchor, ViewGroup list, String id) {
        if (!feature.unlocked() || !shadeType.isInstance(anchor.getRootView()) || !stackType.isInstance(list)) return;
        if (id == null) { exit(true); return; }
        if (feature.index().section(id) == null) return;
        if (navigation != null) navigation.cancel();
        if (showing()) {
            if (stack != list || groupIdentity != null) return;
            if (id.equals(selected) && (swap == null || !swap.leaving && projected)) {
                if (swap != null) beginSwap(false,scrolls.getOrDefault(id,0),feature::collectionChanged);
                return;
            }
            rememberScroll();
            direction = Integer.compare(position(id),position(selected));
            beginSwap(false,scrolls.getOrDefault(id,0),() -> {
                selected = id;
                projected = true;
                if (!updateMembership(false)) { close(); return; }
                if (returnButton != null) returnButton.setContentDescription(NotificationFolderText.back(returnButton.getContext(), feature.folders().get(id)));
                feature.collectionChanged();
            });
        } else {
            shade = (FrameLayout) anchor.getRootView();
            stack = list;
            direction = 1;
            selected = id;
            if (!open(null)) {
                selected = null;
                feature.collectionUnavailable();
            }
        }
    }
    private int position(String id) {
        var found = feature.folders().get(id);
        return found == null ? -1 : feature.folders().folders().indexOf(found);
    }
    private void rememberScroll() {
        if (selected != null && projected && swap == null && stack != null)
            scrolls.put(selected,(int) Reflect.call(getScroll,stack));
    }

    boolean canNavigateGroups() { return navigation != null; }

    void requestGroup(ViewGroup list, NotificationCloudGrouping.Identity identity) {
        if (navigation == null || showing() || !stackType.isInstance(list)
                || !shadeType.isInstance(list.getRootView())) return;
        shade = (FrameLayout) list.getRootView();
        stack = list;
        navigation.start(list, identity);
    }

    Set<String> displayedKeys() { return Set.copyOf(keys); }
    Set<String> targetKeys() { return targetKeys; }
    boolean readyToFocus() { return projected && swap == null; }

    boolean open(NotificationCloudGrouping.Identity identity) {
        if (swap != null) swap.restoreDrawing();
        if (showing() || shade == null || stack == null || stack.getRootView() != shade || !stack.isShown()
                || !feature.foldersEnabled() || !feature.unlocked()) return false;
        try {
            groupIdentity = identity;
            if (identity != null) {
                targetKeys = members(identity);
                selected = targetKeys.isEmpty() ? null : feature.index().destinations().get(targetKeys.iterator().next());
                var section = feature.index().section(selected);
                focusOnly = section == null || !NotificationCloudGrouping.hasMatchingSummary(
                        feature.liveNotifications(), targetKeys,section.keys());
            } else focusOnly = false;
            if (!updateMembership(false)) return false;
            if (!feature.folders().rail() && !attachReturnButton()) { restoreMainList(); return false; }
            savedScroll = (int) Reflect.call(getScroll, stack);
            opened = true;
            dispatcher = shade.findOnBackInvokedDispatcher();
            if (dispatcher != null) dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back);
            beginSwap(false, selected == null ? 0 : scrolls.getOrDefault(selected,0), () -> {
                projected = true;
                feature.collectionChanged();
            });
            return true;
        } catch (RuntimeException | LinkageError failure) {
            close();
            feature.failure("Native notification collection page unavailable", failure);
            return false;
        }
    }

    private boolean attachReturnButton() {
        var anchor = findSettingsButton(shade);
        if (anchor == null) return false;
        View header = anchor;
        while (header != null && !headerType.isInstance(header))
            header = header.getParent() instanceof View parent ? parent : null;
        if (header == null || Reflect.get(settingsButton, header) != anchor) return false;
        var context = anchor.getContext();
        int arrow = context.getResources().getIdentifier("ic_chevron_left", "drawable", "com.android.systemui");
        if (arrow == 0) arrow = context.getResources().getIdentifier("coui_back_arrow", "drawable", "com.android.systemui");
        if (arrow == 0) arrow = android.R.drawable.ic_media_previous;
        var button = createReturnButton(anchor);
        button.setImageDrawable(context.getDrawable(arrow));
        button.setImageTintList(anchor.getImageTintList());
        button.setScaleType(anchor.getScaleType());
        button.setContentDescription(NotificationFolderText.back(context,
                selected == null || focusOnly ? null : feature.folders().get(selected)));
        button.setOnClickListener(v -> exit(true));
        button.setFocusable(true);
        settingsHeader = header;
        settingsAnchor = anchor;
        returnButton = button;
        buttonReveal = 0f;
        int[] anchorPosition = positionInShade(anchor);
        var params = new FrameLayout.LayoutParams(anchor.getWidth(), anchor.getHeight(),
                android.view.Gravity.TOP | android.view.Gravity.LEFT);
        params.leftMargin = anchorPosition[0] - anchor.getWidth() - dp(8) - shade.getPaddingLeft();
        params.topMargin = anchorPosition[1] - shade.getPaddingTop();
        shade.addView(button, params);
        styleReturnButton();
        button.setPadding(anchor.getPaddingLeft(), anchor.getPaddingTop(), anchor.getPaddingRight(), anchor.getPaddingBottom());
        updateControls();
        shade.getViewTreeObserver().addOnPreDrawListener(updateControls);
        return true;
    }

    boolean showing() { return opened; }
    boolean projected() { return projected; }

    boolean contains(StatusBarNotification notification) {
        return keys.contains(notification.getKey())
                || (notification.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0
                && groups.contains(notification.getGroupKey());
    }

    private Set<String> members(NotificationCloudGrouping.Identity identity) {
        Set<String> members = new HashSet<>();
        if (feature.rules().groupApps()) for (var item : feature.store.entries()) {
            if (item.ready() && identity.equals(NotificationCloudGrouping.identity(item.value()))) members.add(item.key());
        }
        return members;
    }

    // A swap already requests a render after the new selection has been installed.
    private boolean updateMembership(boolean notifyChange) {
        if (groupIdentity != null) {
            targetKeys = members(groupIdentity);
            if (targetKeys.isEmpty()) return false;
        }
        var section = feature.index().section(selected);
        if (groupIdentity != null && (section == null || !section.keys().containsAll(targetKeys))) focusOnly = true;
        var folder = feature.folders().get(selected);
        if (!focusOnly && (folder == null || !folder.enabled() || section == null && !showing())) return false;
        Set<String> next = focusOnly ? targetKeys : section == null ? Set.of() : section.keys();
        Set<String> nextGroups = focusOnly || section == null ? Set.of() : section.groups();
        if (!keys.equals(next) || !groups.equals(nextGroups)) {
            keys = next;
            groups = nextGroups;
            if (notifyChange) feature.collectionChanged();
        }
        return true;
    }

    void refresh() {
        if (!showing()) return;
        if (!feature.unlocked() || !feature.foldersEnabled() || feature.folders().rail() != (returnButton == null)
                || !updateMembership(true)) close();
        else if (returnButton != null && selected != null && !focusOnly) {
            var folder = feature.folders().get(selected);
            if (folder != null) returnButton.setContentDescription(NotificationFolderText.back(returnButton.getContext(), folder));
        }
    }

    void close() { exit(false); }

    private void exit(boolean animate) {
        if (navigation != null) navigation.cancel();
        if (animate && showing()) {
            rememberScroll();
            direction = -1;
            if (swap == null || !swap.leaving) beginSwap(true, savedScroll, this::restoreMainList);
            return;
        }
        if (swap != null) swap.interrupt();
        if (showing() || projected || returnButton != null) restoreMainList();
    }

    private void restoreMainList() {
        opened = false;
        if (navigation != null) navigation.restoreGroups();
        projected = false;
        if (dispatcher != null) dispatcher.unregisterOnBackInvokedCallback(back);
        dispatcher = null;
        if (shade.getViewTreeObserver().isAlive()) shade.getViewTreeObserver().removeOnPreDrawListener(updateControls);
        ImageView button = returnButton;
        returnButton = null;
        if (button != null) {
            try {
                if (releaseBlur != null) Reflect.call(releaseBlur, Reflect.call(blurManager, settingsHeader), button, true, "Notification collection closed");
            } catch (RuntimeException | LinkageError unavailable) {
                feature.failure("Notification collection button blur cleanup unavailable", unavailable);
            }
            shade.removeView(button);
        }
        settingsAnchor = null;
        settingsHeader = null;
        keys = Set.of();
        groups = Set.of();
        targetKeys = Set.of();
        groupIdentity = null;
        selected = null;
        focusOnly = false;
        feature.collectionChanged();
    }

    void rendered() {
        if (swap != null) swap.rendered(false);
        if (projected && navigation != null) navigation.rendered();
    }

    private void beginSwap(boolean leaving, int targetScroll, Runnable project) {
        float visibleAlpha = stack.getTransitionAlpha();
        if (swap != null) swap.interrupt();
        swap = new Swap(leaving, targetScroll, project);
        swap.start(visibleAlpha);
    }

    /** Change the live list while transparent, then reveal it only after SystemUI has laid it out. */
    private final class Swap {
        private final ViewGroup list = stack;
        private final int targetScroll;
        private final Runnable project;
        private final float listAlpha = list.getTransitionAlpha();
        private final float origin = list.getTranslationY();
        private final int distance = feature.folders().rail() ? dp(14) * direction : 0;
        private final boolean leaving;
        private final boolean returningFromRail;
        private NotificationFolderDrawPause drawPause;
        private ValueAnimator animator;
        private ViewTreeObserver.OnPreDrawListener preDraw;
        private boolean waiting, pausedStockAnimation;
        private final Runnable timeout = () -> rendered(true);
        private final NotificationFolderTrace.Sample trace;

        Swap(boolean leaving, int targetScroll, Runnable project) {
            this.leaving = leaving;
            returningFromRail = leaving && distance != 0 && groupIdentity == null && selected != null;
            this.targetScroll = targetScroll;
            this.project = project;
            trace = NotificationFolderTrace.ENABLED
                    ? feature.folderTrace.begin(feature.folders().rail(), leaving) : null;
        }

        void start(float visibleAlpha) {
            if (ValueAnimator.areAnimatorsEnabled() && visibleAlpha > 0f) animate(visibleAlpha, 0f, distance == 0 ? 90 : 28, this::switchList);
            else switchList();
        }

        private void switchList() {
            if (swap != this) return;
            if (NotificationFolderTrace.ENABLED) trace.projecting(list);
            buttonReveal = leaving ? 0f : 1f;
            if (ValueAnimator.areAnimatorsEnabled()) list.setTransitionAlpha(0f);
            pausedStockAnimation = Boolean.TRUE.equals(Reflect.get(stackAnimations, list));
            if (pausedStockAnimation) Reflect.call(setStackAnimations, list, false);
            waiting = true;
            list.postDelayed(timeout, 240);
            project.run();
            if (NotificationFolderTrace.ENABLED) trace.projected = System.nanoTime();
        }

        void rendered(boolean fallback) {
            if (!waiting) return;
            waiting = false;
            if (NotificationFolderTrace.ENABLED) trace.rendered(fallback, list);
            list.removeCallbacks(timeout);
            if (!list.isAttachedToWindow()) {
                if (NotificationFolderTrace.ENABLED) trace.finish(NotificationFolderTrace.End.DETACHED);
                finish();
                return;
            }
            Reflect.call(setScroll, list, targetScroll);
            if (NotificationFolderTrace.ENABLED) trace.scrolled = System.nanoTime();
            preDraw = () -> {
                unregister();
                if (swap != this) return true;
                if (NotificationFolderTrace.ENABLED) trace.preDraw = System.nanoTime();
                if (returningFromRail && !fallback && feature.unlocked()
                        && ValueAnimator.areAnimatorsEnabled() && listAlpha > 0f) {
                    drawPause = NotificationFolderDrawPause.begin(list, feature.main, feature.folderGestureActive());
                }
                resumeStockAnimation();
                if (NotificationFolderTrace.ENABLED) trace.resumed = System.nanoTime();
                if (ValueAnimator.areAnimatorsEnabled() && listAlpha > 0f) animate(0f, listAlpha, 160, this::complete);
                else complete();
                return true;
            };
            list.getViewTreeObserver().addOnPreDrawListener(preDraw);
            list.invalidate();
        }

        private void animate(float from, float to, long duration, Runnable next) {
            animator = ValueAnimator.ofFloat(from, to);
            animator.setDuration(duration);
            animator.setInterpolator(new android.view.animation.PathInterpolator(.25f, .1f, .25f, 1f));
            float initialReveal = buttonReveal;
            float targetReveal = leaving ? 0f : 1f;
            animator.addUpdateListener(value -> {
                if (drawPause != null && value.getAnimatedFraction() > 0f) restoreDrawing();
                list.setTransitionAlpha((float) value.getAnimatedValue());
                if (NotificationFolderTrace.ENABLED && to > 0f && trace.visible == 0 && list.getTransitionAlpha() > 0f)
                    trace.visible(list);
                if (distance != 0) list.setTranslationY(origin + distance *
                        (to == 0f ? -value.getAnimatedFraction() : 1f-value.getAnimatedFraction()));
                buttonReveal = initialReveal + (targetReveal - initialReveal) * value.getAnimatedFraction();
            });
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (animator != animation || swap != Swap.this) return;
                    animator = null;
                    next.run();
                }
            });
            animator.start();
        }

        private void resumeStockAnimation() {
            if (!pausedStockAnimation) return;
            pausedStockAnimation = false;
            Reflect.call(setStackAnimations, list, true);
        }

        private void complete() {
            if (NotificationFolderTrace.ENABLED) trace.finish(NotificationFolderTrace.End.COMPLETE);
            finish();
        }

        void interrupt() {
            if (NotificationFolderTrace.ENABLED) trace.finish(NotificationFolderTrace.End.INTERRUPTED);
            finish();
        }

        private void restoreDrawing() {
            if (drawPause != null) {
                drawPause.restore();
                drawPause = null;
            }
        }

        private void finish() {
            restoreDrawing();
            list.removeCallbacks(timeout);
            unregister();
            if (animator != null) {
                animator.removeAllListeners();
                animator.cancel();
                animator = null;
            }
            list.setTransitionAlpha(listAlpha);
            if (distance != 0) list.setTranslationY(origin);
            resumeStockAnimation();
            if (swap == this) {
                swap = null;
                if (!leaving && projected && navigation != null) navigation.rendered();
            }
        }

        private void unregister() {
            if (preDraw != null && list.getViewTreeObserver().isAlive()) list.getViewTreeObserver().removeOnPreDrawListener(preDraw);
            preDraw = null;
        }
    }

    private int[] positionInShade(View view) {
        int[] position = new int[2], origin = new int[2];
        view.getLocationInWindow(position);
        shade.getLocationInWindow(origin);
        return new int[]{position[0] - origin[0], position[1] - origin[1]};
    }

    private ImageView findSettingsButton(View root) {
        int id = root.getResources().getIdentifier("settings_button", "id", "com.android.systemui");
        return id == 0 ? null : findSettingsButton(root, id, new Rect());
    }

    private ImageView findSettingsButton(View view, int id, Rect bounds) {
        if (!view.isShown()) return null;
        if (view instanceof ImageView image && view.getId() == id && view.getGlobalVisibleRect(bounds)
                && bounds.centerX() >= shade.getWidth() / 2 && bounds.top < shade.getHeight() / 3) return image;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            ImageView found = findSettingsButton(group.getChildAt(i), id, bounds);
            if (found != null) return found;
        }
        return null;
    }

    private ImageView createReturnButton(ImageView anchor) {
        Context context = anchor.getContext();
        try {
            ClassLoader loader = headerType.getClassLoader();
            Class<?> type = Reflect.type(loader, "com.oplus.systemui.qs.OplusQsFooterSettingsSpotLightImageView");
            Class<?> delegate = Reflect.type(loader, "com.oplus.systemui.notification.material.NotificationSpotLightDelegate");
            Method touch = Reflect.method(delegate, "onTouchEvent", void.class, View.class, android.view.MotionEvent.class);
            ImageView button = (ImageView) type.getConstructor(Context.class).newInstance(context);
            // The stock panel touch bridge only targets the settings button's resource ID.
            button.setOnTouchListener((view, event) -> {
                // Register this pointer on DOWN. The shade forwards later events to the registered host.
                if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN)
                    Reflect.call(touch, null, view, event);
                return false;
            });
            return button;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            ImageView button = new ImageView(context);
            var mask = new android.graphics.drawable.GradientDrawable();
            mask.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            mask.setColor(android.graphics.Color.WHITE);
            var color = new android.util.TypedValue();
            boolean resolved = context.getTheme().resolveAttribute(android.R.attr.colorControlHighlight, color, true);
            button.setForeground(new android.graphics.drawable.RippleDrawable(
                    resolved && color.resourceId != 0 ? context.getColorStateList(color.resourceId)
                            : android.content.res.ColorStateList.valueOf(resolved ? color.data : 0x33ffffff), null, mask));
            return button;
        }
    }

    private void styleReturnButton() {
        if (styleButton == null) {
            var background = settingsAnchor.getBackground();
            if (background != null && background.getConstantState() != null)
                returnButton.setBackground(background.getConstantState().newDrawable(shade.getResources()).mutate());
            return;
        }
        // Use the same native style path but give the new view its own blur proxy and drawable.
        stylingReturnButton = true;
        try {
            Object oldStyle = settingsStyleCache == null ? null : Reflect.get(settingsStyleCache, settingsHeader);
            settingsButton.set(settingsHeader, returnButton);
            try {
                // Some firmware caches the material on the header, rather than on each button.
                if (settingsStyleCache != null) settingsStyleCache.set(settingsHeader, null);
                Reflect.call(styleButton, settingsHeader);
            } finally {
                settingsButton.set(settingsHeader, settingsAnchor);
                if (settingsStyleCache != null) settingsStyleCache.set(settingsHeader, oldStyle);
            }
        } catch (IllegalAccessException | RuntimeException | LinkageError failure) {
            feature.failure("Notification collection button styling unavailable", failure);
        } finally {
            stylingReturnButton = false;
        }
        if (returnButton.getBackground() == null) {
            int fallback = shade.getResources().getIdentifier("simple_qs_settings_button_background_drawable", "drawable", "com.android.systemui");
            if (fallback != 0) returnButton.setBackgroundResource(fallback);
        }
    }

    private void positionReturnButton() {
        int[] position = positionInShade(settingsAnchor);
        returnButton.setTranslationX(position[0] - settingsAnchor.getWidth() - dp(8) - returnButton.getLeft());
        returnButton.setTranslationY(position[1] - returnButton.getTop());
    }

    private boolean updateControls() {
        if (returnButton == null) return true;
        positionReturnButton();
        float alpha = 1f;
        for (View view = settingsAnchor; view != null && view != shade;
                view = view.getParent() instanceof View parent ? parent : null) {
            if (view.getVisibility() != View.VISIBLE) { alpha = 0f; break; }
            alpha *= view.getAlpha() * view.getTransitionAlpha();
        }
        alpha *= buttonReveal;
        returnButton.setAlpha(alpha);
        returnButton.setEnabled(alpha > 0f && settingsAnchor.isClickable() && (swap == null || !swap.leaving));
        return true;
    }
    private int dp(int value) { return Math.round(value * shade.getResources().getDisplayMetrics().density); }
    static CharSequence appName(Context context, String pkg) {
        try {
            var pm = context.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return pkg;
        }
    }
}
