package dev.howard.colorosenhance.navigation;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.View;
import android.view.animation.PathInterpolator;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedInterface.Invoker;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.field;
import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;

/** Controls the opacity of the existing handle at the end of a gesture into Overview. */
final class NativeNavigationOverview {
    // ColorOS Launcher sends these three disable flags when preparing or showing Overview.
    private static final int OVERVIEW_FLAGS = 0x00920000;
    // SysUiState flags for the notification and quick settings panels, expansion, and the IME.
    private static final long NOTIFICATIONS = 4L | 1073741824L, CONTROLS = 2048L;
    private static final long IME = 262144L;
    private static final long FADE_OUT_MS = 96;
    private static final long FADE_IN_MS = 160;
    private static final long RESTORE_GRACE_MS = 32;
    private static final long RESTORE_TIMEOUT_MS = 180;
    private static final long LAUNCHER_HINT_MS = 900;
    private static final long HOME_HANDOFF_TIMEOUT_MS = 1500;
    private static final long UNLOCK_FOCUS_GRACE_MS = 200;
    private static final long UNLOCK_TRANSITION_TIMEOUT_MS = 1000;
    private static final long APP_START_GRACE_MS = 144;
    private static final long FOCUS_STABLE_MS = 160;
    private static final long HOME_FRAME_TIMEOUT_MS = 48;
    private static final long ACTIVE_PAINT_HANDOFF_MS = 320;
    private static final long TONE_RELEASE_MS = 120;
    private static final long OPENING_TONE_SETTLE_GRACE_MS = 200;
    private static final long TONE_HANDOFF_TIMEOUT_MS = 1000;
    private static final long SAMPLED_TONE_STABLE_MS = 120;
    static final long NAV_REQUEST_GRACE_MS = 64;

    private enum Phase { IDLE, FADING_OUT, WAITING_FOR_RESTORE, OVERVIEW }

    private final BooleanSupplier enabled, iosStyle, hideHome, optimizeTransitions, hideControlCenter;
    private final AtomicLong transitionOrder = new AtomicLong();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayList<Runnable> pending = new ArrayList<>();
    private final Runnable reveal = this::finishRestore;
    private final Runnable expireHomeHandoff = this::endHomeHandoff;
    private final Runnable expireAppHandoff = this::clearAppHandoff;
    private final Runnable finishPendingHomeDetach = this::onPendingHomeDetachTimeout;
    private final Runnable settleUnlock = this::settleUnlock;
    private final Runnable releaseDesktopDeparture = this::releaseDesktopDeparture;
    private final Runnable releaseActiveAppearance = () -> {
        activeAppearanceUntil = 0;
        invalidateAppearance();
    };
    private final Runnable releaseHandoffTone = () -> {
        clearHandoffTone();
        traceHandoff("app tone handoff timed out");
        invalidateAppearance();
    };
    private volatile WeakReference<View> handle = new WeakReference<>(null);
    private volatile boolean overviewRequested, carriedByApp, locked;
    private volatile long launcherHintUntil;
    private volatile long overviewClosedAt;
    private boolean nativeNavigationRestored = true;
    private Phase phase = Phase.IDLE;
    private NavigationHomeTask homeTask;
    private boolean atHome;
    private boolean keyguardObserved, unlocking, desktopDeparture, launching;
    private long launchOrder, homeCommitOrder;
    private boolean sleepingFromHiddenHome, screenOnObserverRegistered;
    private IBinder unlockTransition;
    private boolean unlockToHome;
    private NativeNavigationLaunch launch;
    private Method brightenHandle;
    private long activeAppearanceUntil;
    private NativeNavigationLockscreen lockscreenWindow;
    private IBinder homeHandoff;
    private boolean appHandoff;
    private volatile IBinder nativeRecentsFromApp;
    private long nativeRecentsOrder;
    private float carriedAppTone = Float.NaN;
    private HomeDetach pendingHomeDetach;
    private boolean notificationFlag, controlsFlag, imeVisible;
    private boolean navigationRequested = true;
    private String navigationPackage;
    private long navigationPackageSince;
    private NavigationHomeTask.Focus focusedWindow;
    private long focusedWindowSince;
    private boolean navigationRequestsLightBackground;
    private long navigationAppearanceAt;
    private NavigationSample navigationSample;
    private float nativeHandleTone = Float.NaN;
    private AppPaint appPaint;
    private float restingIntensity = Float.NaN;
    private long restingIntensitySince;
    private NavigationAppearance.HandoffTone handoffTone;
    private int handoffTaskId;
    private ComponentName handoffActivity;
    private long handoffAt;
    private boolean registeredPreviewToneReceiver;
    private long navigationHiddenAt;
    private NavigationQuickSwitchHandle quickSwitchBottom;
    private float notificationFraction = Float.NaN, controlsFraction = Float.NaN;
    private ValueAnimator animator;
    private float alpha = 1f;
    private float targetAlpha = 1f;

    private record HomeDetach(IBinder token, long order, Runnable detach) { }
    private record NavigationSample(boolean light, long ownerSince) { }
    private record AppPaint(NavigationHomeTask.Focus owner, float intensity) { }

