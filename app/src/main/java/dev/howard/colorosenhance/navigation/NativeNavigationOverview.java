package dev.howard.colorosenhance.navigation;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.animation.PathInterpolator;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedInterface.Invoker;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.field;
import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;

/** Controls the opacity of the existing handle at the end of a gesture into Overview. */
final class NativeNavigationOverview {
    // ColorOS Launcher sends these three disable flags when preparing or showing Overview.
    private static final int OVERVIEW_FLAGS = 0x00920000;
    // SysUiState flags for the notification and quick settings panels, expansion, and the IME.
    private static final long SYSTEM_SURFACES = 4L | 2048L | 1073741824L | 262144L;
    private static final long FADE_OUT_MS = 96;
    private static final long FADE_IN_MS = 160;
    private static final long RESTORE_GRACE_MS = 32;
    private static final long RESTORE_TIMEOUT_MS = 180;
    private static final long LAUNCHER_HINT_MS = 900;
    private static final long HOME_HANDOFF_TIMEOUT_MS = 1500;

    private enum Phase { IDLE, FADING_OUT, WAITING_FOR_RESTORE, OVERVIEW }

    private final BooleanSupplier enabled, iosStyle, hideHome;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayList<Runnable> pending = new ArrayList<>();
    private final Runnable reveal = this::finishRestore;
    private final Runnable expireHomeHandoff = this::endHomeHandoff;
    private final Runnable finishPendingHomeDetach = this::onPendingHomeDetachTimeout;
    private volatile WeakReference<View> handle = new WeakReference<>(null);
    private volatile boolean overviewRequested, carriedByApp, locked;
    private volatile long launcherHintUntil;
    private Phase phase = Phase.IDLE;
    private NavigationHomeTask homeTask;
    private boolean atHome;
    private IBinder homeHandoff;
    private HomeDetach pendingHomeDetach;
    private volatile boolean systemSurface;
    private ValueAnimator animator;
    private float alpha = 1f;
    private float targetAlpha = 1f;

    private record HomeDetach(IBinder token, Runnable detach) { }

    private NativeNavigationOverview(BooleanSupplier enabled, BooleanSupplier iosStyle, BooleanSupplier hideHome) {
        this.enabled = enabled;
        this.iosStyle = iosStyle;
        this.hideHome = hideHome;
    }

