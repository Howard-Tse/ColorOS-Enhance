package dev.howard.colorosenhance.navigation;

import android.animation.ValueAnimator;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.View;
import android.view.animation.LinearInterpolator;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.navigation.NavigationAppearance.OpeningTone;
import dev.howard.colorosenhance.navigation.NavigationAppearance.ToneSource;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.field;
import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;
import static dev.howard.colorosenhance.navigation.NavigationTransitionMotion.Kind;

/** A temporary copy of the handle on the opening task's real animation leash. */
final class NativeNavigationLaunch {
    static final String TRACE = "COSNavTransition";
    private static final DiagnosticPoint POINT = DiagnosticPoint.NAVIGATION_TRANSITION;
    private static final long OPEN_FADE_MS = 290, CLOSE_FADE_MS = 520, FINISH_TIMEOUT_MS = 2000;
    private static final long START_RETRY_MS = 160, INTERRUPTED_HANDOFF_MS = 420;
    private static final long EARLY_TONE_MS = 100, TONE_FADE_MS = 110;
    private static final long[] OPENING_FOOTER_DELAYS_MS = {16, 105, 245};
    private static final long OPENING_FOOTER_MAX_AGE_MS = 380;
    private static final int TONE_FADE_STEPS = 5;
    private static final int OPEN = 1, TO_FRONT = 3, CHANGE = 6, KEYGUARD_GOING_AWAY = 7, PREPARE_BACK = 13;
    private static final int COLOR_OS_RECENTS = 1021;
    private static final int STANDARD = 1, HOME = 2, FULLSCREEN = 1;
    private static final int KEYGUARD_GOING_AWAY_FLAG = 1 << 8;
    // WindowManager transition flags: locked, recents, keyguard transitions,
    // invisible/rotation. Recents already moves the real navigation surface.
    private static final int SKIP_TRANSITION_FLAGS = 0x7fe0;
    // TransitionInfo change flags: display or IME changes, and unsafe/open-behind app targets.
    private static final int DISPLAY_CHANGE = 1 << 5;
    private static final int IME_OR_OTHER_SYSTEM_WINDOW = (1 << 8) | (1 << 11);
    private static final int SKIP_APP_FLAGS = (1 << 2) | (1 << 15) | (1 << 18) | (1 << 19);
    private static final int BACK_GESTURE_ANIMATED = 1 << 17;
    private static final int MOVED_TO_TOP = 1 << 20;

    private final NavigationFollowModule module;
    private final NativeNavigationOverview overview;
    private final BooleanSupplier enabled;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Method type, infoFlags, changes, mode, flags, taskInfo, leash, bounds, startBounds, startRotation, endRotation;
    private final Method fixedRotation, changeStartDisplay, changeEndDisplay, taskWindowRotation;
    private final Field windowConfiguration;
    private final Method activityType, windowingMode, setBuffer, bufferLayer, containerLayer, setSkipScreenshot;
    private final Field display, taskConfiguration;
    private final Method sameSurface, getViewRoot, getRootSurface;
    private final Method burnInTranslation;
    private final NavigationCardCrop.Transport cropTransport;
    private final LauncherSwitchOptions launcherSwitchOptions;
    private NavigationCardCrop geometry;
    private final Set<Object> registeredShells = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private Launch active;
    private final ArrayList<Launch> departing = new ArrayList<>();
    private Launch handingToRecents;
    private Launch awaitingBarRestore;
    private final Runnable restoreTimeout = this::navigationSurfaceRestored;
    private final Object switchFrameLock = new Object();
    private SwitchFrame quickSwitchFrame;
    private final LruCache<String, Boolean> settledActivityTones = new LruCache<>(64);
    private final LruCache<Integer, PreviewTone> previewTones = new LruCache<>(12);
    private final LruCache<String, PreviewTone> snapshotTones = new LruCache<>(12);
    private final NavigationLaunchFooterTone.WarmCache warmFooters = new NavigationLaunchFooterTone.WarmCache();
    private final Set<String> pendingSnapshots = ConcurrentHashMap.newKeySet();
    private final NavigationTaskSnapshotTone snapshots;
    private final NavigationLaunchFooterTone launchFooter;
    private volatile IBinder recentsOwner;
    private volatile int recentsStartRotation = -1;
    private long recentsStartedAt;
    private SurfaceControl overviewRestingCopy;
    private Start waiting;
    private Handoff interrupted;
    private boolean failureReported;

    private record Target(SurfaceControl leash, CardAttachment attachment, Rect bounds, int taskId,
                          ComponentName activity, Boolean taskTone, boolean opening, boolean preview, boolean resuming,
                          boolean quickSwitch, int taskNight, int rotation, NavigationTransitionEdge edge,
                          boolean reorients, long order) {
        SurfaceControl parent() { return attachment == null ? leash : attachment.anchor.layer; }

        boolean returnsFrom(Target previous) { return !opening && previous.opening && taskId == previous.taskId; }

        boolean reverses(Target previous) {
            return taskId == previous.taskId && opening != previous.opening && !quickSwitch && !previous.quickSwitch;
        }

        boolean opensWhileClosing(Target previous) {
            return opening && !previous.opening && !previous.preview && taskId != previous.taskId;
        }

        boolean sharesAnchor(Target other) {
            return attachment != null && other.attachment != null && attachment.anchor == other.attachment.anchor;
        }
    }

    private static final class CardAnchor {
        final SurfaceControl layer;
        private int owners = 1;

        CardAnchor(SurfaceControl layer) { this.layer = layer; }

        synchronized boolean retain() {
            if (owners == 0 || !layer.isValid()) return false;
            owners++;
            return true;
        }

        synchronized boolean release() { return --owners == 0; }
    }

    private static final class CardAttachment {
        final CardAnchor anchor;
        final NavigationCardCrop.Registration registration;
        final SurfaceControl flat;
        SurfaceControl flatBuffer;
        final boolean geometric;
        private volatile StagedHandle stagedHandle;
        private boolean retired;

        CardAttachment(CardAnchor anchor, NavigationCardCrop.Registration registration, SurfaceControl flat,
                       boolean geometric) {
            this.anchor = anchor;
            this.registration = registration;
            this.flat = flat;
            this.geometric = geometric;
        }

        synchronized boolean retire() {
            if (retired) return false;
            retired = true;
            if (registration != null) registration.clear();
            return anchor.release();
        }

        synchronized boolean isRetired() { return retired; }

        synchronized StagedHandle takeStagedHandle() {
            StagedHandle layer = stagedHandle;
            stagedHandle = null;
            return layer;
        }
    }
    private record Start(IBinder token, Target target, long deadline) { }
    private record RecentsStart(RunningTaskInfo outgoing, long order) { }
    private record Handoff(int taskId, float alpha, long expires) { }
    private record PreviewTone(boolean light, long expires, int nightMode) { }
    private record HandleFrame(Rect view, Rect buffer, boolean resting, NavigationTransitionEdge edge,
                               int sourceWidth, int sourceHeight) {
        float lengthScale() { return (edge.vertical() ? view.height() : view.width()) / (float) sourceWidth; }
    }
    private record StagedHandle(SurfaceControl layer, HandleFrame frame, OpeningTone tone, float intensity) { }
    private record SwitchFrame(HandleFrame frame, Point display, Bitmap current, Bitmap forLight, Bitmap forDark,
                               float currentIntensity) {
        Bitmap bitmap(Boolean light) {
            Bitmap selected = light == null ? current : light ? forLight : forDark;
            return selected == null ? current : selected;
        }

        void recycle() {
            current.recycle();
            if (forLight != null) forLight.recycle();
            if (forDark != null) forDark.recycle();
        }
    }

    private record LauncherSwitchOptions(Method onInfo, Method onChange, Method packageName, Method type,
                                         Method enter, Method exit) {
        static LauncherSwitchOptions resolve(ClassLoader loader, Class<?> info, Class<?> change)
                throws ReflectiveOperationException {
            Class<?> options = Class.forName(info.getName() + "$AnimationOptions", false, loader);
            return new LauncherSwitchOptions(optional(info, options), optional(change, options),
                    method(options, "getPackageName", String.class), method(options, "getType", int.class),
                    method(options, "getEnterResId", int.class), method(options, "getExitResId", int.class));
        }

        private static Method optional(Class<?> owner, Class<?> options) {
            try { return method(owner, "getAnimationOptions", options); }
            catch (NoSuchMethodException unavailable) { return null; }
        }

        boolean isInstantLauncherSwitch(Object info, List<?> changes) throws ReflectiveOperationException {
            if (onInfo != null && matches(onInfo.invoke(info))) return true;
            if (onChange != null) {
                for (Object change : changes) {
                    if (matches(onChange.invoke(change))) return true;
                }
            }
            return false;
        }

        private boolean matches(Object options) throws ReflectiveOperationException {
            return options != null && "com.android.launcher".equals(packageName.invoke(options))
                    && (int) type.invoke(options) == 1
                    && (int) enter.invoke(options) == 0 && (int) exit.invoke(options) == 0;
        }
    }