    private record RecentsFinishState(Field toHome, Field state) {
        static RecentsFinishState resolve(Class<?> controller) {
            try {
                return new RecentsFinishState(field(controller, "mWillFinishToHome", boolean.class),
                        field(controller, "mState", int.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        boolean returnsToOriginalApp(Object controller) {
            try {
                return NavigationAppearance.restoresOriginalApp(toHome.getBoolean(controller), state.getInt(controller));
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return false;
            }
        }
    }

    private NativeNavigationOverview(BooleanSupplier enabled, BooleanSupplier iosStyle, BooleanSupplier hideHome,
                                     BooleanSupplier optimizeTransitions, BooleanSupplier hideControlCenter) {
        this.enabled = enabled;
        this.iosStyle = iosStyle;
        this.hideHome = hideHome;
        this.optimizeTransitions = optimizeTransitions;
        this.hideControlCenter = hideControlCenter;
    }

    static NativeNavigationOverview install(NavigationFollowModule module, ClassLoader loader, Class<?> handleType,
            ArrayList<HookHandle> hooks, BooleanSupplier enabled, BooleanSupplier iosStyle, BooleanSupplier hideHome,
            BooleanSupplier showLockscreen, BooleanSupplier optimizeTransitions, BooleanSupplier hideControlCenter) {
        var installed = new ArrayList<HookHandle>();
        try {
            var overview = new NativeNavigationOverview(enabled, iosStyle, hideHome, optimizeTransitions, hideControlCenter);
            Class<?> command = Class.forName("com.android.systemui.statusbar.CommandQueue", false, loader);
            var setDisabled = method(command, "setDisabled", void.class, int.class, int.class, int.class);
            var setLuma = method(command, "setNavigationBarLumaSamplingEnabled", void.class, int.class, boolean.class);
            var layout = method(handleType, "onLayout", void.class, boolean.class, int.class, int.class, int.class, int.class);
            var keyguard = method(handleType, "setKeyguardState", void.class, boolean.class);
            var showingField = field(handleType, "isKeyguardShowing", boolean.class);
            try { overview.brightenHandle = method(handleType, "postBrightColorTask", void.class); }
            catch (NoSuchMethodException unavailable) { /* The draw hook can still draw the active paint. */ }

            installed.add(module.hook(layout).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object resultValue = chain.proceed();
                View view = (View) chain.getThisObject();
                if (isPrimaryHandle(view)) {
                    if (!overview.keyguardObserved) overview.keyguardChanged(showingField.getBoolean(view));
                    overview.trackHandle(view);
                }
                return resultValue;
            }));
            installed.add(module.hook(keyguard).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object resultValue = chain.proceed();
                boolean showing = (boolean) chain.getArg(0);
                if (!overview.keyguardObserved && isPrimaryHandle((View) chain.getThisObject()))
                    overview.keyguardChanged(showing);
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
            overview.quickSwitchBottom = new NavigationQuickSwitchHandle(overview, overview.ui);
            overview.installSecondaryHandleSuppression(module, loader, installed);
            overview.installHomeTask(module, loader, installed);
            overview.installKeyguard(module, loader, installed);
            overview.installScreenLifecycle(module, loader, installed);
            overview.lockscreenWindow = NativeNavigationLockscreen.install(module, loader, installed, overview.ui,
                    () -> overview.locked, showLockscreen, () -> overview.sleepingFromHiddenHome, overview::updateIdleAlpha);
            NavigationPanelProgress.install(module, loader, installed, overview::panelProgress);
            overview.installNavigationRequest(module, loader, command, installed);
            overview.installNavigationToneSampling(module, loader, installed);
            overview.launch = NativeNavigationLaunch.install(module, loader, installed, overview, optimizeTransitions);
            hooks.addAll(installed);
            return overview;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            installed.forEach(HookHandle::unhook);
            DiagnosticReporter.report(DiagnosticPoint.NAVIGATION_TRANSITION, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(DiagnosticPoint.NAVIGATION_TRANSITION, unavailable);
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
            RecentsFinishState finishState = RecentsFinishState.resolve(controller);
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
                    boolean mayDetachEarly = !finishing && hideHome.getAsBoolean() && nativeRecentsFromApp != null;
                    boolean returning = finishing && !toLauncher && requestedFinish && finishState != null
                            && nativeRecentsFromApp != null;
                    if (!home && !overview && !homeMayCancel && !mayDetachEarly && !returning) return chain.proceed();
                    Object owner = chain.getThisObject();
                    if (displayId.getInt(owner) != Display.DEFAULT_DISPLAY
                            || !(transition.get(owner) instanceof IBinder token))
                        return chain.proceed();
                    if (returning && finishState.returnsToOriginalApp(owner))
                        ui.post(() -> preserveReturningAppTone(token));
                    if (!home && !overview && !homeMayCancel && !mayDetachEarly) return chain.proceed();
                    if (homeMayCancel && !overview) {
                        ui.post(() -> finishRecentsWithoutHome(token, toLauncher));
                        return chain.proceed();
                    }
                    Object[] args = chain.getArgs().toArray();
                    Looper caller = Looper.myLooper();
                    long order = nextTransitionOrder();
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
                        if (!finishing && hideHome.getAsBoolean() && !locked && token.equals(nativeRecentsFromApp)) {
                            // The Overview flags can appear mid-gesture even when the user reverses back into the app.
                            traceHandoff("held early detach");
                            scheduleHomeDetach(token, order, restore);
                            return;
                        }
                        if (home && hideHome.getAsBoolean() && !locked && (finishing || !overviewRequested)) {
                            if (!finishing) {
                                scheduleHomeDetach(token, order, restore);
                                return;
                            }
                            boolean accepted = prepareHomeHandoff(token, order);
                            HomeDetach pending = pendingHomeDetach != null && token.equals(pendingHomeDetach.token)
                                    ? takeHomeDetach() : null;
                            if (!accepted) {
                                restore.run();
                                return;
                            }
                            afterHiddenHomeFrame(() -> {
                                if (pending != null && token.equals(homeHandoff)) pending.detach.run();
                                restore.run();
                            });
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
            homeTask = new NavigationHomeTask(module, loader, ui, focus -> {
                boolean home = focus != null && focus.home();
                if (!java.util.Objects.equals(focusedWindow, focus)) {
                    focusedWindow = focus;
                    focusedWindowSince = SystemClock.uptimeMillis();
                    resetToneEvidence();
                }
                if (atHome && !home && !appHandoff && hideHome.getAsBoolean() && optimizeTransitions.getAsBoolean() && launch != null
                        && !locked && !unlocking && !launching && !carriedByApp) {
                    desktopDeparture = true;
                    ui.removeCallbacks(releaseDesktopDeparture);
                    ui.postDelayed(releaseDesktopDeparture, APP_START_GRACE_MS);
                } else if (home) clearDesktopDeparture();
                atHome = home;
                if (!home && appHandoff) {
                    // An app focus callback can be followed by a stale Launcher focus during the same restore.
                    ui.removeCallbacks(expireAppHandoff);
                    ui.postDelayed(expireAppHandoff, FOCUS_STABLE_MS);
                }
                if (home && !carriedByApp) confirmHomeFocus();
                updateIdleAlpha();
                if (launch != null) launch.refreshOpeningTone();
            });
            Class<?> state = Class.forName("com.android.systemui.model.SysUiStateImpl", false, loader);
            var commit = method(state, "commitUpdate", void.class);
            var display = method(state, "getDisplayId", int.class);
            var flags = method(state, "getFlags", long.class);
            installed.add(module.hook(commit).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object result = chain.proceed();
                Object owner = chain.getThisObject();
                if ((int) display.invoke(owner) == Display.DEFAULT_DISPLAY) {
                    long stateFlags = (long) flags.invoke(owner);
                    onUi(() -> {
                        if (!locked && !unlocking) {
                            notificationFlag = (stateFlags & NOTIFICATIONS) != 0;
                        }
                        if (!unlocking) controlsFlag = (stateFlags & CONTROLS) != 0;
                        imeVisible = (stateFlags & IME) != 0;
                        if (imeVisible && launch != null) {
                            appPaint = null;
                            resetToneEvidence();
                            clearHandoffTone();
                            launch.cancel();
                        }
                        updateIdleAlpha();
                        if (hideControlCenter.getAsBoolean()) applyAlpha(alpha);
                    });
                }
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Desktop navigation visibility interface unavailable", unavailable);
        }
    }

    private void installNavigationRequest(NavigationFollowModule module, ClassLoader loader, Class<?> command,
                                          ArrayList<HookHandle> installed) {
        try {
            Class<?> region = Class.forName("[Lcom.android.internal.view.AppearanceRegion;", false, loader);
            Class<?> letterbox = Class.forName("[Lcom.android.internal.statusbar.LetterboxDetails;", false, loader);
            Method attributes = method(command, "onSystemBarAttributesChanged", void.class, int.class, int.class,
                    region, boolean.class, int.class, int.class, String.class, letterbox);
            installed.add(module.hook(attributes).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if ((int) chain.getArg(0) == Display.DEFAULT_DISPLAY) {
                    boolean visible = ((int) chain.getArg(5) & android.view.WindowInsets.Type.navigationBars()) != 0;
                    int appearance = (int) chain.getArg(1);
                    boolean imeOwnsColor = (boolean) chain.getArg(3);
                    String packageName = (String) chain.getArg(6);
                    onUi(() -> {
                        if (navigationRequested && !visible) navigationHiddenAt = SystemClock.uptimeMillis();
                        navigationRequested = visible;
                        String owner = visible && !imeOwnsColor && !imeVisible && !locked && !unlocking
                                && !notificationFlag && !controlsFlag ? packageName : null;
                        if (!java.util.Objects.equals(navigationPackage, owner)) {
                            navigationPackage = owner;
                            navigationPackageSince = SystemClock.uptimeMillis();
                            resetToneEvidence();
                        }
                        navigationRequestsLightBackground = owner != null
                                && NavigationAppearance.lightNavigationBackground(appearance);
                        navigationAppearanceAt = SystemClock.uptimeMillis();
                        if (launch != null) {
                            launch.refreshOpeningTone();
                            launch.visibilityChanged();
                        }
                    });
                }
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Window visibility remains a second check on older firmware.
        }
    }

    private void installNavigationToneSampling(NavigationFollowModule module, ClassLoader loader,
                                               ArrayList<HookHandle> installed) {
        try {
            Class<?> bar;
            try { bar = Class.forName("com.android.systemui.navigationbar.views.NavigationBar", false, loader); }
            catch (ClassNotFoundException older) {
                bar = Class.forName("com.android.systemui.navigationbar.NavigationBar", false, loader);
            }
            Field sampler = bar.getDeclaredField("mRegionSamplingHelper");
            sampler.setAccessible(true);
            Class<?> helper = sampler.getType();
            Field displayId = field(bar, "mDisplayId", int.class);
            Field mode = field(bar, "mNavBarMode", int.class);
            Field updatesAllowed = field(bar, "mCanUpdateIcon", boolean.class);
            Field registered = field(helper, "mSamplingListenerRegistered", boolean.class);
            Field paused = field(helper, "mNeedRestrainInvertColorWhenAnimation", boolean.class);
            Field callback = helper.getDeclaredField("mCallback");
            callback.setAccessible(true);
            Class<?> navigationBar = bar;
            var seen = new HashSet<Class<?>>();
            for (var constructor : helper.getDeclaredConstructors()) {
                installed.add(module.hook(constructor).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    Object listener = callback.get(chain.getThisObject());
                    if (listener == null) return result;
                    Class<?> listenerType = listener.getClass();
                    synchronized (seen) {
                        if (!seen.add(listenerType)) return result;
                    }
                    try {
                        Method changed = method(listenerType, "onRegionDarknessChanged", void.class, boolean.class);
                        Field owner = field(listenerType, "this$0", navigationBar);
                        module.hook(changed).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(sample -> {
                            Object value = sample.proceed();
                            if (!optimizeTransitions.getAsBoolean()) return value;
                            Object navigation = owner.get(sample.getThisObject());
                            if (displayId.getInt(navigation) != Display.DEFAULT_DISPLAY
                                    || mode.getInt(navigation) != 2 || !updatesAllowed.getBoolean(navigation)) return value;
                            Object source = sampler.get(navigation);
                            if (source != null && registered.getBoolean(source) && !paused.getBoolean(source)) {
                                boolean light = !(boolean) sample.getArg(0);
                                long sampledAt = SystemClock.uptimeMillis();
                                onUi(() -> acceptNavigationSample(light, sampledAt));
                            }
                            return value;
                        });
                    } catch (NoSuchMethodException | NoSuchFieldException otherCallback) {
                        // RegionSamplingHelper can also be used for a surface that is not the navigation bar.
                    }
                    return result;
                }));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Native navigation sample callback unavailable", unavailable);
        }
    }

    private boolean canAttributeTone() {
        return navigationRequested && !atHome && !locked && !unlocking && !imeVisible
                && !notificationFlag && !controlsFlag && !overviewRequested
                && focusedWindow != null && !focusedWindow.home() && focusedWindow.activity() != null
                && focusedWindow.activity().getPackageName().equals(navigationPackage);
    }

    private boolean ownsTargetTone(int taskId, ComponentName activity) {
        return canAttributeTone() && focusedWindow.matches(taskId, activity);
    }

    private long toneOwnerSince() { return Math.max(focusedWindowSince, navigationPackageSince); }

    boolean hasTargetLightRequest(int taskId, ComponentName activity, long startedAt) {
        return ownsTargetTone(taskId, activity) && navigationRequestsLightBackground
                && navigationAppearanceAt >= startedAt - NAV_REQUEST_GRACE_MS;
    }

    private void acceptNavigationSample(boolean light, long sampledAt) {
        // Focus changes before the moving card covers the screen-bottom sampling area.
        // Ignore even a valid native sample until that temporary surface has landed.
        if (launching || handoffActivity == null) return;
        long ownerSince = toneOwnerSince();
        if (!ownsTargetTone(handoffTaskId, handoffActivity) || !isNativeNavigationRestored()
                || !NavigationAppearance.sampledAfterLanding(sampledAt, handoffAt, ownerSince, RESTORE_GRACE_MS)) return;
        navigationSample = new NavigationSample(light, ownerSince);
        invalidateAppearance();
    }

    private void resetToneEvidence() {
        navigationSample = null;
        restingIntensity = Float.NaN;
        if (handoffTone != null) handoffTone.resetObservation();
    }

    private void installKeyguard(NavigationFollowModule module, ClassLoader loader, ArrayList<HookHandle> installed) {
        try {
            Class<?> type = Class.forName("com.android.systemui.statusbar.policy.KeyguardStateControllerImpl", false, loader);
            Method notify = method(type, "notifyKeyguardState", void.class, boolean.class, boolean.class);
            installed.add(module.hook(notify).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                boolean showing = (boolean) chain.getArg(0) && !(boolean) chain.getArg(1);
                onUi(() -> {
                    keyguardObserved = true;
                    keyguardChanged(showing);
                });
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // The navigation handle's own keyguard callback remains available.
        }
    }

    private void installScreenLifecycle(NavigationFollowModule module, ClassLoader loader,
                                        ArrayList<HookHandle> installed) {
        try {
            Class<?> screen = Class.forName("com.android.systemui.keyguard.ScreenLifecycle", false, loader);
            Method turningOff = method(screen, "dispatchScreenTurningOff", void.class);
            Method turnedOn = method(screen, "dispatchScreenTurnedOn", void.class);
            installed.add(module.hook(turnedOn).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                onUi(() -> onDesktopScreenOn("lifecycle"));
                return result;
            }));
            installed.add(module.hook(turningOff).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                onUi(this::onDesktopScreenOff);
                return chain.proceed();
            }));
            try {
                // This event precedes keyguard becoming visible on a power-button lock.
                Class<?> power = Class.forName("com.android.systemui.power.domain.interactor.PowerInteractor", false, loader);
                Method startingSleep = method(power, "onStartedGoingToSleep", void.class, int.class);
                installed.add(module.hook(startingSleep).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    onUi(this::onDesktopScreenOff);
                    return chain.proceed();
                }));
                Class<?> screenPower = Class.forName(
                        "com.android.systemui.power.shared.model.ScreenPowerState", false, loader);
                Object on = field(screenPower, "SCREEN_ON", screenPower).get(null);
                Method updatePower = method(power, "onScreenPowerStateUpdated", void.class, screenPower);
                installed.add(module.hook(updatePower).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    boolean screenIsOn = chain.getArg(0) == on;
                    Object result = chain.proceed();
                    if (screenIsOn) onUi(() -> onDesktopScreenOn("power"));
                    return result;
                }));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // The screen callback also covers sleep paths that bypass PowerInteractor.
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Screen off/on navigation handoff unavailable", unavailable);
        }
    }