    static NativeNavigationOverview install(NavigationFollowModule module, ClassLoader loader, Class<?> handleType,
            ArrayList<HookHandle> hooks, BooleanSupplier enabled, BooleanSupplier iosStyle, BooleanSupplier hideHome) {
        var installed = new ArrayList<HookHandle>();
        try {
            var overview = new NativeNavigationOverview(enabled, iosStyle, hideHome);
            Class<?> command = Class.forName("com.android.systemui.statusbar.CommandQueue", false, loader);
            var setDisabled = method(command, "setDisabled", void.class, int.class, int.class, int.class);
            var setLuma = method(command, "setNavigationBarLumaSamplingEnabled", void.class, int.class, boolean.class);
            var layout = method(handleType, "onLayout", void.class, boolean.class, int.class, int.class, int.class, int.class);
            var keyguard = method(handleType, "setKeyguardState", void.class, boolean.class);

            installed.add(module.hook(layout).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object resultValue = chain.proceed();
                overview.trackHandle((View) chain.getThisObject());
                return resultValue;
            }));
            installed.add(module.hook(keyguard).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object resultValue = chain.proceed();
                boolean showing = (boolean) chain.getArg(0);
                if (overview.locked != showing && isPrimaryHandle((View) chain.getThisObject())) {
                    overview.locked = showing;
                    overview.refresh();
                }
                return resultValue;
            }));
            installed.add(module.hook(setDisabled).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                if ((int) chain.getArg(0) == Display.DEFAULT_DISPLAY)
                    overview.updateRequest((int) chain.getArg(1) == OVERVIEW_FLAGS && (int) chain.getArg(2) == 0);
                return chain.proceed();
            }));
            installed.add(module.hook(setLuma).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object resultValue = chain.proceed();
                if ((int) chain.getArg(0) == Display.DEFAULT_DISPLAY) overview.onLumaSampling((boolean) chain.getArg(1));
                return resultValue;
            }));
            overview.installRecentsFinish(module, loader, installed);
            overview.installLauncherHints(module, loader, command, installed);
            overview.installHomeTask(module, loader, installed);
            hooks.addAll(installed);
            return overview;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            installed.forEach(HookHandle::unhook);
            module.log(Log.DEBUG, "COSNavigation", "Navigation Overview interface unavailable", unavailable);
            return null;
        }
    }

    private void installRecentsFinish(NavigationFollowModule module, ClassLoader loader, ArrayList<HookHandle> installed) {
        var recentsHooks = new ArrayList<HookHandle>();
        try {
            Class<?> controller = Class.forName("com.android.wm.shell.recents.RecentsTransitionHandler$RecentsController",
                    false, loader);
            var displayId = field(controller, "mDisplayId", int.class);
            var transition = field(controller, "mTransition", IBinder.class);
            Class<?> result = Class.forName("com.android.internal.os.IResultReceiver", false, loader);
            var finish = finishMethod(controller, result, loader);
            var detach = method(controller, "detachNavigationBarFromApp", void.class, boolean.class);
            for (Method entry : new Method[]{finish, detach}) {
                var original = module.getInvoker(entry).setType(Invoker.Type.ORIGIN);
                recentsHooks.add(module.hook(entry).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                    boolean finishing = entry == finish;
                    boolean toLauncher = (boolean) chain.getArg(0);
                    boolean leavingApp = finishing && (boolean) chain.getArg(1);
                    boolean requestedFinish = !finishing || "requested".equals(chain.getArg(3));
                    boolean home = hideHome.getAsBoolean() && !locked && toLauncher && requestedFinish
                            && (finishing ? leavingApp : !overviewRequested && carriedByApp);
                    boolean overview = toLauncher && !leavingApp && requestedFinish && canDefer();
                    boolean homeMayCancel = finishing && !home && hideHome.getAsBoolean();
                    if (!home && !overview && !homeMayCancel) return chain.proceed();
                    Object owner = chain.getThisObject();
                    if (displayId.getInt(owner) != Display.DEFAULT_DISPLAY
                            || !(transition.get(owner) instanceof IBinder token))
                        return chain.proceed();
                    if (homeMayCancel && !overview) {
                        ui.post(() -> {
                            if (pendingHomeDetach != null && pendingHomeDetach.token == token) takeHomeDetach();
                            if (homeHandoff == token) endHomeHandoff();
                        });
                        return chain.proceed();
                    }
                    Object[] args = chain.getArgs().toArray();
                    Looper caller = Looper.myLooper();
                    ui.post(() -> {
                        Runnable resume = () -> {
                            try { original.invoke(owner, args); }
                            catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                                module.log(Log.WARN, "COSNavigation", "Could not resume native Overview handoff", error);
                                ui.post(() -> {
                                    if (homeHandoff == token) endHomeHandoff();
                                    exitOverview();
                                });
                            }
                        };
                        Runnable restore = () -> {
                            // Binder detach queues Shell work. Finish stays on its original executor.
                            if (caller == null || caller == Looper.myLooper()) resume.run();
                            else new Handler(caller).post(resume);
                        };
                        if (home && hideHome.getAsBoolean() && !locked && (finishing || !overviewRequested)) {
                            if (!finishing) {
                                scheduleHomeDetach(token, restore);
                                return;
                            }
                            prepareHomeHandoff(token);
                            if (pendingHomeDetach != null && pendingHomeDetach.token == token)
                                takeHomeDetach().detach.run();
                            restore.run();
                        } else {
                            if (finishing && pendingHomeDetach != null && pendingHomeDetach.token == token)
                                takeHomeDetach();
                            prepareToRestore(restore);
                        }
                    });
                    return null;
                }));
            }
            installed.addAll(recentsHooks);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            recentsHooks.forEach(HookHandle::unhook);
            module.log(Log.DEBUG, "COSNavigation", "Navigation Overview finish interface unavailable", unavailable);
        }
    }

    private void installHomeTask(NavigationFollowModule module, ClassLoader loader, ArrayList<HookHandle> installed) {
        try {
            homeTask = new NavigationHomeTask(module, loader, ui, home -> {
                atHome = home;
                if (home && homeHandoff != null && !carriedByApp) endHomeHandoff();
                else updateIdleAlpha();
            });
            Class<?> state = Class.forName("com.android.systemui.model.SysUiStateImpl", false, loader);
            var commit = method(state, "commitUpdate", void.class);
            var display = method(state, "getDisplayId", int.class);
            var flags = method(state, "getFlags", long.class);
            installed.add(module.hook(commit).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object result = chain.proceed();
                if (!hideHome.getAsBoolean()) return result;
                Object owner = chain.getThisObject();
                if ((int) display.invoke(owner) == Display.DEFAULT_DISPLAY) {
                    boolean showing = ((long) flags.invoke(owner) & SYSTEM_SURFACES) != 0;
                    if (systemSurface != showing) {
                        systemSurface = showing;
                        ui.post(this::updateIdleAlpha);
                    }
                }
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Desktop navigation visibility interface unavailable", unavailable);
        }
    }

    private void installLauncherHints(NavigationFollowModule module, ClassLoader loader, Class<?> command,
                                      ArrayList<HookHandle> installed) {
        try {
            var toggle = method(command, "toggleRecentApps", void.class);
            var show = method(command, "showRecentApps", void.class, boolean.class);
            for (Method entry : new Method[]{toggle, show}) {
                installed.add(module.hook(entry).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                    if (!overviewRequested) hintLauncherOverview();
                    return chain.proceed();
                }));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Overview shortcut interface unavailable", unavailable);
        }
        try {
            Class<?> proxy = Class.forName("com.android.systemui.LauncherProxyService$1", false, loader);
            var overview = launcherOverviewMethod(proxy);
            var verify = method(proxy, "verifyCaller", boolean.class, String.class);
            installed.add(module.hook(overview).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                if ((boolean) chain.getArg(0) && enabled.getAsBoolean() && iosStyle.getAsBoolean()) {
                    try {
                        if ((boolean) verify.invoke(chain.getThisObject(), "onOverviewShown")) hintLauncherOverview();
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                        // The native proxy still receives the report if its caller cannot be verified here.
                    }
                }
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Launcher Overview report unavailable", unavailable);
        }
    }

    private static Method launcherOverviewMethod(Class<?> proxy) throws NoSuchMethodException {
        try { return method(proxy, "onOverviewShownDeprecated", void.class, boolean.class); }
        catch (NoSuchMethodException olderProxy) {
            return method(proxy, "onOverviewShown", void.class, boolean.class);
        }
    }

    private static Method finishMethod(Class<?> controller, Class<?> result, ClassLoader loader)
            throws ReflectiveOperationException {
        Class<?> wct = Class.forName("android.window.WindowContainerTransaction", false, loader);
        try {
            return method(controller, "finishInner", void.class, boolean.class, boolean.class, result,
                    String.class, long.class, wct);
        } catch (NoSuchMethodException olderShell) {
            return method(controller, "finishInner", void.class, boolean.class, boolean.class, result, String.class);
        }
    }

    private static boolean isPrimaryHandle(View view) {
        Display display = view.getDisplay();
        return display != null && display.getDisplayId() == Display.DEFAULT_DISPLAY
                && view.getRootView().getLayoutParams() instanceof android.view.WindowManager.LayoutParams p
                && "NavigationBar_displayId_0".contentEquals(p.getTitle());
    }

    private void trackHandle(View view) {
        View previous = handle.get();
        if (!isPrimaryHandle(view) || previous == view) return;
        if (previous != null) previous.setTransitionAlpha(1f);
        handle = new WeakReference<>(view);
        view.setTransitionAlpha(alpha);
    }

    private boolean requested() { return enabled.getAsBoolean() && overviewRequested && !locked; }

    private boolean canDefer() {
        View view = handle.get();
        return requested() && carriedByApp && view != null && view.isAttachedToWindow();
    }

    private void updateRequest(boolean requested) {
        if (overviewRequested == requested) return;
        overviewRequested = requested;
        if (requested) ui.post(() -> {
            if (pendingHomeDetach != null) prepareToRestore(takeHomeDetach().detach);
            hideForLauncherOverview();
            updateIdleAlpha();
        });
        else {
            launcherHintUntil = 0;
            ui.post(this::refreshOnUi);
        }
    }

    private void hintLauncherOverview() {
        if (!enabled.getAsBoolean() || !iosStyle.getAsBoolean() || locked) return;
        launcherHintUntil = SystemClock.uptimeMillis() + LAUNCHER_HINT_MS;
        if (overviewRequested) ui.post(this::hideForLauncherOverview);
    }

    private void hideForLauncherOverview() {
        if (!requested() || !iosStyle.getAsBoolean() || carriedByApp || phase != Phase.IDLE
                || SystemClock.uptimeMillis() >= launcherHintUntil) return;
        // Overview opened against the desktop already has the handle at its resting position.
        phase = Phase.OVERVIEW;
        animate(0f, FADE_OUT_MS, null);
    }

    private void onLumaSampling(boolean sampling) {
        boolean wasCarried = carriedByApp;
        carriedByApp = !sampling;
        ui.post(() -> {
            if (pendingHomeDetach != null && (sampling || !wasCarried)) takeHomeDetach();
            if (homeHandoff != null && (sampling ? atHome : !wasCarried)) endHomeHandoff();
            if (sampling && phase == Phase.WAITING_FOR_RESTORE) {
                ui.removeCallbacks(reveal);
                ui.postDelayed(reveal, RESTORE_GRACE_MS);
            }
            updateIdleAlpha();
        });
    }

    void refresh() { ui.post(this::refreshOnUi); }

    private void refreshOnUi() {
        if (homeTask != null) homeTask.setEnabled(hideHome.getAsBoolean());
        if (pendingHomeDetach != null && (!hideHome.getAsBoolean() || locked)) takeHomeDetach().detach.run();
        if (homeHandoff != null && (!hideHome.getAsBoolean() || locked)) endHomeHandoff();
        if (!requested()) exitOverview();
        else if (phase == Phase.OVERVIEW) animate(iosStyle.getAsBoolean() ? 0f : 1f, FADE_IN_MS, null);
        updateIdleAlpha();
    }

    private float idleAlpha() {
        return hideHome.getAsBoolean() && !locked && !systemSurface
                && NavigationHandleVisibility.hideAtRest(atHome, homeHandoff != null, overviewRequested,
                        enabled.getAsBoolean() && iosStyle.getAsBoolean(), carriedByApp, targetAlpha == 0f) ? 0f : 1f;
    }

    private void updateIdleAlpha() {
        float target = idleAlpha();
        if (phase == Phase.IDLE && target != targetAlpha) animate(target, locked ? 0 : FADE_IN_MS, null);
    }

    private void prepareHomeHandoff(IBinder token) {
        homeHandoff = token;
        ui.removeCallbacks(expireHomeHandoff);
        ui.postDelayed(expireHomeHandoff, HOME_HANDOFF_TIMEOUT_MS);
        phase = Phase.IDLE;
        ui.removeCallbacks(reveal);
        // The native detach can make the bottom surface visible before the focused task changes.
        animate(idleAlpha(), 0, null);
        resumeNative();
    }

    private void scheduleHomeDetach(IBinder token, Runnable detach) {
        // ColorOS asks to detach when the Home gesture is committed, before the app stops moving.
        pendingHomeDetach = new HomeDetach(token, detach);
        ui.removeCallbacks(finishPendingHomeDetach);
        ui.postDelayed(finishPendingHomeDetach, HOME_HANDOFF_TIMEOUT_MS);
    }

    private HomeDetach takeHomeDetach() {
        HomeDetach pending = pendingHomeDetach;
        pendingHomeDetach = null;
        ui.removeCallbacks(finishPendingHomeDetach);
        return pending;
    }

    private void onPendingHomeDetachTimeout() {
        if (pendingHomeDetach == null) return;
        HomeDetach pending = takeHomeDetach();
        if (requested()) prepareToRestore(pending.detach);
        else {
            if (hideHome.getAsBoolean() && !locked) prepareHomeHandoff(pending.token);
            pending.detach.run();
        }
    }

    private void endHomeHandoff() {
        homeHandoff = null;
        ui.removeCallbacks(expireHomeHandoff);
        updateIdleAlpha();
    }

    private void prepareToRestore(Runnable resume) {
        if (!canDefer() || phase == Phase.WAITING_FOR_RESTORE || phase == Phase.OVERVIEW) {
            resume.run();
            return;
        }
        pending.add(resume);
        if (phase == Phase.FADING_OUT) return;
        phase = Phase.FADING_OUT;
        animate(0f, FADE_OUT_MS, () -> {
            phase = Phase.WAITING_FOR_RESTORE;
            resumeNative();
            ui.postDelayed(reveal, RESTORE_TIMEOUT_MS);
        });
    }

    private void finishRestore() {
        if (phase != Phase.WAITING_FOR_RESTORE) return;
        if (!requested()) {
            exitOverview();
            return;
        }
        phase = Phase.OVERVIEW;
        if (!iosStyle.getAsBoolean()) animate(1f, FADE_IN_MS, null);
    }

    private void exitOverview() {
        if (phase == Phase.IDLE) return;
        phase = Phase.IDLE;
        ui.removeCallbacks(reveal);
        resumeNative();
        animate(idleAlpha(), locked || !enabled.getAsBoolean() ? 0 : FADE_IN_MS, null);
    }

    private void resumeNative() {
        var work = new ArrayList<>(pending);
        pending.clear();
        work.forEach(Runnable::run);
    }

    private void animate(float to, long duration, Runnable finished) {
        targetAlpha = to;
        ValueAnimator previous = animator;
        animator = null;
        if (previous != null) previous.cancel();
        if (alpha == to || duration == 0) {
            applyAlpha(to);
            if (finished != null) finished.run();
            return;
        }
        ValueAnimator next = ValueAnimator.ofFloat(alpha, to);
        animator = next;
        next.setDuration(duration);
        next.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        next.addUpdateListener(value -> applyAlpha((float) value.getAnimatedValue()));
        next.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (animator != next) return;
                animator = null;
                if (finished != null) finished.run();
            }
        });
        next.start();
    }

    private void applyAlpha(float value) {
        alpha = value;
        View view = handle.get();
        if (view != null && view.isAttachedToWindow()) view.setTransitionAlpha(value);
    }
}