    private static final class Launch {
        IBinder token;
        final SurfaceControl layer;
        final Target target;
        final float flatAlpha, movingStart;
        final boolean fromQuickSwitch;
        boolean usingFlatCopy;
        final HandleFrame frame;
        OpeningTone tone;
        Boolean lastOpeningFooter;
        final int openingNight = nightMode();
        float drawnTone;
        final long startedAt = SystemClock.uptimeMillis();
        ValueAnimator toneFade;
        final ValueAnimator animation;
        Runnable timeout;
        float movingAlpha, flatGain = 1f, progress;
        int offsetX, offsetY;
        Boolean backCommitted;
        Launch(IBinder token, Target target, SurfaceControl layer, float flatAlpha, float movingStart,
               boolean fromQuickSwitch, HandleFrame frame, OpeningTone tone, float drawnTone,
               ValueAnimator animation) {
            this.token = token;
            this.target = target;
            this.layer = layer;
            this.flatAlpha = flatAlpha;
            this.movingStart = movingStart;
            this.fromQuickSwitch = fromQuickSwitch;
            this.frame = frame;
            this.tone = tone;
            this.drawnTone = drawnTone;
            movingAlpha = movingStart;
            this.animation = animation;
        }
    }

    private NativeNavigationLaunch(NavigationFollowModule module, ClassLoader loader,
                                   NativeNavigationOverview overview, BooleanSupplier enabled)
            throws ReflectiveOperationException {
        this.module = module;
        this.overview = overview;
        this.enabled = enabled;
        Class<?> info = Class.forName("android.window.TransitionInfo", false, loader);
        Class<?> change = Class.forName("android.window.TransitionInfo$Change", false, loader);
        Class<?> task = Class.forName("android.app.TaskInfo", false, loader);
        type = method(info, "getType", int.class);
        infoFlags = method(info, "getFlags", int.class);
        changes = method(info, "getChanges", List.class);
        mode = method(change, "getMode", int.class);
        flags = method(change, "getFlags", int.class);
        taskInfo = method(change, "getTaskInfo", RunningTaskInfo.class);
        leash = method(change, "getLeash", SurfaceControl.class);
        bounds = method(change, "getEndAbsBounds", Rect.class);
        startBounds = method(change, "getStartAbsBounds", Rect.class);
        startRotation = method(change, "getStartRotation", int.class);
        endRotation = method(change, "getEndRotation", int.class);
        fixedRotation = optionalIntMethod(change, "getEndFixedRotation");
        changeStartDisplay = optionalIntMethod(change, "getStartDisplayId");
        changeEndDisplay = optionalIntMethod(change, "getEndDisplayId");
        Field windowConfig = null;
        Method windowRotation = null;
        try {
            windowConfig = Configuration.class.getField("windowConfiguration");
            windowRotation = optionalIntMethod(windowConfig.getType(), "getRotation");
        } catch (NoSuchFieldException unavailable) { /* TransitionInfo still describes the display rotation. */ }
        windowConfiguration = windowConfig;
        taskWindowRotation = windowRotation;
        display = field(task, "displayId", int.class);
        Field configuration;
        try { configuration = field(task, "configuration", Configuration.class); }
        catch (NoSuchFieldException unavailable) { configuration = null; }
        taskConfiguration = configuration;
        NavigationTaskSnapshotTone reader;
        try { reader = new NavigationTaskSnapshotTone(loader); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { reader = null; }
        snapshots = reader;
        NavigationLaunchFooterTone footer;
        try { footer = new NavigationLaunchFooterTone(loader); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { footer = null; }
        launchFooter = footer;
        activityType = method(task, "getActivityType", int.class);
        windowingMode = method(task, "getWindowingMode", int.class);
        setBuffer = method(SurfaceControl.Transaction.class, "setBuffer", SurfaceControl.Transaction.class,
                SurfaceControl.class, HardwareBuffer.class);
        Method skipScreenshot;
        try {
            skipScreenshot = method(SurfaceControl.Transaction.class, "setSkipScreenshot",
                    SurfaceControl.Transaction.class, SurfaceControl.class, boolean.class);
        } catch (NoSuchMethodException unavailable) {
            skipScreenshot = null;
            module.log(Log.DEBUG, "COSNavigation", "App snapshot exclusion unavailable", unavailable);
        }
        setSkipScreenshot = skipScreenshot;
        bufferLayer = method(SurfaceControl.Builder.class, "setBLASTLayer", SurfaceControl.Builder.class);
        containerLayer = method(SurfaceControl.Builder.class, "setContainerLayer", SurfaceControl.Builder.class);
        Method identity;
        try { identity = method(SurfaceControl.class, "isSameSurface", boolean.class, SurfaceControl.class); }
        catch (NoSuchMethodException unavailable) { identity = null; }
        sameSurface = identity;
        Method viewRoot = null, rootSurface = null;
        try {
            Class<?> root = Class.forName("android.view.ViewRootImpl", false, loader);
            viewRoot = method(View.class, "getViewRootImpl", root);
            rootSurface = method(root, "getSurfaceControl", SurfaceControl.class);
        } catch (ClassNotFoundException | NoSuchMethodException unavailable) { }
        getViewRoot = viewRoot;
        getRootSurface = rootSurface;
        Method burnIn;
        try {
            Class<?> handle = Class.forName(
                    "com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle", false, loader);
            burnIn = method(handle, "getCurrentBurnInMove", float.class);
        } catch (ClassNotFoundException | NoSuchMethodException unavailable) { burnIn = null; }
        burnInTranslation = burnIn;
        NavigationCardCrop.Transport transport;
        try { transport = new NavigationCardCrop.Transport(loader); }
        catch (ReflectiveOperationException | LinkageError unsupported) { transport = null; }
        cropTransport = transport;
        LauncherSwitchOptions quickSwitch;
        try { quickSwitch = LauncherSwitchOptions.resolve(loader, info, change); }
        catch (ReflectiveOperationException | LinkageError unsupported) { quickSwitch = null; }
        launcherSwitchOptions = quickSwitch;
    }

    static NativeNavigationLaunch install(NavigationFollowModule module, ClassLoader loader, ArrayList<HookHandle> hooks,
            NativeNavigationOverview overview, BooleanSupplier enabled) {
        var installed = new ArrayList<HookHandle>();
        try {
            var launch = new NativeNavigationLaunch(module, loader, overview, enabled);
            Class<?> transitions = Class.forName("com.android.wm.shell.transition.Transitions", false, loader);
            Class<?> observer = Class.forName(transitions.getName() + "$TransitionObserver", false, loader);
            Method register = method(transitions, "registerObserver", void.class, observer);
            launch.geometry = NavigationCardCrop.install(module, loader, installed, false);
            launch.installBackResult(loader, installed);
            for (var constructor : transitions.getDeclaredConstructors()) {
                installed.add(module.hook(constructor).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    launch.register(loader, register, observer, chain.getThisObject());
                    return result;
                }));
            }
            hooks.addAll(installed);
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.INSTALLED);
            return launch;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            for (var hook : installed) hook.unhook();
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(POINT, unavailable);
            module.log(Log.DEBUG, "COSNavigation", "Shell app-launch transition unavailable", unavailable);
            return null;
        }
    }

    private void installBackResult(ClassLoader loader, ArrayList<HookHandle> installed) {
        try {
            Class<?> controller = Class.forName("com.android.wm.shell.back.BackAnimationController", false, loader);
            Class<?> info = Class.forName("android.window.BackNavigationInfo", false, loader);
            Field current = field(controller, "mBackNavigationInfo", info);
            Method backType = method(info, "getType", int.class);
            Method finish = method(controller, "finishBackNavigation", void.class, boolean.class);
            installed.add(module.hook(finish).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object navigation = current.get(chain.getThisObject());
                if (navigation != null && (int) backType.invoke(navigation) == 1) {
                    boolean committed = (boolean) chain.getArg(0);
                    ui.post(() -> {
                        if (active != null && active.target.preview) active.backCommitted = committed;
                        trace("back to home committed=" + committed);
                    });
                }
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.log(Log.DEBUG, "COSNavigation", "Predictive back outcome interface unavailable", unavailable);
        }
    }

    private void register(ClassLoader loader, Method register, Class<?> observer, Object shell)
            throws ReflectiveOperationException {
        if (registeredShells.contains(shell)) return;
        // These targets belong to this Shell executor. View and layer work stays on SystemUI's UI thread.
        Map<IBinder, Target> queued = new HashMap<>();
        Map<IBinder, RecentsStart> recents = new HashMap<>();
        var callback = Proxy.newProxyInstance(loader, new Class<?>[]{observer}, (proxy, call, args) -> {
            switch (call.getName()) {
                case "onTransitionReady" -> {
                    if (enabled.getAsBoolean() || overview.tracksUnlockDestination()) {
                        try {
                            IBinder token = (IBinder) args[0];
                            Object info = args[1];
                            int kind = (int) type.invoke(info), bits = (int) infoFlags.invoke(info);
                            if (overview.holdsQuickSwitchBottom() && defaultDisplayTurns(info))
                                ui.post(overview::rotateQuickSwitchBottom);
                            if (kind == KEYGUARD_GOING_AWAY || (bits & KEYGUARD_GOING_AWAY_FLAG) != 0) {
                                boolean toHome = opensHome(info);
                                ui.post(() -> overview.observeUnlockTransition(token, toHome));
                            } else if (!enabled.getAsBoolean()) {
                                return null;
                            } else if (kind == COLOR_OS_RECENTS) {
                                long order = overview.nextTransitionOrder();
                                recents.put(token, new RecentsStart(leavingFullscreenTask(info), order));
                            } else if (kind == PREPARE_BACK
                                    || (opening(kind) || closing(kind)) && (bits & SKIP_TRANSITION_FLAGS) == 0) {
                                long order = overview.nextTransitionOrder();
                                boolean instant = kind == TO_FRONT && launcherSwitchOptions != null
                                        && launcherSwitchOptions.isInstantLauncherSwitch(info, (List<?>) changes.invoke(info));
                                boolean fromRecents = kind == TO_FRONT && recentsOwner != null
                                        && overview.canStageQuickSwitch();
                                Kind openMotion = fromRecents || instant && overview.canStageQuickSwitch()
                                        ? Kind.QUICK_SWITCH : overview.openingMotion();
                                Target target = target(info, (SurfaceControl.Transaction) args[2], kind, queued.values(),
                                        openMotion, order);
                                trace("ready kind=" + kind + " flags=" + bits + " target=" + (target != null));
                                if (target != null) {
                                    queued.put(token, target);
                                    boolean quick = openMotion == Kind.QUICK_SWITCH;
                                    if (target.opening && target.attachment != null && (quick || target.attachment.geometric))
                                        stageCachedHandle(target, (SurfaceControl.Transaction) args[2], quick);
                                    if (kind == TO_FRONT && target.opening) {
                                        ui.post(() -> {
                                            if (!instant && quick && recentsOwner != null && overview.isDirectAppSwitch())
                                                requestStart(recentsOwner, target);
                                            else if (target.attachment != null && target.attachment.stagedHandle != null)
                                                requestStart(token, target);
                                        });
                                    } else if (target.opening && target.attachment != null
                                            && target.attachment.stagedHandle != null) {
                                        ui.post(() -> requestStart(token, target));
                                    }
                                }
                            }
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                            report(unavailable);
                        }
                    }
                }
                case "onTransitionStarting" -> {
                    IBinder token = (IBinder) args[0];
                    Target target = queued.get(token);
                    // Queue the first buffer with the start of the animation, before the compositor
                    // acknowledges Shell's start transaction.
                    if (target != null) ui.post(() -> requestStart(token, target));
                    RecentsStart start = recents.get(token);
                    if (start != null) ui.post(() -> startNativeRecents(token, start.outgoing, start.order));
                }
                case "onTransitionMerged" -> {
                    IBinder token = (IBinder) args[0];
                    Target target = queued.remove(token);
                    boolean wasRecents = recents.remove(token) != null;
                    IBinder playing = (IBinder) args[1];
                    ui.post(() -> {
                        overview.finishUnlockTransition(token, false);
                        if (wasRecents) finishNativeRecents(token);
                        clearWaiting(token, target);
                        for (Launch exit : departing)
                            if (exit.token.equals(token)) exit.token = playing;
                        // A new app leash can merge under the same running transition token.
                        if (target != null) requestStart(playing, target);
                        else if (active != null && active.token.equals(token)) finish(active, false);
                    });
                }
                case "onTransitionFinished" -> {
                    IBinder token = (IBinder) args[0];
                    Target target = queued.remove(token);
                    boolean wasRecents = recents.remove(token) != null;
                    boolean completed = !Boolean.TRUE.equals(args[1]);
                    boolean reversing = target != null
                            && queued.values().stream().anyMatch(next -> next.reverses(target));
                    // Shell reports completion immediately before applying the finish transaction.
                    ui.post(() -> {
                        overview.finishUnlockTransition(token, completed);
                        if (wasRecents) finishNativeRecents(token);
                        clearWaiting(token, null);
                        for (Launch exit : List.copyOf(departing))
                            if (exit.token.equals(token)) finishDeparting(exit);
                        Launch current = active;
                        if (target != null && (current == null || current.target != target)) retireAnchor(target);
                        if (current != null && current.token.equals(token)) {
                            if (reversing && current.target == target) awaitReversal(current, completed);
                            else finish(current, completed);
                        } else if (enabled.getAsBoolean() && current == null && waiting == null && completed && target != null
                                && !target.opening && !target.preview) overview.finishHomeWithoutLaunch(token, target.order);
                    });
                }
                case "hashCode" -> { return System.identityHashCode(proxy); }
                case "equals" -> { return proxy == args[0]; }
                case "toString" -> { return "GestureHandleLaunchObserver"; }
                default -> { }
            }
            return null;
        });
        register.invoke(shell, callback);
        registeredShells.add(shell);
    }

    private Target target(Object info, SurfaceControl.Transaction transaction, int kind, Iterable<Target> queued,
                          Kind openMotion, long order)
            throws ReflectiveOperationException {
        boolean preview = kind == PREPARE_BACK;
        boolean toHome = opensHome(info);
        if (preview && !toHome) return null;
        boolean displayTurns = false;
        Object selected = null;
        RunningTaskInfo selectedTask = null;
        for (Object change : (List<?>) changes.invoke(info)) {
            int bits = (int) flags.invoke(change);
            if ((bits & IME_OR_OTHER_SYSTEM_WINDOW) != 0) return null;
            if ((bits & DISPLAY_CHANGE) != 0) {
                int fromDisplay = rotation(changeStartDisplay, change), toDisplay = rotation(changeEndDisplay, change);
                if (preview || !NavigationTransitionEdge.quarterTurn((int) startRotation.invoke(change),
                        (int) endRotation.invoke(change)) || fromDisplay > Display.DEFAULT_DISPLAY
                        || toDisplay > Display.DEFAULT_DISPLAY) return null;
                displayTurns = true;
                continue;
            }
            int direction = (int) mode.invoke(change);
            if (!(toHome ? closing(direction) || preview && isBackPreviewSource(direction, bits)
                    : opening(direction) || opening(kind) && isAppResuming(direction, bits)))
                continue;
            var task = (RunningTaskInfo) taskInfo.invoke(change);
            if (task == null) continue;
            if (display.getInt(task) != Display.DEFAULT_DISPLAY || (int) activityType.invoke(task) != STANDARD
                    || (int) windowingMode.invoke(task) != FULLSCREEN || (bits & SKIP_APP_FLAGS) != 0
                    || selected != null) return null;
            int from = (int) startRotation.invoke(change), to = (int) endRotation.invoke(change);
            if (from != to && (preview || !NavigationTransitionEdge.quarterTurn(from, to))) return null;
            selected = change;
            selectedTask = task;
        }
        if (selected == null) return null;
        var surface = (SurfaceControl) leash.invoke(selected);
        var frame = new Rect((Rect) (toHome ? startBounds : bounds).invoke(selected));
        Configuration configuration = taskConfiguration == null ? null : (Configuration) taskConfiguration.get(selectedTask);
        int coordinateRotation = (int) (toHome ? startRotation : endRotation).invoke(selected);
        int fixed = toHome ? -1 : rotation(fixedRotation, selected);
        int reportedRotation = fixed;
        if (!NavigationTransitionEdge.knownRotation(reportedRotation) && configuration != null && windowConfiguration != null)
            reportedRotation = rotation(taskWindowRotation, windowConfiguration.get(configuration));
        boolean landscapeContent = (configuration != null && configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                || NavigationTransitionEdge.quarterTurn(coordinateRotation, fixed);
        var edge = NavigationTransitionEdge.forTask(frame, landscapeContent, coordinateRotation, reportedRotation);
        boolean reorients = displayTurns || edge.vertical() || NavigationTransitionEdge.quarterTurn(
                (int) startRotation.invoke(selected), (int) endRotation.invoke(selected));
        boolean quickSwitch = !toHome && openMotion == Kind.QUICK_SWITCH;
        int taskRotation = NavigationTransitionEdge.knownRotation(reportedRotation) ? reportedRotation : coordinateRotation;
        if (!toHome && (quickSwitch || overview.holdsQuickSwitchBottom()
                || recentsOwner != null && overview.canStageQuickSwitch())) {
            int sourceRotation = recentsStartRotation;
            if (!NavigationTransitionEdge.knownRotation(sourceRotation)) sourceRotation = (int) startRotation.invoke(selected);
            if (reorients || NavigationTransitionEdge.quarterTurn(sourceRotation, taskRotation)
                    || quickSwitchChangesOrientation(frame, configuration)) {
                if (overview.holdsQuickSwitchBottom()) ui.post(overview::rotateQuickSwitchBottom);
                // The rotation-aware system handle follows the gesture's original edge.
                // A task-owned copy here can outlive that edge and jump during native restore.
                trace("kept native quick switch handle across orientations");
                return null;
            }
            if (overview.holdsQuickSwitchBottom()) return null;
        }
        CardAttachment attachment = null;
        if (cropTransport != null && surface != null && surface.isValid() && !frame.isEmpty()) {
            CardAnchor inherited = toHome ? retainOpeningAnchor(queued, selectedTask.taskId, surface, frame, edge) : null;
            attachment = attachCardEdge(selected, surface, frame, inherited, transaction, !toHome,
                    toHome ? Kind.CLOSE_HOME : openMotion, edge);
        }
        boolean resuming = !toHome && isAppResuming((int) mode.invoke(selected), (int) flags.invoke(selected));
        int night = configuration != null
                ? configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK : nightMode();
        return new Target(surface, attachment, frame, selectedTask.taskId, selectedTask.topActivity,
                taskTone(selectedTask), !toHome, preview, resuming, quickSwitch, night, taskRotation, edge, reorients, order);
    }

    private boolean quickSwitchChangesOrientation(Rect bounds, Configuration configuration) {
        synchronized (switchFrameLock) {
            if (quickSwitchFrame == null) return false;
            Point size = quickSwitchFrame.display;
            int source = NavigationTransitionEdge.orientation(size.x, size.y);
            return NavigationTransitionEdge.differentOrientations(source,
                    NavigationTransitionEdge.orientation(bounds.width(), bounds.height()))
                    || configuration != null
                    && NavigationTransitionEdge.differentOrientations(source, configuration.orientation);
        }
    }

    private boolean defaultDisplayTurns(Object info) throws ReflectiveOperationException {
        for (Object change : (List<?>) changes.invoke(info)) {
            if (((int) flags.invoke(change) & DISPLAY_CHANGE) != 0
                    && rotation(changeStartDisplay, change) <= Display.DEFAULT_DISPLAY
                    && rotation(changeEndDisplay, change) <= Display.DEFAULT_DISPLAY
                    && NavigationTransitionEdge.quarterTurn((int) startRotation.invoke(change), (int) endRotation.invoke(change)))
                return true;
        }
        return false;
    }

    private static Method optionalIntMethod(Class<?> owner, String name) {
        try { return method(owner, name, int.class); }
        catch (NoSuchMethodException unavailable) { return null; }
    }

    private static int rotation(Method getter, Object owner) throws ReflectiveOperationException {
        return getter == null || owner == null ? -1 : (int) getter.invoke(owner);
    }

    private Boolean taskTone(RunningTaskInfo task) throws IllegalAccessException {
        Boolean background = cropTransport == null ? null
                : NavigationCardCrop.taskNavigationTone(cropTransport.taskExtras, task);
        if (background == null && task.taskDescription != null)
            background = NavigationAppearance.lightOpaqueBackground(task.taskDescription.getNavigationBarColor());
        return background;
    }

    private CardAnchor retainOpeningAnchor(Iterable<Target> queued, int taskId, SurfaceControl surface, Rect bounds,
                                           NavigationTransitionEdge edge)
            throws ReflectiveOperationException {
        for (Target opening : queued) {
            if (!opening.opening || opening.taskId != taskId || opening.attachment == null
                    || !opening.bounds.equals(bounds) || opening.edge != edge || !opening.leash.isValid()) continue;
            if (surface != opening.leash
                    && (sameSurface == null || !(boolean) sameSurface.invoke(surface, opening.leash))) continue;
            CardAnchor anchor = opening.attachment.anchor;
            if (anchor.retain()) return anchor;
        }
        return null;
    }

    private CardAttachment attachCardEdge(Object target, SurfaceControl surface, Rect bounds,
                                          CardAnchor inherited, SurfaceControl.Transaction transaction,
                                          boolean opening, Kind kind, NavigationTransitionEdge edge) {
        CardAnchor anchor = inherited;
        SurfaceControl flat = null;
        NavigationCardCrop.Registration registration = null;
        boolean geometric = geometry != null && enabled.getAsBoolean();
        try {
            if (anchor == null) {
                var builder = new SurfaceControl.Builder().setName("COSGestureHandleCardEdge")
                        .setParent(surface).setHidden(false);
                containerLayer.invoke(builder);
                anchor = new CardAnchor(builder.build());
                transaction.setLayer(anchor.layer, Integer.MAX_VALUE).setVisibility(anchor.layer, true);
                if (geometric && opening && kind != Kind.QUICK_SWITCH)
                    transaction.setAlpha(anchor.layer, 0f);
            }
            if (geometric && getRootSurface != null && opening && kind != Kind.QUICK_SWITCH) {
                var builder = new SurfaceControl.Builder().setName("COSGestureHandleOpeningRest");
                containerLayer.invoke(builder);
                flat = builder.build();
            }
            if (geometry != null) geometry.track(surface, anchor.layer, flat, bounds, geometric ? kind : null, edge);
            // The preview can inherit the app's crop from the opening animation.
            // Keep the already-positioned layer on that exact task surface.
            registration = cropTransport.attach(target, anchor.layer, flat, bounds, opening, geometric ? kind : null, edge);
            return new CardAttachment(anchor, registration, flat, geometric);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (registration != null) registration.clear();
            if (flat != null) removeLayer(flat);
            if (anchor != null && anchor.release()) removeLayer(anchor.layer);
            report(unavailable);
            return null;
        }
    }

    static boolean isBackPreviewSource(int mode, int flags) {
        return mode == CHANGE && (flags & BACK_GESTURE_ANIMATED) != 0;
    }

    static boolean isAppResuming(int mode, int flags) {
        // ColorOS can amend the front task while its preceding Recents animation is still running.
        return mode == CHANGE && (flags & MOVED_TO_TOP) != 0;
    }

    private boolean opensHome(Object info) throws ReflectiveOperationException {
        for (Object change : (List<?>) changes.invoke(info)) {
            var task = (RunningTaskInfo) taskInfo.invoke(change);
            if (task != null && display.getInt(task) == Display.DEFAULT_DISPLAY && (int) activityType.invoke(task) == HOME
                    && opening((int) mode.invoke(change))) return true;
        }
        return false;
    }

    private RunningTaskInfo leavingFullscreenTask(Object info) throws ReflectiveOperationException {
        for (Object change : (List<?>) changes.invoke(info)) {
            if (!closing((int) mode.invoke(change))) continue;
            var task = (RunningTaskInfo) taskInfo.invoke(change);
            if (task != null && display.getInt(task) == Display.DEFAULT_DISPLAY && (int) activityType.invoke(task) == STANDARD
                    && (int) windowingMode.invoke(task) == FULLSCREEN) return task;
        }
        return null;
    }

    private static boolean opening(int mode) { return mode == OPEN || mode == TO_FRONT; }
    private static boolean closing(int mode) { return mode == 2 || mode == 4; }

    private void requestStart(IBinder token, Target target) {
        if (target.attachment != null && target.attachment.isRetired()) return;
        if (!enabled.getAsBoolean()) {
            retireAnchor(target);
            return;
        }
        if (active != null && active.target == target) {
            active.token = token;
            return;
        }
        if (overview.supersededByHome(target.order)) {
            retireAnchor(target);
            return;
        }
        if (active != null && active.target.preview && !target.preview && !target.opening
                && active.target.taskId == target.taskId && active.layer.isValid()) {
            retireAnchor(target);
            return;
        }
        if (waiting != null && waiting.target != target) retireAnchor(waiting.target);
        waiting = new Start(token, target, SystemClock.uptimeMillis() + START_RETRY_MS);
        requestSnapshotTone(target);
        start(waiting);
    }

    private void clearWaiting(IBinder token, Target transferring) {
        if (waiting != null && waiting.token.equals(token)) {
            if (waiting.target != transferring) retireAnchor(waiting.target);
            waiting = null;
        }
    }

    private void start(Start request) {
        if (waiting != request) return;
        Target target = request.target;
        if (overview.supersededByHome(target.order)) {
            waiting = null;
            retireAnchor(target);
            return;
        }
        if (!enabled.getAsBoolean() || target.leash == null || !target.leash.isValid()
                || !ValueAnimator.areAnimatorsEnabled() || active != null && active.target == target) {
            waiting = null;
            return;
        }
        View handle = overview.launchHandle(target.opening || target.preview, active != null);
        if (handle == null) {
            // Focus and native gesture-surface restore can lag the Shell callback by a few frames.
            if (SystemClock.uptimeMillis() < request.deadline) ui.postDelayed(() -> start(request), 16);
            else {
                waiting = null;
                overview.traceLaunchHandle();
            }
            return;
        }
        waiting = null;
        var displaySize = new Point();
        handle.getDisplay().getRealSize(displaySize);
        boolean fromQuickSwitch = target.quickSwitch();
        if (fromQuickSwitch && !usesCurrentDisplay(target.bounds, displaySize)) {
            retireAnchor(target);
            return;
        }
        HandleFrame frame = handleFrame(handle, target.bounds, displaySize, fromQuickSwitch || target.reorients,
                target.edge, target.reorients, target.rotation);
        if (frame == null) {
            trace("rejected handle frame for app=" + target.bounds + " display=" + displaySize);
            return;
        }
        Launch previous = active;
        boolean reuseBuffer = previous != null && target.edge == previous.target.edge && target.returnsFrom(previous.target)
                && java.util.Objects.equals(target.activity, previous.target.activity)
                && target.sharesAnchor(previous.target) && previous.layer.isValid();
        SurfaceControl layer = null;
        try {
            StagedHandle staged = target.attachment == null ? null : target.attachment.takeStagedHandle();
            boolean carryTone = previous != null && (reuseBuffer || target.reverses(previous.target))
                    && java.util.Objects.equals(target.activity, previous.target.activity);
            var tone = carryTone ? new OpeningTone(previous.tone.light(), ToneSource.PREVIOUS_SAMPLE)
                    : targetTone(target, handle.getContext(), fromQuickSwitch);
            var firstTone = staged == null ? tone : staged.tone;
            float firstPaint = staged != null ? staged.intensity : carryTone ? previous.drawnTone : firstTone.intensity();
            if (!target.opening && staged == null && !carryTone) {
                float outgoing = overview.departureTone(target.taskId, target.activity);
                if (Float.isFinite(outgoing)) firstPaint = outgoing;
            }
            if (!Float.isFinite(firstPaint)) firstPaint = overview.nativeHandleTone();
            if (staged != null) frame = staged.frame;
            else if (reuseBuffer) frame = previous.frame;
            layer = staged != null ? staged.layer : reuseBuffer ? previous.layer
                    : createLayer(handle, target, frame, firstPaint);
            if (layer == null) return;
            if (reuseBuffer && target.preview && setSkipScreenshot != null) {
                try (var transaction = new SurfaceControl.Transaction()) {
                    setSkipScreenshot.invoke(transaction, layer, true);
                    transaction.apply();
                }
            }
            String start = "started " + (target.preview ? "back preview" : target.resuming ? "resuming"
                    : target.opening ? "opening" : "closing")
                    + " cropAnchor=" + (target.attachment != null)
                    + " widthDriven=" + (target.attachment != null && target.attachment.geometric)
                    + " continued=" + reuseBuffer
                    + " lightBackground=" + firstTone.light() + " toneSource=" + firstTone.source();
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.ACTIVE);
            DiagnosticReporter.detail(POINT, DiagnosticPoint.State.ACTIVE, start);
            trace(start);
            float movingStart = target.opening && !target.resuming && !fromQuickSwitch && staged == null ? 0f : 1f;
            if (fromQuickSwitch) trace("continuing handle from quick switch preview");
            if (interrupted != null && interrupted.taskId == target.taskId
                    && interrupted.expires >= SystemClock.uptimeMillis()) {
                movingStart = Math.max(movingStart, interrupted.alpha);
            }
            if (previous != null && target.opensWhileClosing(previous.target)) {
                // ColorOS can keep the old app shrinking while a different app expands.
                // Both layers retain their own leash; only the new app owns the resting handle.
                departing.add(previous);
                active = null;
                if (handingToRecents == previous) handingToRecents = null;
                trace("retained departing handle for parallel open");
            } else if (previous != null) {
                if (!fromQuickSwitch && previous.target.taskId == target.taskId && previous.layer.isValid()
                        && Float.isFinite(previous.movingAlpha))
                    movingStart = previous.movingAlpha;
                if (!reuseBuffer) {
                    try (var transaction = new SurfaceControl.Transaction()) {
                        transaction.setAlpha(layer, movingStart);
                        if (previous.layer.isValid()) transaction.reparent(previous.layer, null);
                        transaction.apply();
                    }
                }
                stop(previous);
                if (!reuseBuffer) previous.layer.release();
                if (previous.target != target) retireAnchor(previous.target);
            }
            interrupted = null;
            ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
            Launch launch = new Launch(request.token, target, layer, overview.beginLaunch(target.order), movingStart,
                    fromQuickSwitch, frame, firstTone, firstPaint, animator);
            active = launch;
            startFlatCopy(launch, handle);
            if (staged != null && carryTone && Float.isFinite(previous.drawnTone)) {
                paintTone(launch, previous.drawnTone);
                launch.tone = tone;
            } else if (staged != null) applyTone(launch, tone);
            refreshOpeningTone();
            // Flush the snapshot even if the geometry and alpha are already at their initial values.
            launch.movingAlpha = Float.NaN;
            drawFrame(launch, 0f);
            discardAwaitingRestore();
            if (active != launch) return;
            if (target.opening && !target.resuming && !fromQuickSwitch && !carryTone
                    && tone.source() != ToneSource.PREVIOUS_SAMPLE)
                scheduleOpeningFooter(launch);
            animator.setDuration(target.opening ? OPEN_FADE_MS : CLOSE_FADE_MS);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(value -> drawFrame(launch, (float) value.getAnimatedValue()));
            if (!target.preview) {
                launch.timeout = () -> finish(launch, false);
                ui.postDelayed(launch.timeout, FINISH_TIMEOUT_MS);
            }
            animator.start();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (active != null && active.layer == layer) finish(active, false);
            else if (layer != null) removeLayer(layer);
            report(unavailable);
        }
    }

    static Rect visibleHandleFrame(Rect viewFrame, Rect taskFrame, Point displaySize) {
        if (viewFrame.isEmpty() || viewFrame.height() > 256
                || !usesCurrentDisplay(taskFrame, displaySize)) return null;
        // The OEM handle can extend a few pixels past the display during handoff.
        Rect visible = new Rect(viewFrame);
        return visible.intersect(taskFrame) ? visible : null;
    }

    private static boolean usesCurrentDisplay(Rect task, Point size) {
        return task.width() == size.x && task.height() == size.y;
    }

    private HandleFrame handleFrame(View view, Rect bounds, Point display, boolean resting) {
        return handleFrame(view, bounds, display, resting, NavigationTransitionEdge.BOTTOM, false, -1);
    }

    private HandleFrame handleFrame(View view, Rect bounds, Point display, boolean resting,
                                    NavigationTransitionEdge edge, boolean reorients, int rotation) {
        boolean swappedFullscreen = bounds.width() == display.y && bounds.height() == display.x
                && !usesCurrentDisplay(bounds, display);
        if (reorients || swappedFullscreen) {
            View root = view.getRootView();
            int[] viewInWindow = new int[2], rootInWindow = new int[2];
            view.getLocationInWindow(viewInWindow);
            root.getLocationInWindow(rootInWindow);
            int inset = rootInWindow[1] + root.getHeight() - viewInWindow[1] - view.getHeight();
            boolean landscape = edge.vertical() || (NavigationTransitionEdge.knownRotation(rotation)
                    ? (rotation & 1) != 0 : bounds.width() > bounds.height());
            int length = module.transitionHandleWidth(view, landscape);
            if (view.getWidth() <= 0) return null;
            Rect output = edge.centeredHandle(bounds, length, view.getHeight(), inset);
            return output == null ? null : new HandleFrame(output, new Rect(output), true, edge,
                    view.getWidth(), view.getHeight());
        }
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        if (resting && burnInTranslation != null) {
            try {
                float burnIn = (float) burnInTranslation.invoke(view);
                location[1] += Math.round(burnIn - view.getTranslationY());
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        var viewport = new Rect(location[0], location[1], location[0] + view.getWidth(), location[1] + view.getHeight());
        Rect buffer = visibleHandleFrame(viewport, bounds, display);
        return buffer == null ? null : new HandleFrame(viewport, buffer, resting, edge, view.getWidth(), view.getHeight());
    }

    private static Bitmap captureHandle(View view, HandleFrame frame, float tone) {
        Bitmap bitmap = Bitmap.createBitmap(frame.buffer.width(), frame.buffer.height(), Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            canvas.translate(frame.view.left - frame.buffer.left, frame.view.top - frame.buffer.top);
            if (frame.edge == NavigationTransitionEdge.LEFT) canvas.translate(frame.view.width(), 0);
            else if (frame.edge == NavigationTransitionEdge.RIGHT) canvas.translate(0, frame.view.height());
            canvas.rotate(frame.edge.degrees);
            canvas.scale(frame.lengthScale(), 1f);
            NativeNavigationAppearance.drawTransitionSnapshot(view, canvas, tone, frame.resting);
            return bitmap.copy(Bitmap.Config.HARDWARE, false);
        } finally { bitmap.recycle(); }
    }

    private SurfaceControl stageHandle(Target target, Rect frame, Bitmap hardware,
                                       SurfaceControl.Transaction transaction, float alpha)
            throws ReflectiveOperationException {
        return stageHandle(target.parent(), frame.left - target.bounds.left,
                frame.top - target.bounds.top, hardware, transaction, alpha, target.preview);
    }

    private SurfaceControl stageHandle(SurfaceControl parent, float x, float y, Bitmap hardware,
                                       SurfaceControl.Transaction transaction, float alpha, boolean backPreview)
            throws ReflectiveOperationException {
        SurfaceControl layer = null;
        try {
            var builder = new SurfaceControl.Builder().setName("GestureHandleAnimatingApp").setParent(parent);
            bufferLayer.invoke(builder);
            layer = builder.build();
            // The predictive-back buffer can survive into a task snapshot. This flag also
            // excludes the layer from display mirrors, so regular app transitions never use it.
            if (backPreview && setSkipScreenshot != null) setSkipScreenshot.invoke(transaction, layer, true);
            try (HardwareBuffer buffer = hardware.getHardwareBuffer()) {
                setBuffer.invoke(transaction, layer, buffer);
                transaction.setLayer(layer, Integer.MAX_VALUE)
                        .setPosition(layer, x, y)
                        .setAlpha(layer, alpha).setVisibility(layer, true);
            }
            return layer;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (layer != null) removeLayer(layer);
            throw error;
        }
    }

    private void startFlatCopy(Launch launch, View view) {
        CardAttachment attachment = launch.target.attachment;
        if (attachment == null || attachment.flat == null || launch.flatAlpha <= 0 || !overview.canDrawFlatLaunch())
            return;
        Bitmap hardware = null;
        SurfaceControl child = null;
        try {
            Object root = getViewRoot.invoke(view);
            if (root == null || !(getRootSurface.invoke(root) instanceof SurfaceControl surface) || !surface.isValid())
                return;
            Point display = new Point();
            view.getDisplay().getRealSize(display);
            HandleFrame resting = handleFrame(view, new Rect(0, 0, display.x, display.y), display, false);
            if (resting == null) return;
            hardware = captureHandle(view, resting, Float.NaN);
            if (hardware == null) return;
            int[] location = new int[2];
            view.getRootView().getLocationOnScreen(location);
            try (var tx = new SurfaceControl.Transaction()) {
                var flat = attachment.flat;
                tx.reparent(flat, surface).setLayer(flat, Integer.MAX_VALUE).setVisibility(flat, true)
                        .setPosition(flat, resting.buffer.left - location[0], resting.buffer.top - location[1]);
                child = stageHandle(flat, 0, 0, hardware, tx, launch.flatAlpha, false);
                overview.launchFrame(0f);
                if (!applyWithHandle(tx)) {
                    // Only publish the copy on the same draw that hides the real handle.
                    overview.launchFrame(launch.flatAlpha);
                    removeLayer(child);
                    child = null;
                    return;
                }
                launch.usingFlatCopy = true;
                attachment.flatBuffer = child;
                child = null;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            overview.launchFrame(launch.flatAlpha);
            report(unavailable);
        } finally {
            if (child != null) child.release();
            if (hardware != null) hardware.recycle();
        }
    }

    private SurfaceControl createLayer(View view, Target target, HandleFrame frame, float tone)
            throws ReflectiveOperationException {
        Bitmap hardware = captureHandle(view, frame, tone);
        if (hardware == null) return null;
        SurfaceControl layer = null;
        try (var transaction = new SurfaceControl.Transaction()) {
            layer = stageHandle(target, frame.buffer, hardware, transaction, 0f);
            transaction.apply();
            return layer;
        } catch (RuntimeException | LinkageError unavailable) {
            if (layer != null) removeLayer(layer);
            throw unavailable;
        } finally { hardware.recycle(); }
    }

    void cacheQuickSwitchFrame() {
        View view = overview.renderedHandle();
        if (view == null || view.getDisplay() == null || !overview.canKeepLaunch() || !enabled.getAsBoolean()) return;
        var size = new Point();
        view.getDisplay().getRealSize(size);
        HandleFrame frame = handleFrame(view, new Rect(0, 0, size.x, size.y), size, true);
        if (frame == null) return;
        reportQuickSwitchPosition(view, size, frame);
        Bitmap current = null, forLight = null, forDark = null;
        try {
            current = captureHandle(view, frame, Float.NaN);
            if (current == null) return;
            forLight = captureHandle(view, frame, 1f);
            forDark = captureHandle(view, frame, 0f);
            synchronized (switchFrameLock) {
                if (quickSwitchFrame != null) quickSwitchFrame.recycle();
                quickSwitchFrame = new SwitchFrame(frame, size, current, forLight, forDark, overview.nativeHandleTone());
            }
        } catch (RuntimeException | LinkageError unavailable) {
            if (current != null) current.recycle();
            if (forLight != null) forLight.recycle();
            if (forDark != null) forDark.recycle();
            report(unavailable);
        }
    }

    private void stageCachedHandle(Target target, SurfaceControl.Transaction transaction, boolean quickSwitch)
            throws ReflectiveOperationException {
        if (target.attachment == null || target.reorients) return;
        requestSnapshotTone(target);
        View handle = overview.renderedHandle();
        if (handle == null) return;
        var tone = targetTone(target, handle.getContext(), quickSwitch);
        synchronized (switchFrameLock) {
            SwitchFrame frame = quickSwitchFrame;
            if (frame == null || target.edge.vertical() || target.bounds.left != 0 || target.bounds.top != 0
                    || target.bounds.width() != frame.display.x || target.bounds.height() != frame.display.y) return;
            Bitmap snapshot = frame.bitmap(tone.light());
            SurfaceControl layer = stageHandle(target, frame.frame.buffer, snapshot, transaction, 1f);
            if (!quickSwitch) transaction.setAlpha(target.attachment.anchor.layer, 0f);
            float intensity = snapshot == frame.current ? frame.currentIntensity : tone.intensity();
            target.attachment.stagedHandle = new StagedHandle(layer, frame.frame, tone, intensity);
        }
        trace(quickSwitch ? "staged quick switch handle with target surface" : "staged opening handle with target surface");
    }

    private void reportQuickSwitchPosition(View view, Point display, HandleFrame frame) {
        int bottomOffset = frame.view.bottom - display.y;
        try {
            var options = android.app.BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
            view.getContext().sendBroadcast(new android.content.Intent(NavigationQuickSwitchPreview.POSITION)
                    .setPackage("com.android.launcher").putExtra("width", display.x).putExtra("height", display.y)
                    .putExtra("bottom_offset", bottomOffset), NavigationQuickSwitchPreview.HANDOFF_PERMISSION,
                    options.toBundle());
            trace("published resting handle bottom offset=" + bottomOffset);
        } catch (RuntimeException | LinkageError unavailable) {
            // Launcher's resource-based position remains available without the signal.
        }
    }

    void releaseOverviewRestingCopy() {
        View view = overview.renderedHandle();
        if (view == null) return;
        try {
            var options = android.app.BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
            view.getContext().sendBroadcast(new android.content.Intent(NavigationQuickSwitchPreview.RESTORE)
                    .setPackage("com.android.launcher"), NavigationQuickSwitchPreview.HANDOFF_PERMISSION,
                    options.toBundle());
        } catch (RuntimeException | LinkageError unavailable) { }
    }

    void rememberOverviewRestingCopy(SurfaceControl layer, long created) {
        if (layer == null) return;
        if (!enabled.getAsBoolean() || recentsStartedAt == 0 || created < recentsStartedAt - 40 || !layer.isValid()) {
            layer.release();
            return;
        }
        if (overviewRestingCopy != null) overviewRestingCopy.release();
        overviewRestingCopy = layer;
    }

    boolean handoffOverviewRestingCopy(Runnable showNative) {
        SurfaceControl layer = overviewRestingCopy;
        overviewRestingCopy = null;
        if (layer == null) return false;
        try (var tx = new SurfaceControl.Transaction()) {
            if (!layer.isValid()) return false;
            tx.setVisibility(layer, false);
            tx.addTransactionCommittedListener(ui::post, this::releaseOverviewRestingCopy);
            showNative.run();
            if (!applyWithHandle(tx)) tx.apply();
            trace("handed overview handle to native on draw");
            return true;
        } catch (RuntimeException | LinkageError error) {
            report(error);
            return false;
        } finally { layer.release(); }
    }

    static float movingAlpha(float progress, float from) {
        return from + (1f - from) * NavigationHandleVisibility.ease(progress, .045f, .48f);
    }

    static float closingAlpha(float progress, float from) {
        return from * movingAlpha(1f - progress, 0f);
    }

    private static int nightMode() {
        return Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    }

    private static String toneKey(int taskId, ComponentName activity) {
        return nightMode() + "/" + taskId + "/" + activity.flattenToShortString();
    }

    void rememberSettledTone(int taskId, ComponentName activity, boolean light) {
        if (taskId >= 0 && activity != null) settledActivityTones.put(toneKey(taskId, activity), light);
    }

    private Boolean settledTone(int taskId, ComponentName activity) {
        return taskId < 0 || activity == null ? null : settledActivityTones.get(toneKey(taskId, activity));
    }

    void rememberPreviewTone(int taskId, boolean light) {
        previewTones.put(taskId, new PreviewTone(light, SystemClock.uptimeMillis() + 2500, nightMode()));
        trace("received quick switch preview tone lightBackground=" + light);
        Launch current = active;
        if (current != null && current.fromQuickSwitch && current.target.taskId == taskId)
            applyTone(current, new OpeningTone(light, ToneSource.PREVIEW));
    }

    private Boolean previewTone(Target target) {
        PreviewTone preview = previewTones.get(target.taskId);
        return preview != null && preview.expires >= SystemClock.uptimeMillis() && preview.nightMode == nightMode()
                ? preview.light : null;
    }

    private static String snapshotKey(Target target) {
        return target.taskId + "/" + target.activity.flattenToString() + "/" + target.taskNight + "/" + target.rotation;
    }

    private Boolean snapshotTone(Target target) {
        if (target.activity == null) return null;
        PreviewTone cached = snapshotTones.get(snapshotKey(target));
        return cached != null && cached.expires >= SystemClock.uptimeMillis() && cached.nightMode == nightMode()
                ? cached.light : null;
    }

    private static NavigationLaunchFooterTone.WarmCache.Key footerKey(Target target, int systemNight) {
        return new NavigationLaunchFooterTone.WarmCache.Key(target.taskId, target.activity,
                target.taskNight, systemNight, target.rotation);
    }

    private Boolean warmFooterTone(Target target) {
        return warmFooters.get(footerKey(target, nightMode()), SystemClock.uptimeMillis());
    }

    private void requestSnapshotTone(Target target) {
        if (snapshots == null || !target.opening || target.activity == null || target.taskId < 0
                || settledTone(target.taskId, target.activity) != null || previewTone(target) != null
                || warmFooterTone(target) != null) return;
        String key = snapshotKey(target);
        if (snapshotTone(target) != null || !pendingSnapshots.add(key)) return;
        CompletableFuture.supplyAsync(() -> snapshots.read(target.taskId, target.activity, target.taskNight, target.rotation))
                .whenComplete((light, error) -> ui.post(() -> {
                    pendingSnapshots.remove(key);
                    if (error != null || light == null || !enabled.getAsBoolean()) return;
                    snapshotTones.put(key, new PreviewTone(light, SystemClock.uptimeMillis() + 1800, nightMode()));
                    Launch current = active;
                    if (current != null && current.target == target
                            && SystemClock.uptimeMillis() - current.startedAt <= EARLY_TONE_MS
                            && current.tone.source() != ToneSource.PREVIOUS_SAMPLE
                            && current.tone.source() != ToneSource.WINDOW_REQUEST
                            && current.tone.source() != ToneSource.WARM_FOOTER
                            && current.tone.source() != ToneSource.RENDERED_FOOTER
                            && current.tone.source() != ToneSource.PREVIEW) {
                        applyTone(current, new OpeningTone(light, ToneSource.PREVIEW));
                    }
                }));
    }

    private void scheduleOpeningFooter(Launch launch) {
        if (launchFooter == null) return;
        if (launch.target.edge.vertical()) return;
        Rect area = NavigationLaunchFooterTone.region(launch.frame.buffer, launch.target.bounds);
        if (area.isEmpty()) return;
        for (long delay : OPENING_FOOTER_DELAYS_MS) ui.postDelayed(() -> {
            if (!mayUseOpeningFooter(launch)) return;
            CompletableFuture.supplyAsync(() -> launchFooter.read(launch.target.leash, area, launch.layer))
                    .whenComplete((light, error) -> ui.post(() -> {
                        if (!mayUseOpeningFooter(launch)) return;
                        if (error == null && light != null) {
                            boolean confirmed = warmFooters.observe(footerKey(launch.target, launch.openingNight),
                                    launch.lastOpeningFooter, light, SystemClock.uptimeMillis());
                            launch.lastOpeningFooter = light;
                            trace("sampled opening footer lightBackground=" + light + " confirmed=" + confirmed);
                            if (confirmed || launch.tone.source() != ToneSource.WARM_FOOTER)
                                applyTone(launch, new OpeningTone(light, ToneSource.RENDERED_FOOTER));
                        } else trace("no reliable opening footer sample");
                    }));
        }, delay);
    }

    private boolean mayUseOpeningFooter(Launch launch) {
        return active == launch && enabled.getAsBoolean() && overview.canKeepLaunch()
                && nightMode() == launch.openingNight && !overview.supersededByHome(launch.target.order)
                && SystemClock.uptimeMillis() - launch.startedAt <= OPENING_FOOTER_MAX_AGE_MS;
    }

    private OpeningTone targetTone(Target target, Context context, boolean fromQuickSwitch) {
        if (fromQuickSwitch || target.resuming) {
            Boolean preview = previewTone(target);
            if (preview != null) return new OpeningTone(preview, ToneSource.PREVIEW);
        }
        Boolean settled = settledTone(target.taskId, target.activity);
        if (settled != null) return new OpeningTone(settled, ToneSource.PREVIOUS_SAMPLE);
        if (!target.opening) {
            // A missing light-navigation flag does not describe the app's actual background.
            return Boolean.TRUE.equals(target.taskTone) ? new OpeningTone(true, ToneSource.TASK_HINT)
                    : new OpeningTone(null, ToneSource.UNKNOWN);
        }
        Boolean warm = warmFooterTone(target);
        if (warm != null) return new OpeningTone(warm, ToneSource.WARM_FOOTER);
        if (target.activity == null)
            return new OpeningTone(target.taskTone, target.taskTone == null ? ToneSource.UNKNOWN : ToneSource.TASK_HINT);
        Boolean pictured = snapshotTone(target);
        if (pictured != null) return new OpeningTone(pictured, ToneSource.PREVIEW);
        try {
            var pm = context.getPackageManager();
            var info = pm.getActivityInfo(target.activity, 0);
            if (info.targetActivity != null)
                info = pm.getActivityInfo(new ComponentName(info.packageName, info.targetActivity), 0);
            var configuration = new Configuration();
            configuration.uiMode = target.taskNight != Configuration.UI_MODE_NIGHT_UNDEFINED ? target.taskNight : nightMode();
            var resources = context.createPackageContext(info.packageName, 0)
                    .createConfigurationContext(configuration).getResources();
            var theme = resources.newTheme();
            theme.applyStyle(info.getThemeResource(), true);
            // A transparent system bar can be reported with the previous window's appearance
            // before luma sampling catches up. Resolve the opening window's own background first.
            Boolean bar = info.applicationInfo.targetSdkVersion < 35
                    ? themeTone(theme, android.R.attr.navigationBarColor) : null;
            var values = theme.obtainStyledAttributes(new int[]{
                    android.R.attr.windowLightNavigationBar, android.R.attr.windowIsTranslucent
            });
            try {
                boolean requestsDarkHandle = values.getBoolean(0, false);
                Boolean background = null;
                Boolean themeBackground = null;
                if (!values.getBoolean(1, false)) {
                    background = themeTone(theme, android.R.attr.windowBackground);
                    if (background == null) themeBackground = themeTone(theme, android.R.attr.colorBackground);
                }
                return NavigationAppearance.openingToneFromTheme(bar, requestsDarkHandle, background,
                        themeBackground, target.taskTone);
            } finally { values.recycle(); }
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException unavailable) { }
        return NavigationAppearance.openingToneFromTheme(null, false, null, null, target.taskTone);
    }

    private static Boolean themeTone(Resources.Theme theme, int attribute) {
        var value = new TypedValue();
        if (!theme.resolveAttribute(attribute, value, true)) return null;
        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT)
            return NavigationAppearance.lightOpaqueBackground(value.data);
        if (attribute == android.R.attr.windowBackground && value.resourceId != 0
                && theme.getResources().getDrawable(value.resourceId, theme).getCurrent() instanceof ColorDrawable fill)
            return NavigationAppearance.lightOpaqueBackground(fill.getColor());
        return null;
    }

    void refreshOpeningTone() {
        Launch current = active;
        if (current == null || !current.target.opening) return;
        Target target = current.target;
        if (SystemClock.uptimeMillis() - current.startedAt <= EARLY_TONE_MS
                && overview.hasTargetLightRequest(target.taskId, target.activity, current.startedAt)) {
            applyTone(current, current.tone.withWindowRequest(true));
        }
    }

    private void applyTone(Launch launch, OpeningTone tone) {
        if (tone.light() == null || tone.equals(launch.tone)) return;
        launch.tone = tone;
        float next = tone.intensity();
        if (launch.toneFade != null) launch.toneFade.cancel();
        float from = launch.drawnTone;
        if (from == next) return;
        boolean visible = launch.movingAlpha >= .25f && SystemClock.uptimeMillis() - launch.startedAt > EARLY_TONE_MS;
        String correction = "correcting opening tone source=" + tone.source()
                + " lightBackground=" + tone.light() + " visible=" + visible;
        DiagnosticReporter.detail(POINT, DiagnosticPoint.State.ACTIVE, correction);
        trace(correction);
        if (!visible || !Float.isFinite(from)) {
            paintTone(launch, next);
            return;
        }
        // Keep the gesture geometry and alpha on their existing timeline. Limit the number of replacement buffers.
        var fade = ValueAnimator.ofInt(0, TONE_FADE_STEPS);
        launch.toneFade = fade;
        fade.setDuration(TONE_FADE_MS);
        fade.setInterpolator(new LinearInterpolator());
        fade.addUpdateListener(animator -> {
            float remaining = 1f - (int) animator.getAnimatedValue() / (float) TONE_FADE_STEPS;
            paintTone(launch, NavigationAppearance.blendHandoffTone(from, next, remaining));
        });
        fade.start();
    }

    private void paintTone(Launch launch, float tone) {
        View handle = overview.renderedHandle();
        if (tone == launch.drawnTone || handle == null || !launch.layer.isValid()
                || handle.getWidth() != launch.frame.sourceWidth() || handle.getHeight() != launch.frame.sourceHeight()) return;
        Bitmap hardware = null;
        try {
            hardware = captureHandle(handle, launch.frame, tone);
            if (hardware == null) return;
            try (HardwareBuffer buffer = hardware.getHardwareBuffer(); var t = new SurfaceControl.Transaction()) {
                setBuffer.invoke(t, launch.layer, buffer);
                t.apply();
            }
            launch.drawnTone = tone;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { report(unavailable); }
        finally { if (hardware != null) hardware.recycle(); }
    }

    private void drawFrame(Launch launch, float progress) {
        boolean ownsRestingHandle = active == launch;
        if (!ownsRestingHandle && !departing.contains(launch)) return;
        if (!enabled.getAsBoolean() || !launch.layer.isValid()) {
            finish(launch, false);
            return;
        }
        launch.progress = progress;
        boolean visible = overview.canKeepLaunch() && !overview.supersededByHome(launch.target.order);
        boolean geometric = launch.target.attachment != null && launch.target.attachment.geometric;
        float moving = !visible ? 0f : geometric ? 1f : launch.target.opening || launch.target.preview
                ? movingAlpha(progress, launch.movingStart) : closingAlpha(progress, launch.movingStart);
        float flatGain = !launch.usingFlatCopy && ownsRestingHandle && visible && launch.target.opening
                && !launch.target.resuming && !launch.fromQuickSwitch
                && overview.canDrawFlatLaunch()
                ? Math.min(launch.flatGain, 1f - movingAlpha(progress, 0f)) : 0f;
        if (moving == launch.movingAlpha && flatGain == launch.flatGain && !launch.fromQuickSwitch) return;
        boolean flatChanged = ownsRestingHandle && launch.flatAlpha != 0 && flatGain != launch.flatGain;
        launch.movingAlpha = moving;
        launch.flatGain = flatGain;
        try (var t = new SurfaceControl.Transaction()) {
            if (launch.fromQuickSwitch && moving > 0 && !alignWithRestingHandle(launch, t)) {
                // Rotation can be reported after the target was accepted. Retire this copy
                // immediately so the system can show the correctly oriented handle.
                launch.movingAlpha = 0f;
                finish(launch, false, 1f);
                return;
            }
            if (flatChanged) overview.launchFrame(launch.flatAlpha * flatGain);
            t.setAlpha(launch.layer, moving);
            // A held predictive gesture only redraws the app. The preview's
            // first visible buffer must not wait for the resting window to draw.
            if (launch.target.preview || !flatChanged || !applyWithHandle(t)) t.apply();
        } catch (RuntimeException | LinkageError unavailable) {
            finish(launch, false);
            report(unavailable);
        }
    }

    private boolean alignWithRestingHandle(Launch launch, SurfaceControl.Transaction transaction) {
        View view = overview.renderedHandle();
        if (view == null || !view.isAttachedToWindow() || view.getDisplay() == null) return true;
        var size = new Point();
        view.getDisplay().getRealSize(size);
        if (!usesCurrentDisplay(launch.target.bounds, size)) return false;
        HandleFrame resting = handleFrame(view, launch.target.bounds, size, true, launch.target.edge, false, -1);
        // Clipping can change the buffer height when the burn-in offset changes.
        // Match the position of the View that was drawn into the buffer.
        if (resting == null || resting.view.width() != launch.frame.view.width()
                || resting.view.height() != launch.frame.view.height()) return true;
        int x = resting.view.left - launch.frame.view.left, y = resting.view.top - launch.frame.view.top;
        if (x != launch.offsetX || y != launch.offsetY) {
            launch.offsetX = x;
            launch.offsetY = y;
            transaction.setPosition(launch.layer, launch.frame.buffer.left - launch.target.bounds.left + x,
                    launch.frame.buffer.top - launch.target.bounds.top + y);
        }
        return true;
    }

    private void startNativeRecents(IBinder token, RunningTaskInfo outgoing, long order) {
        if (!enabled.getAsBoolean() || overview.supersededByHome(order)) return;
        recentsStartedAt = SystemClock.uptimeMillis();
        if (overviewRestingCopy != null) overviewRestingCopy.release();
        overviewRestingCopy = null;
        View handle = overview.renderedHandle();
        Display display = handle == null ? null : handle.getDisplay();
        recentsStartRotation = display == null ? -1 : display.getRotation();
        recentsOwner = token;
        handingToRecents = null;
        Boolean tone = null;
        float paint = Float.NaN;
        if (outgoing != null) {
            if (active != null && active.target.taskId == outgoing.taskId
                    && java.util.Objects.equals(active.target.activity, outgoing.topActivity)) paint = active.drawnTone;
            if (!Float.isFinite(paint)) paint = overview.departureTone(outgoing.taskId, outgoing.topActivity);
            if (!Float.isFinite(paint)) {
                tone = settledTone(outgoing.taskId, outgoing.topActivity);
                if (tone == null) {
                    try {
                        if (Boolean.TRUE.equals(taskTone(outgoing))) tone = true;
                    }
                    catch (IllegalAccessException unavailable) { report(unavailable); }
                }
                if (tone != null) paint = tone ? 1f : 0f;
            }
        }
        int outgoingTaskId = outgoing != null ? outgoing.taskId : -1;
        boolean takesAppOwnership = overview.startNativeRecents(token, order, outgoingTaskId >= 0, paint);
        cacheQuickSwitchFrame();
        if (!takesAppOwnership) return;
        if (active != null && active.target.taskId == outgoingTaskId) handingToRecents = active;
        trace("native recents took app ownership tone=" + paint);
        if (handingToRecents != null && !overview.canDrawFlatLaunch()) deferToNative();
    }

    private void finishNativeRecents(IBinder token) {
        if (token.equals(recentsOwner)) {
            recentsOwner = null;
            recentsStartRotation = -1;
            handingToRecents = null;
            overview.settleQuickSwitchBottom();
        }
        overview.finishNativeRecents(token);
    }

    void cancel() {
        if (waiting != null) {
            retireAnchor(waiting.target);
            waiting = null;
        }
        if (overviewRestingCopy != null) overviewRestingCopy.release();
        overviewRestingCopy = null;
        discardAwaitingRestore();
        for (Launch exit : List.copyOf(departing)) finishDeparting(exit);
        Launch current = active;
        if (current != null) finish(current, false);
        if (!enabled.getAsBoolean()) interrupted = null;
    }

    void navigationSurfaceRestored() {
        Launch finished = takeAwaitingRestore();
        if (finished != null) retireAfterDraw(finished);
    }

    private Launch takeAwaitingRestore() {
        Launch finished = awaitingBarRestore;
        awaitingBarRestore = null;
        ui.removeCallbacks(restoreTimeout);
        return finished;
    }

    private void discardAwaitingRestore() {
        Launch finished = takeAwaitingRestore();
        if (finished != null) {
            removeLayer(finished.layer);
            retireAnchor(finished.target);
        }
    }

    void deferToNative() {
        Launch current = active;
        if (current == null) return;
        // A sampling callback from the outgoing gesture can arrive after the
        // replacement opening or back-preview layer has already taken over.
        if (current == handingToRecents) finish(current, false, 1f);
        else if (current.target.opening || current.target.preview) drawFrame(current, current.progress);
        else finish(current, false, current.movingAlpha);
    }

    void visibilityChanged() {
        Launch current = active;
        if (current != null) {
            drawFrame(current, current.progress);
            ui.postDelayed(() -> drawFrame(current, current.progress), NativeNavigationOverview.NAV_REQUEST_GRACE_MS);
        }
    }

    private void stop(Launch current) {
        active = null;
        if (handingToRecents == current) handingToRecents = null;
        if (current.timeout != null) ui.removeCallbacks(current.timeout);
        current.animation.cancel();
        if (current.toneFade != null) current.toneFade.cancel();
    }

    private void finishDeparting(Launch exit) {
        if (!departing.remove(exit)) return;
        if (exit.timeout != null) ui.removeCallbacks(exit.timeout);
        exit.animation.cancel();
        if (exit.toneFade != null) exit.toneFade.cancel();
        removeLayer(exit.layer);
        retireAnchor(exit.target);
    }

    private void awaitReversal(Launch current, boolean completed) {
        // ColorOS can finish either leg a frame or two before its already queued
        // reversal starts. Keep the outgoing buffer until the replacement takes over.
        current.animation.cancel();
        if (current.timeout != null) ui.removeCallbacks(current.timeout);
        current.timeout = () -> finish(current, completed);
        ui.postDelayed(current.timeout, START_RETRY_MS);
        trace("holding app handle for pending reversal");
    }

    private void finish(Launch current, boolean completed) {
        finish(current, completed, Float.NaN);
    }

    private void finish(Launch current, boolean completed, float carryAlpha) {
        if (active != current) {
            finishDeparting(current);
            return;
        }
        stop(current);
        Boolean home = completed ? current.target.preview ? current.backCommitted
                : Boolean.valueOf(!current.target.opening) : null;
        trace("finished opening=" + current.target.opening + " preview=" + current.target.preview
                + " home=" + home + " lightBackground=" + current.tone.light() + " toneSource=" + current.tone.source());
        if (!overview.endLaunch(current.token, current.target.order, home, carryAlpha,
                Boolean.FALSE.equals(home) && current.target.opening && current.tone.light() != null
                        ? current.drawnTone : Float.NaN, current.target.taskId, current.target.activity)) {
            removeLayer(current.layer);
            retireAnchor(current.target);
            return;
        }
        if (!completed && Float.isFinite(current.movingAlpha)) {
            interrupted = new Handoff(current.target.taskId, current.movingAlpha,
                    SystemClock.uptimeMillis() + INTERRUPTED_HANDOFF_MS);
        }
        if (Boolean.TRUE.equals(home)) cacheQuickSwitchFrame();
        if (completed && current.target.opening && !overview.isNativeNavigationRestored() && canRetireOnDraw(current)) {
            // Selecting an adjacent app can finish its opening while the
            // navigation surface is still attached to the outgoing Recents task.
            discardAwaitingRestore();
            awaitingBarRestore = current;
            ui.postDelayed(restoreTimeout, START_RETRY_MS);
            trace("waiting for native navigation surface before retiring app handle");
            return;
        }
        retireAfterDraw(current);
    }

    private boolean canRetireOnDraw(Launch current) {
        return current.movingAlpha > 0f && current.layer.isValid() && overview.isRestingHandleVisible();
    }

    private void retireAfterDraw(Launch current) {
        // Retire the temporary layer alongside the screen-bottom handle's next
        // committed buffer so a slow redraw cannot leave an empty frame.
        if (canRetireOnDraw(current)) {
            Runnable retire = new Runnable() {
                private boolean retired;

                @Override public void run() {
                    if (retired) return;
                    retired = true;
                    ui.removeCallbacks(this);
                    removeLayer(current.layer);
                    retireAnchor(current.target);
                }
            };
            try (var t = new SurfaceControl.Transaction()) {
                t.reparent(current.layer, null);
                if (current.usingFlatCopy && current.target.attachment.flat.isValid())
                    t.reparent(current.target.attachment.flat, null);
                t.addTransactionCommittedListener(ui::post, retire::run);
                if (applyWithHandle(t)) {
                    ui.postDelayed(retire, START_RETRY_MS);
                    return;
                }
            } catch (RuntimeException | LinkageError error) { report(error); }
        }
        removeLayer(current.layer);
        retireAnchor(current.target);
    }

    private void retireAnchor(Target target) {
        if (target.attachment == null) return;
        StagedHandle staged = target.attachment.takeStagedHandle();
        if (staged != null) removeLayer(staged.layer);
        if (target.attachment.flatBuffer != null) {
            removeLayer(target.attachment.flatBuffer);
            target.attachment.flatBuffer = null;
        }
        if (target.attachment.flat != null && target.attachment.flat.isValid()) removeLayer(target.attachment.flat);
        if (target.attachment.retire()) removeLayer(target.attachment.anchor.layer);
    }

    private boolean applyWithHandle(SurfaceControl.Transaction transaction) {
        View view = overview.renderedHandle();
        if (view == null || view.getWindowVisibility() != View.VISIBLE) return false;
        var root = view.getRootSurfaceControl();
        if (root == null || !root.applyTransactionOnDraw(transaction)) return false;
        view.getRootView().invalidate();
        return true;
    }

    private void removeLayer(SurfaceControl layer) {
        try (var t = new SurfaceControl.Transaction()) {
            if (layer.isValid()) t.reparent(layer, null).apply();
        } catch (RuntimeException | LinkageError error) { report(error); }
        finally { layer.release(); }
    }

    private void report(Throwable error) {
        if (Log.isLoggable(TRACE, Log.DEBUG)) Log.d(TRACE, "App launch failed", error);
        if (failureReported) return;
        failureReported = true;
        DiagnosticReporter.detail(POINT, DiagnosticPoint.State.PARTIAL, "app transition deferred to native visibility");
        DiagnosticReporter.failure(POINT, error);
        module.log(Log.DEBUG, "COSNavigation", "App-launch handle deferred to native visibility", error);
    }

    private static void trace(String message) {
        if (Log.isLoggable(TRACE, Log.DEBUG)) Log.d(TRACE, message);
    }
}