    private void onDesktopScreenOff() {
        if (!hideHome.getAsBoolean() || locked || carriedByApp || targetAlpha != 0f
                || !atHome && homeHandoff == null || sleepingFromHiddenHome) return;
        sleepingFromHiddenHome = true;
        traceScreenHandoff("sleep");
        if (lockscreenWindow != null) lockscreenWindow.refresh();
    }

    private void registerScreenOnObserver(View view) {
        if (screenOnObserverRegistered) return;
        Context context = view.getContext().getApplicationContext();
        if (context == null) return;
        screenOnObserverRegistered = true;
        try {
            // Some firmware paths wake the display without delivering the hooked ScreenLifecycle method.
            context.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context receiverContext, Intent intent) {
                    if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) onDesktopScreenOn("broadcast");
                }
            }, new IntentFilter(Intent.ACTION_SCREEN_ON), Context.RECEIVER_NOT_EXPORTED);
        } catch (RuntimeException unavailable) {
            Log.d("COSNavVisibility", "Screen-on broadcast unavailable", unavailable);
        }
    }

    private void onDesktopScreenOn(String source) {
        if (sleepingFromHiddenHome) {
            sleepingFromHiddenHome = false;
            traceScreenHandoff(source);
            if (locked) animate(idleAlpha(), FADE_IN_MS, null);
            else updateIdleAlpha();
        }
        if (lockscreenWindow != null) lockscreenWindow.onScreenOn();
    }

    private void traceScreenHandoff(String source) {
        if (Log.isLoggable("COSNavVisibility", Log.DEBUG)) {
            Log.d("COSNavVisibility", source + " locked=" + locked + " sleepingFromHiddenHome=" + sleepingFromHiddenHome);
        }
    }

    private void keyguardChanged(boolean showing) {
        if (locked == showing) return;
        locked = showing;
        if (locked && quickSwitchBottom != null) quickSwitchBottom.clear();
        // The notification panel reports its lockscreen position as expanded.
        // That progress must not open the handle on the desktop after unlock.
        notificationFraction = Float.NaN;
        controlsFraction = Float.NaN;
        notificationFlag = false;
        controlsFlag = false;
        if (locked) {
            overviewRequested = false;
            launcherHintUntil = 0;
            unlockTransition = null;
            unlockToHome = false;
        } else if (sleepingFromHiddenHome) {
            // Keyguard dismissal is authoritative even if neither wake callback was seen.
            sleepingFromHiddenHome = false;
            traceScreenHandoff("keyguard dismissed");
        }
        clearDesktopDeparture();
        ui.removeCallbacks(settleUnlock);
        unlocking = !locked && hideHome.getAsBoolean();
        if (unlocking) {
            // Focus notifications can lag the first frames of keyguard dismissal.
            ui.postDelayed(settleUnlock, unlockTransition == null ? UNLOCK_FOCUS_GRACE_MS : UNLOCK_TRANSITION_TIMEOUT_MS);
            if (homeTask != null) homeTask.refreshFocus();
        }
        if (launch != null) launch.cancel();
        refreshOnUi();
        if (locked || unlocking) animate(idleAlpha(), 0, null);
    }

    private void settleUnlock() {
        unlockTransition = null;
        unlockToHome = false;
        unlocking = false;
        updateIdleAlpha();
        if (launch != null) launch.cacheQuickSwitchFrame();
    }

    void observeUnlockTransition(IBinder token, boolean toHome) {
        if (!hideHome.getAsBoolean()) return;
        unlockTransition = token;
        unlockToHome = toHome;
        if (unlocking) {
            ui.removeCallbacks(settleUnlock);
            ui.postDelayed(settleUnlock, UNLOCK_TRANSITION_TIMEOUT_MS);
        }
    }

    void finishUnlockTransition(IBinder token, boolean finished) {
        if (!token.equals(unlockTransition)) return;
        if (finished && unlockToHome) atHome = true;
        unlockTransition = null;
        unlockToHome = false;
        if (unlocking) {
            ui.removeCallbacks(settleUnlock);
            ui.postDelayed(settleUnlock, RESTORE_GRACE_MS);
            if (homeTask != null) homeTask.refreshFocus();
        }
    }

    private void clearDesktopDeparture() {
        desktopDeparture = false;
        ui.removeCallbacks(releaseDesktopDeparture);
    }

    private void releaseDesktopDeparture() {
        clearDesktopDeparture();
        updateIdleAlpha();
    }

    private void panelProgress(boolean controls, float fraction) {
        if (!Float.isFinite(fraction)) return;
        onUi(() -> {
            if (unlocking || locked && !controls) return;
            if (controls) controlsFraction = fraction;
            else notificationFraction = fraction;
            if (!locked) updateIdleAlpha();
            if (hideControlCenter.getAsBoolean()) applyAlpha(alpha);
        });
    }

    private void onUi(Runnable work) {
        if (Looper.myLooper() == ui.getLooper()) work.run();
        else ui.post(work);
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

    private void installSecondaryHandleSuppression(NavigationFollowModule module, ClassLoader loader,
                                                   ArrayList<HookHandle> hooks) {
        try {
            Class<?> handle = Class.forName("com.android.systemui.navigationbar.gestural.QuickswitchOrientedNavHandle",
                    false, loader);
            hooks.add(module.hook(method(handle, "onDraw", void.class, android.graphics.Canvas.class))
                    .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                View view = (View) chain.getThisObject();
                if (holdsQuickSwitchBottom() && view.getDisplay() != null
                        && view.getDisplay().getDisplayId() == Display.DEFAULT_DISPLAY) return null;
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Native secondary navigation handle unavailable", unavailable);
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
        appPaint = null;
        view.setTransitionAlpha(panelAdjustedAlpha(alpha));
        registerPreviewToneReceiver(view.getContext());
        view.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (v == handle.get() && launch != null && (r - l != oldR - oldL || b - t != oldB - oldT))
                launch.cacheQuickSwitchFrame();
        });
        registerScreenOnObserver(view);
        view.post(() -> {
            if (view == handle.get() && launch != null) launch.cacheQuickSwitchFrame();
        });
    }

    private void registerPreviewToneReceiver(android.content.Context context) {
        if (registeredPreviewToneReceiver) return;
        try {
            context.getApplicationContext().registerReceiver(new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context receiverContext, android.content.Intent intent) {
                    if (launch == null || !"com.android.launcher".equals(getSentFromPackage())) return;
                    if (NavigationQuickSwitchPreview.HANDOFF.equals(intent.getAction())) {
                        int taskId = intent.getIntExtra("task_id", -1);
                        if (taskId >= 0) launch.rememberPreviewTone(taskId, intent.getBooleanExtra("light", false));
                    } else if (NavigationQuickSwitchPreview.RESTING_LAYER.equals(intent.getAction())) {
                        launch.rememberOverviewRestingCopy(intent.getParcelableExtra("layer", SurfaceControl.class),
                                intent.getLongExtra("created", 0));
                    } else if (NavigationQuickSwitchHandle.ACTION.equals(intent.getAction()) && quickSwitchBottom != null) {
                        if (intent.getBooleanExtra("cancelled", false)) quickSwitchBottom.cancel(intent.getLongExtra("gesture", -1));
                        else if (optimizeTransitions.getAsBoolean()) quickSwitchBottom.update(
                                intent.getLongExtra("gesture", -1), intent.getBooleanExtra("begin", false),
                                intent.getIntExtra("rotation", -1));
                    }
                }
            }, navigationPreviewIntents(),
                    NavigationQuickSwitchPreview.HANDOFF_PERMISSION, ui, android.content.Context.RECEIVER_EXPORTED);
            registeredPreviewToneReceiver = true;
        } catch (RuntimeException | LinkageError unsupported) {
            // Task metadata and the normal SystemUI callbacks still supply the appearance.
        }
    }

    private static android.content.IntentFilter navigationPreviewIntents() {
        var filter = new android.content.IntentFilter(NavigationQuickSwitchPreview.HANDOFF);
        filter.addAction(NavigationQuickSwitchPreview.RESTING_LAYER);
        filter.addAction(NavigationQuickSwitchHandle.ACTION);
        return filter;
    }

    private boolean requested() { return enabled.getAsBoolean() && overviewRequested && !locked; }

    private boolean canDefer() {
        View view = handle.get();
        return requested() && carriedByApp && view != null && view.isAttachedToWindow();
    }

    private void updateRequest(boolean requested) {
        if (locked && requested) return;
        if (overviewRequested == requested) return;
        if (!requested) overviewClosedAt = SystemClock.uptimeMillis();
        overviewRequested = requested;
        if (requested) ui.post(() -> {
            if (pendingHomeDetach != null && !pendingHomeDetach.token.equals(nativeRecentsFromApp))
                prepareToRestore(takeHomeDetach().detach);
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
            if (!sampling || wasCarried) nativeNavigationRestored = false;
            ui.removeCallbacks(completeNativeNavigationRestore);
            if (sampling && !carriedByApp && !nativeNavigationRestored) {
                // WindowManager sends this callback before submitting the reparent.
                ui.postDelayed(completeNativeNavigationRestore, RESTORE_GRACE_MS);
            }
            traceHandoff(sampling ? "restored surface" : "carried surface");
            if (wasCarried != carriedByApp) {
                if (!carriedByApp) keepActiveAppearance();
                else invalidateAppearance();
            }
            if (launch != null) {
                if (!sampling && !wasCarried && carriedByApp) launch.deferToNative();
                else launch.visibilityChanged();
            }
            if (pendingHomeDetach != null && (sampling || !wasCarried)) takeHomeDetach();
            if (sampling && atHome) confirmHomeFocus();
            if (sampling && phase == Phase.WAITING_FOR_RESTORE) {
                ui.removeCallbacks(reveal);
                ui.postDelayed(reveal, RESTORE_GRACE_MS);
            }
            if (!sampling && carriedByApp && nativeRecentsFromApp != null && phase == Phase.IDLE && !launching)
                animate(idleAlpha(), 0, null);
            else updateIdleAlpha();
        });
    }

    private final Runnable completeNativeNavigationRestore = () -> {
        if (carriedByApp) return;
        nativeNavigationRestored = true;
        View view = handle.get();
        if (view != null) view.invalidate();
        if (launch != null) launch.navigationSurfaceRestored();
        if (quickSwitchBottom != null) quickSwitchBottom.nativeRestored();
    };

    void refresh() { ui.post(this::refreshOnUi); }

    void refreshPanelVisibility() {
        ui.post(() -> {
            updateIdleAlpha();
            applyAlpha(alpha);
        });
    }

    private void refreshOnUi() {
        if (!optimizeTransitions.getAsBoolean() && quickSwitchBottom != null) quickSwitchBottom.clear();
        if (homeTask != null) homeTask.setEnabled(hideHome.getAsBoolean() || optimizeTransitions.getAsBoolean());
        if (launch != null) {
            if (!optimizeTransitions.getAsBoolean() || locked) {
                launch.cancel();
                appPaint = null;
                clearDesktopDeparture();
                if (activeAppearanceUntil != 0 || handoffTone != null) {
                    activeAppearanceUntil = 0;
                    ui.removeCallbacks(releaseActiveAppearance);
                    clearHandoffTone();
                    invalidateAppearance();
                }
            } else launch.cacheQuickSwitchFrame();
        }
        if (!hideHome.getAsBoolean()) {
            clearAppHandoff();
            sleepingFromHiddenHome = false;
            unlocking = false;
            unlockTransition = null;
            unlockToHome = false;
            clearDesktopDeparture();
        }
        if (pendingHomeDetach != null && (!hideHome.getAsBoolean() || locked)) takeHomeDetach().detach.run();
        if (homeHandoff != null && (!hideHome.getAsBoolean() || locked)) endHomeHandoff();
        if (!requested()) exitOverview();
        else if (phase == Phase.OVERVIEW) animate(iosStyle.getAsBoolean() ? 0f : 1f, FADE_IN_MS, null);
        updateIdleAlpha();
        if (lockscreenWindow != null) lockscreenWindow.refresh();
    }

    private float idleAlpha() {
        boolean carryingFromApp = carriedByApp && nativeRecentsFromApp != null;
        boolean hidden = hideHome.getAsBoolean() && NavigationHandleVisibility.hideAtRest(
                !carryingFromApp && !appHandoff && (atHome || desktopDeparture), homeHandoff != null,
                overviewRequested, enabled.getAsBoolean() && iosStyle.getAsBoolean(), carriedByApp, targetAlpha == 0f);
        float panel = hideControlCenter.getAsBoolean() ? 0f : panelAlpha();
        boolean lockscreenSuppressed = sleepingFromHiddenHome && hideHome.getAsBoolean()
                || lockscreenWindow != null && lockscreenWindow.suppressesHandle();
        return NavigationHandleVisibility.restingAlpha(locked, lockscreenSuppressed, unlocking, imeVisible, hidden, panel);
    }

    private void updateIdleAlpha() {
        float target = idleAlpha();
        if (phase != Phase.IDLE || launching || target == targetAlpha) return;
        long duration = FADE_IN_MS;
        if (locked || unlocking) duration = 0;
        else if (hideHome.getAsBoolean() && (atHome || desktopDeparture) && !overviewRequested
                && !carriedByApp && !imeVisible) {
            duration = NavigationHandleVisibility.panelFadeDuration(alpha, target);
        }
        animate(target, duration, null);
    }

    private boolean prepareHomeHandoff(IBinder token, long order) {
        // Order requests before they cross executors. A late callback can refer
        // to an earlier animation even while Shell is playing a new transition.
        if (order < launchOrder || order < homeCommitOrder) return false;
        homeCommitOrder = order;
        traceHandoff("committed Home");
        rememberHomeHandoff(token);
        clearDesktopDeparture();
        clearAppHandoff();
        phase = Phase.IDLE;
        ui.removeCallbacks(reveal);
        // The native detach can make the bottom surface visible before the focused task changes.
        animate(idleAlpha(), 0, null);
        resumeNative();
        return true;
    }

    private void afterHiddenHomeFrame(Runnable restore) {
        View view = handle.get();
        if (alpha != 0f || view == null || view.getWindowVisibility() != View.VISIBLE) {
            restore.run();
            return;
        }
        var root = view.getRootSurfaceControl();
        if (root == null) {
            restore.run();
            return;
        }
        Runnable once = new Runnable() {
            private boolean finished;

            @Override public void run() {
                if (finished) return;
                finished = true;
                ui.removeCallbacks(this);
                restore.run();
            }
        };
        try (var transaction = new SurfaceControl.Transaction()) {
            transaction.addTransactionCommittedListener(ui::post, once::run);
            if (root.applyTransactionOnDraw(transaction)) {
                ui.postDelayed(once, HOME_FRAME_TIMEOUT_MS);
                view.getRootView().invalidate();
                return;
            }
        } catch (RuntimeException | LinkageError unavailable) {
            // A missing draw transaction falls back to the native completion.
        }
        once.run();
    }

    boolean startNativeRecents(IBinder token, long order, boolean fromApp, float tone) {
        if (supersededByHome(order)) return false;
        clearHandoffTone();
        nativeRecentsFromApp = null;
        carriedAppTone = Float.NaN;
        if (!fromApp) return false;
        if (!optimizeTransitions.getAsBoolean() || locked || unlocking || imeVisible) return false;
        nativeRecentsFromApp = token;
        nativeRecentsOrder = order;
        carriedAppTone = tone;
        // This gesture is leaving an app, so an older Home commitment no longer owns the handle.
        if (homeHandoff != null && !token.equals(homeHandoff)) endHomeHandoff();
        else updateIdleAlpha();
        if (Float.isFinite(tone)) invalidateAppearance();
        return true;
    }

    private void preserveReturningAppTone(IBinder token) {
        if (!token.equals(nativeRecentsFromApp) || launching || !Float.isFinite(carriedAppTone) || handoffTone != null
                || !canHoldAppTone()) return;
        holdAppTone(carriedAppTone, -1, null, 0);
        traceHandoff("kept returning app tone");
    }

    private boolean canHoldAppTone() {
        return hasTransitionAppearanceEnabled() && !unlocking && !imeVisible;
    }

    private void holdAppTone(float intensity, int taskId, ComponentName activity, long settleGraceMs) {
        // The native sampler can still be reading the Launcher while the app takes over.
        long now = SystemClock.uptimeMillis();
        handoffTone = new NavigationAppearance.HandoffTone(intensity, now + settleGraceMs,
                now + TONE_HANDOFF_TIMEOUT_MS);
        handoffTaskId = taskId;
        handoffActivity = activity;
        handoffAt = now;
        navigationSample = null;
        ui.removeCallbacks(releaseHandoffTone);
        ui.postAtTime(releaseHandoffTone, handoffTone.expiresAt);
        keepActiveAppearance();
        invalidateAppearance();
    }

    private void clearHandoffTone() {
        handoffTone = null;
        handoffActivity = null;
        navigationSample = null;
        ui.removeCallbacks(releaseHandoffTone);
    }

    void finishNativeRecents(IBinder token) {
        if (pendingHomeDetach != null && token.equals(pendingHomeDetach.token)) takeHomeDetach();
        if (!token.equals(nativeRecentsFromApp)) return;
        nativeRecentsFromApp = null;
        carriedAppTone = Float.NaN;
        invalidateAppearance();
        updateIdleAlpha();
    }

    boolean holdsQuickSwitchBottom() { return quickSwitchBottom != null && quickSwitchBottom.holding(); }

    void settleQuickSwitchBottom() { if (quickSwitchBottom != null) quickSwitchBottom.settled(); }

    void rotateQuickSwitchBottom() { if (quickSwitchBottom != null) quickSwitchBottom.rotating(); }

    boolean navSurfaceCarried() { return carriedByApp; }

    void refreshQuickSwitchPaint() { applyAlpha(alpha); }

    private void finishRecentsWithoutHome(IBinder token, boolean toLauncher) {
        if (pendingHomeDetach != null && token.equals(pendingHomeDetach.token)) takeHomeDetach();
        // Cleanup or a duplicate finish from the interrupted gesture cannot undo a committed Home.
        if (!toLauncher && homeHandoff == null && token.equals(nativeRecentsFromApp)
                && !supersededByHome(nativeRecentsOrder)) prepareAppHandoff();
    }

    private void rememberHomeHandoff(IBinder token) {
        homeHandoff = token;
        ui.removeCallbacks(expireHomeHandoff);
        ui.postDelayed(expireHomeHandoff, HOME_HANDOFF_TIMEOUT_MS);
    }

    private void confirmHomeFocus() {
        if (homeHandoff == null) return;
        ui.removeCallbacks(expireHomeHandoff);
        ui.postDelayed(expireHomeHandoff, FOCUS_STABLE_MS);
    }

    private void prepareAppHandoff() {
        if (!hideHome.getAsBoolean() || locked || unlocking) return;
        // Recents has selected the app, but the focus query may still see Launcher until finish applies.
        appHandoff = true;
        clearDesktopDeparture();
        ui.removeCallbacks(expireAppHandoff);
        ui.postDelayed(expireAppHandoff, HOME_HANDOFF_TIMEOUT_MS);
        traceHandoff("committed app");
        keepActiveAppearance();
        updateIdleAlpha();
    }

    private void clearAppHandoff() {
        if (!appHandoff) return;
        appHandoff = false;
        ui.removeCallbacks(expireAppHandoff);
        updateIdleAlpha();
    }

    private void scheduleHomeDetach(IBinder token, long order, Runnable detach) {
        // ColorOS asks to detach when the Home gesture is committed, before the app stops moving.
        pendingHomeDetach = new HomeDetach(token, order, detach);
        ui.removeCallbacks(finishPendingHomeDetach);
        // Launcher can reverse the same Recents gesture several times without
        // starting a new Shell transition. Its finish, not this early detach,
        // determines whether the carried surface returns to a hidden desktop.
        if (token.equals(nativeRecentsFromApp)) return;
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
        if (pending.token.equals(nativeRecentsFromApp)) {
            pendingHomeDetach = pending;
            return;
        }
        if (requested()) prepareToRestore(pending.detach);
        else {
            if (hideHome.getAsBoolean() && !locked) prepareHomeHandoff(pending.token, pending.order);
            pending.detach.run();
        }
    }

    private void endHomeHandoff() {
        homeHandoff = null;
        ui.removeCallbacks(expireHomeHandoff);
        updateIdleAlpha();
    }

    private void traceHandoff(String stage) {
        if (Log.isLoggable(NativeNavigationLaunch.TRACE, Log.DEBUG))
            Log.d(NativeNavigationLaunch.TRACE, stage + " carried=" + carriedByApp + " home=" + atHome
                    + " recentsFromApp=" + (nativeRecentsFromApp != null) + " alpha=" + alpha);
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
        if (!iosStyle.getAsBoolean()) {
            if (launch != null && launch.handoffOverviewRestingCopy(() -> animate(1f, 0, null))) return;
            if (launch != null) launch.releaseOverviewRestingCopy();
            animate(1f, FADE_IN_MS, null);
        }
    }

    private void exitOverview() {
        if (phase == Phase.IDLE) return;
        phase = Phase.IDLE;
        ui.removeCallbacks(reveal);
        resumeNative();
        if (!launching) animate(idleAlpha(), locked || !enabled.getAsBoolean() ? 0 : FADE_IN_MS, null);
    }

    View launchHandle(boolean opening, boolean replacing) {
        View view = handle.get();
        return optimizeTransitions.getAsBoolean() && (replacing ? canKeepLaunch() : canDrawLaunch(opening))
                && view != null && view.isAttachedToWindow()
                && view.getWidth() > 0 && view.getHeight() > 0 ? view : null;
    }

    void traceLaunchHandle() {
        if (!Log.isLoggable(NativeNavigationLaunch.TRACE, Log.DEBUG)) return;
        View view = handle.get();
        Log.d(NativeNavigationLaunch.TRACE, "handle navigationRequested=" + navigationRequested + " locked=" + locked
                + " unlocking=" + unlocking + " carried=" + carriedByApp + " ime=" + imeVisible
                + " home=" + atHome + " shown=" + (view != null && view.isShown())
                + " windowVisible=" + (view != null && view.getWindowVisibility() == View.VISIBLE));
    }

    boolean canDrawLaunch(boolean opening) {
        // An interrupted Home gesture can still own the normal nav window when
        // the app's opening leash is ready to take over.
        return !locked && !unlocking && (opening || !carriedByApp) && !imeVisible
                && (navigationRequested || SystemClock.uptimeMillis() - navigationHiddenAt < NAV_REQUEST_GRACE_MS);
    }

    boolean canKeepLaunch() {
        return !locked && !unlocking && !imeVisible;
    }

    boolean canDrawFlatLaunch() { return !carriedByApp; }

    boolean isDirectAppSwitch() { return !overviewRequested && phase == Phase.IDLE; }

    boolean canStageQuickSwitch() { return !locked && !overviewRequested; }

    NavigationTransitionMotion.Kind openingMotion() {
        return overviewRequested || overviewClosedAt != 0 && SystemClock.uptimeMillis() - overviewClosedAt < 220
                ? NavigationTransitionMotion.Kind.OPEN_RECENTS : NavigationTransitionMotion.Kind.OPEN_HOME;
    }

    boolean tracksUnlockDestination() { return hideHome.getAsBoolean(); }

    boolean isNativeNavigationRestored() { return !carriedByApp && nativeNavigationRestored; }

    boolean isRestingHandleVisible() { return alpha > 0f; }

    boolean isHandleSamplingStable(View view) {
        return view == handle.get() && isNativeNavigationRestored() && !locked && !unlocking
                && !launching && !overviewRequested && phase == Phase.IDLE && !imeVisible
                && !notificationFlag && !controlsFlag && alpha > 0f;
    }

    View renderedHandle() { return handle.get(); }

    float nativeHandleTone() { return nativeHandleTone; }

    void observeRenderedHandleTone(View view, float intensity) {
        if (!Float.isFinite(intensity) || !hasTransitionAppearanceEnabled() || !isHandleSamplingStable(view)
                || nativeRecentsFromApp != null || !canAttributeTone()) return;
        if (appPaint == null || appPaint.owner != focusedWindow || appPaint.intensity != intensity)
            appPaint = new AppPaint(focusedWindow, intensity);
    }

    float departureTone(int taskId, ComponentName activity) {
        var painted = appPaint;
        if (painted == null || !painted.owner.matchesTask(taskId, activity) || imeVisible || locked
                || focusedWindow == null) return Float.NaN;
        boolean stillFocused = focusedWindow.matchesTask(taskId, activity);
        boolean justLeftForHome = focusedWindow.home()
                && SystemClock.uptimeMillis() - focusedWindowSince <= ACTIVE_PAINT_HANDOFF_MS;
        return stillFocused || justLeftForHome ? painted.intensity : Float.NaN;
    }

    long nextTransitionOrder() { return transitionOrder.incrementAndGet(); }

    boolean supersededByHome(long order) { return hideHome.getAsBoolean() && order < homeCommitOrder; }

    float beginLaunch(long order) {
        launching = true;
        launchOrder = order;
        resetToneEvidence();
        clearHandoffTone();
        phase = Phase.IDLE;
        invalidateAppearance();
        ui.removeCallbacks(reveal);
        resumeNative();
        animate(alpha, 0, null);
        return alpha;
    }

    void launchFrame(float value) {
        if (launching && !supersededByHome(launchOrder)) applyAlpha(value);
    }

    boolean endLaunch(IBinder token, long order, Boolean home, float carryAlpha, float intensity, int taskId,
                      ComponentName activity) {
        if (!launching || order != launchOrder) return false;
        launching = false;
        if (supersededByHome(order)) {
            traceHandoff("finished launch superseded by Home");
            return false;
        }
        clearDesktopDeparture();
        if (home != null && !locked) {
            atHome = home;
            if (!home) {
                prepareAppHandoff();
                if (homeHandoff != null) endHomeHandoff();
            } else {
                if (hideHome.getAsBoolean()) {
                    homeCommitOrder = order;
                    rememberHomeHandoff(token);
                }
                clearAppHandoff();
                if (!carriedByApp) confirmHomeFocus();
            }
        }
        float next = Float.isFinite(carryAlpha) && carriedByApp && !locked && !imeVisible ? carryAlpha : idleAlpha();
        if (Boolean.FALSE.equals(home) && Float.isFinite(intensity) && canHoldAppTone()) {
            holdAppTone(intensity, taskId, activity, OPENING_TONE_SETTLE_GRACE_MS);
            traceHandoff("kept opening app tone");
        } else if (next > 0f) keepActiveAppearance();
        animate(next, 0, null);
        return true;
    }

    void finishHomeWithoutLaunch(IBinder token, long order) {
        if (hideHome.getAsBoolean() && !locked && !unlocking && (!atHome || appHandoff))
            prepareHomeHandoff(token, order);
    }

    boolean hasActiveAppearance(View view) {
        return view == handle.get() && hasTransitionAppearanceEnabled()
                && (launching || carriedByApp || SystemClock.uptimeMillis() < activeAppearanceUntil
                || handoffTone != null && !imeVisible && !notificationFlag && !controlsFlag);
    }

    float handleToneIntensity(View view, float nativeIntensity) {
        // Launcher can report its wallpaper tone throughout a continuous Home reversal.
        // The real bar is still attached to the app for the lifetime of this gesture.
        if (carriedByApp && Float.isFinite(carriedAppTone) && !imeVisible && hasActiveAppearance(view))
            return carriedAppTone;
        var handoff = handoffTone;
        if (handoff != null && !imeVisible && !notificationFlag && !controlsFlag && hasActiveAppearance(view)) {
            long now = SystemClock.uptimeMillis();
            boolean knownOwner = handoffActivity != null && canAttributeTone()
                    && now - toneOwnerSince() >= FOCUS_STABLE_MS;
            boolean confirmedOwner = knownOwner && focusedWindow.matchesTask(handoffTaskId, handoffActivity);
            if (knownOwner && !confirmedOwner) {
                clearHandoffTone();
                traceHandoff("app tone released to a different task");
                return nativeIntensity;
            }
            if (confirmedOwner && !handoffActivity.equals(focusedWindow.activity())) {
                // A splash and the app's content can be separate activities in the same task.
                handoffActivity = focusedWindow.activity();
                traceHandoff("kept app tone across same-task window handoff");
            }
            boolean compatibleOwner = handoffActivity == null || confirmedOwner
                    || focusedWindow == null && (navigationPackage == null
                    || handoffActivity.getPackageName().equals(navigationPackage));
            boolean restored = compatibleOwner && isNativeNavigationRestored() && nativeRecentsFromApp == null;
            if (!Float.isFinite(handoff.correction)) {
                var sample = navigationSample;
                boolean matchesSample = confirmedOwner && sample != null && sample.ownerSince == toneOwnerSince()
                        && nativeIntensity == (sample.light ? 1f : 0f);
                long required = matchesSample && nativeIntensity != handoff.intensity
                        ? SAMPLED_TONE_STABLE_MS : FOCUS_STABLE_MS;
                float settled = handoff.stableTarget(nativeIntensity, now, restored, confirmedOwner, required);
                if (settled == handoff.intensity) {
                    clearHandoffTone();
                    traceHandoff("app tone matched stable native sample");
                    return nativeIntensity;
                }
                if (Float.isFinite(settled) && now + TONE_RELEASE_MS < handoff.expiresAt) {
                    handoff.correction = settled;
                    handoff.correctionAt = now;
                    traceHandoff("app tone fading to target lightBackground=" + (settled == 1f)
                            + " sampled=" + matchesSample);
                }
            }
            float held = handoff.intensity;
            if (Float.isFinite(handoff.correction)) {
                long fadeRemaining = handoff.correctionAt + TONE_RELEASE_MS - now;
                if (fadeRemaining > 0) {
                    view.postInvalidateOnAnimation();
                    return NavigationAppearance.blendHandoffTone(held, handoff.correction,
                            fadeRemaining / (float) TONE_RELEASE_MS);
                }
                held = handoff.correction;
                if (restored && held == nativeIntensity) {
                    clearHandoffTone();
                    return nativeIntensity;
                }
            }
            long remaining = handoff.expiresAt - now;
            if (remaining > TONE_RELEASE_MS)
                view.postInvalidateDelayed(Math.min(FOCUS_STABLE_MS, remaining - TONE_RELEASE_MS));
            else view.postInvalidateOnAnimation();
            return NavigationAppearance.blendHandoffTone(held, nativeIntensity,
                    remaining / (float) TONE_RELEASE_MS);
        }
        return nativeIntensity;
    }

    void observeHandleIntensity(View view, float intensity) {
        if (view != handle.get()) return;
        nativeHandleTone = Float.isFinite(intensity) ? Math.clamp(intensity, 0f, 1f) : Float.NaN;
        long now = SystemClock.uptimeMillis();
        if (launch == null || launching || !isNativeNavigationRestored()
                || handoffTone != null || !canAttributeTone() || now < activeAppearanceUntil
                || now - toneOwnerSince() < FOCUS_STABLE_MS || intensity != 0f && intensity != 1f) {
            restingIntensity = Float.NaN;
            return;
        }
        if (restingIntensity != intensity) {
            restingIntensity = intensity;
            restingIntensitySince = now;
            view.postInvalidateDelayed(FOCUS_STABLE_MS);
        } else if (now - restingIntensitySince >= FOCUS_STABLE_MS) {
            launch.rememberSettledTone(focusedWindow.taskId(), focusedWindow.activity(), intensity == 1f);
        }
    }

    private void invalidateAppearance() {
        View view = handle.get();
        if (view != null) view.invalidate();
    }

    private void keepActiveAppearance() {
        View view = handle.get();
        if (view == null || !hasTransitionAppearanceEnabled() || brightenHandle == null) return;
        try { brightenHandle.invoke(view); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return; }
        activeAppearanceUntil = SystemClock.uptimeMillis() + ACTIVE_PAINT_HANDOFF_MS;
        ui.removeCallbacks(releaseActiveAppearance);
        ui.postDelayed(releaseActiveAppearance, ACTIVE_PAINT_HANDOFF_MS);
        view.invalidate();
    }

    private boolean hasTransitionAppearanceEnabled() {
        return !locked && optimizeTransitions.getAsBoolean();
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
        if (view != null && view.isAttachedToWindow()) view.setTransitionAlpha(panelAdjustedAlpha(value));
    }

    private float panelAdjustedAlpha(float value) {
        if (quickSwitchBottom != null && quickSwitchBottom.masksNativeHandle()) return 0f;
        return hideControlCenter.getAsBoolean() ? value * (1f - panelAlpha()) : value;
    }

    private float panelAlpha() {
        return NavigationHandleVisibility.panelAlpha(notificationFraction, controlsFraction, notificationFlag, controlsFlag);
    }
}
