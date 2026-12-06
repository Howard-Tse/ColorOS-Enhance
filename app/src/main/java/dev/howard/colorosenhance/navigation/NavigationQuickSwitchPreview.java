package dev.howard.colorosenhance.navigation;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager.TaskDescription;
import android.app.BroadcastOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;
import android.view.WindowInsetsController;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;

import static dev.howard.colorosenhance.navigation.NavigationFollowModule.method;
import static dev.howard.colorosenhance.navigation.NavigationTransitionMotion.Kind;

/** Draws the arriving app's handle while Launcher is still showing its task thumbnail. */
final class NavigationQuickSwitchPreview {
    private static final String SYSTEM_UI = "com.android.systemui";
    static final String HANDOFF = "dev.howard.colorosenhance.navigation.QUICK_SWITCH_APPEARANCE";
    static final String POSITION = "dev.howard.colorosenhance.navigation.QUICK_SWITCH_POSITION";
    static final String RESTORE = "dev.howard.colorosenhance.navigation.RESTORE_NAVIGATION";
    static final String RESTING_LAYER = "dev.howard.colorosenhance.navigation.OVERVIEW_RESTING_LAYER";
    static final String HANDOFF_PERMISSION = "android.permission.STATUS_BAR_SERVICE";
    private static final long HOME_FOCUS_GRACE_MS = 600;
    private static final String[] THUMBNAILS = {
            "com.android.quickstep.views.OplusTaskThumbnailViewImpl",
            "com.android.quickstep.views.TaskThumbnailView"
    };
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final WeakHashMap<View, Boolean> thumbnails = new WeakHashMap<>();
    private final LruCache<String, Boolean> windowTones = new LruCache<>(48);
    private final LruCache<Integer, SentTone> sentTones = new LruCache<>(8);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable clear = this::clear;
    private final Method taskView, taskIds, systemUiFlags, getThumbnail;
    private final Method getTask;
    private final Method getRecentsView, getTaskSize;
    private final Field taskDescription;
    private final WeakHashMap<Bitmap, Boolean> thumbnailTones = new WeakHashMap<>();
    private Bitmap sampling;
    private volatile NavigationAppearance style;
    private volatile boolean enabled;
    private volatile boolean hideInOverview;
    private volatile Kind gestureMotion = Kind.QUICK_SWITCH;
    private volatile int overviewWidth;
    private Stock stock;
    private int stockRotation = Surface.ROTATION_0;
    private RestingPosition restingPosition;
    private boolean registeredPositionReceiver;
    private WeakReference<Activity> launcher = new WeakReference<>(null);
    private Method isInStableState, isInState, getOverviewPanel;
    private Field normalStateField;
    private Object normalState;
    private boolean fromHome, recents, tracking;
    private boolean restingReleased;
    private Kind pendingGestureTarget;
    private int outgoingTask = -1;
    private long touchDownTime = -1L, homeCommittedAt = -1L;
    private long bottomRequested = -1, bottomOwned = -1;
    private float downX, downY, dx, dy, alpha, retainedAlpha;
    private volatile View restingHost;
    private volatile SurfaceControl restingSurface;
    private Method viewRoot, rootSurface, bufferLayer, setBuffer;
    private final RestingHandle restingHandle = new RestingHandle();
    private ValueAnimator restingFade;
    private final Runnable expireResting = () -> {
        if (gestureMotion != Kind.ENTER_RECENTS) releaseResting();
    };

    private final class RestingHandle extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float gain;

        @Override public void draw(Canvas canvas) {
            if (stock == null || gain <= 0f || style == null || restingHost == null) return;
            WindowInsetsController insets = restingHost.getWindowInsetsController();
            boolean light = insets != null && NavigationAppearance.lightNavigationBackground(insets.getSystemBarsAppearance());
            int color = style.activeColor(light ? stock.dark : stock.light, light ? 1f : 0f);
            paint.setColor(color);
            paint.setAlpha(Math.round(paint.getAlpha() * gain));
            float length = stock.width * (style.enabled() ? style.lengthPercent() / 100f : 1f);
            float left = (restingHost.getWidth() - length) / 2f;
            int offset = restingPosition == null ? 0 : restingPosition.offsetFor(stock);
            var shape = style.shape(stock.width, restingHost.getHeight(), stock.height, stock.height,
                    stock.bottom, stock.radius, stock.density);
            canvas.drawRoundRect(left, shape.top() + offset, left + length, shape.bottom() + offset,
                    shape.radius(), shape.radius(), paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private record Touch(int action, float x, float y, long downTime, long eventTime) { }
    private record SentTone(boolean light, long at) { }
    private record RestingPosition(int width, int height, int bottomOffset) {
        int offsetFor(Stock stock) {
            return width == stock.screenWidth && height == stock.screenHeight ? bottomOffset : 0;
        }
    }

    private record Stock(int screenWidth, int screenHeight, float density, int width, int height,
                         int bottom, int radius, int dark, int light) {
        @SuppressLint("DiscouragedApi")
        private static int resource(Resources resources, String pkg, String type, String name) {
            return resources.getIdentifier(name, type, pkg);
        }

        private static Stock read(View thumbnail) throws android.content.pm.PackageManager.NameNotFoundException {
            Context context = thumbnail.getContext();
            Resources resources = context.getPackageManager().getResourcesForApplication(SYSTEM_UI);
            var metrics = context.getResources().getDisplayMetrics();
            var realSize = new Point();
            thumbnail.getDisplay().getRealSize(realSize);
            int widthId = resource(resources, "oplus", "dimen", "navigation_gesture_view_width");
            int width = widthId == 0 ? dimension(resources, "navigation_home_handle_width") : resources.getDimensionPixelSize(widthId);
            return new Stock(realSize.x, realSize.y, metrics.density, width,
                    resources.getDimensionPixelOffset(resource(resources, SYSTEM_UI, "dimen", "navigation_handle_height")),
                    dimension(resources, "navigation_handle_bottom"),
                    dimension(resources, "navigation_handle_radius"), color(resources, "dark", 0xff000000),
                    color(resources, "light", 0xffffffff));
        }

        private static int dimension(Resources resources, String name) {
            return resources.getDimensionPixelSize(resource(resources, SYSTEM_UI, "dimen", name));
        }

        private static int color(Resources resources, String tone, int fallback) {
            int id = resource(resources, SYSTEM_UI, "color", "navigation_bar_home_handle_" + tone + "_color_bright");
            return id == 0 ? fallback : resources.getColor(id, null);
        }
    }

    private NavigationQuickSwitchPreview(Class<?> thumbnail, SharedPreferences prefs) throws ReflectiveOperationException {
        Class<?> base = thumbnail;
        while (true) {
            try {
                base.getDeclaredMethod("getTaskView");
                break;
            } catch (NoSuchMethodException absent) {
                base = base.getSuperclass();
                if (!View.class.isAssignableFrom(base)) throw absent;
            }
        }
        taskView = base.getDeclaredMethod("getTaskView");
        taskView.setAccessible(true);
        taskIds = method(taskView.getReturnType(), "getTaskIds", int[].class);
        systemUiFlags = method(base, "getSysUiStatusNavFlags", int.class);
        Method thumbnailImage;
        try { thumbnailImage = method(base, "getThumbnail", Bitmap.class); }
        catch (NoSuchMethodException absent) { thumbnailImage = null; }
        getThumbnail = thumbnailImage;
        Method get;
        Field description;
        try {
            get = taskView.getReturnType().getMethod("getTask");
            description = get.getReturnType().getField("taskDescription");
            if (description.getType() != TaskDescription.class) description = null;
        } catch (NoSuchMethodException | NoSuchFieldException unavailable) {
            get = null;
            description = null;
        }
        getTask = get;
        taskDescription = description;
        Method recents;
        Method taskSize;
        try {
            recents = taskView.getReturnType().getMethod("getRecentsView");
            taskSize = method(recents.getReturnType(), "getLastComputedTaskSize", Rect.class);
        } catch (NoSuchMethodException unsupported) {
            recents = null;
            taskSize = null;
        }
        getRecentsView = recents;
        getTaskSize = taskSize;
        try {
            var root = Class.forName("android.view.ViewRootImpl", false, thumbnail.getClassLoader());
            viewRoot = method(View.class, "getViewRootImpl", root);
            rootSurface = method(root, "getSurfaceControl", SurfaceControl.class);
            bufferLayer = method(SurfaceControl.Builder.class, "setBLASTLayer", SurfaceControl.Builder.class);
            setBuffer = method(SurfaceControl.Transaction.class, "setBuffer", SurfaceControl.Transaction.class,
                    SurfaceControl.class, HardwareBuffer.class);
        } catch (ReflectiveOperationException | LinkageError unavailable) { setBuffer = null; }
        reload(prefs);
    }

    static NavigationQuickSwitchPreview install(NavigationFollowModule module, ClassLoader loader,
                                                 ArrayList<HookHandle> hooks) {
        for (String name : THUMBNAILS) {
            var installed = new ArrayList<HookHandle>();
            try {
                Class<?> thumbnail = Class.forName(name, false, loader);
                Class<?> receiver = Class.forName("android.view.InputEventReceiver", false, loader);
                Class<?> monitor = Class.forName("android.view.BatchedInputEventReceiver", false, loader);
                Method draw = method(thumbnail, "onDraw", void.class, Canvas.class);
                Method input = method(receiver, "dispatchInputEvent", void.class, int.class, InputEvent.class);
                SharedPreferences prefs = module.getRemotePreferences(NavigationFollowModule.GROUP);
                var preview = new NavigationQuickSwitchPreview(thumbnail, prefs);
                installed.add(module.hook(input).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    if (preview.enabled && monitor.isInstance(chain.getThisObject())
                            && chain.getArg(1) instanceof MotionEvent event
                            && event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)) preview.observe(event);
                    return chain.proceed();
                }));
                installed.add(module.hook(draw).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    preview.draw((View) chain.getThisObject(), (Canvas) chain.getArg(0));
                    return result;
                }));
                SharedPreferences.OnSharedPreferenceChangeListener listener = (updated, key) -> preview.reload(updated);
                prefs.registerOnSharedPreferenceChangeListener(listener);
                preview.preferenceListener = listener;
                preview.installHomeState(module, loader, installed);
                preview.installOverviewState(module, loader, installed);
                hooks.addAll(installed);
                return preview;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                installed.forEach(HookHandle::unhook);
            }
        }
        return null;
    }

    private SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;

    private void installHomeState(NavigationFollowModule module, ClassLoader loader, ArrayList<HookHandle> installed) {
        try {
            Class<?> launcherType = Class.forName("com.android.launcher3.Launcher", false, loader);
            Class<?> activityType = Class.forName("com.android.launcher3.statemanager.StatefulActivity", false, loader);
            Class<?> stateType = Class.forName("com.android.launcher3.LauncherState", false, loader);
            normalStateField = stateType.getField("NORMAL");
            isInStableState = method(activityType, "isInStableState", boolean.class, stateType);
            try {
                Class<?> baseState = Class.forName("com.android.launcher3.statemanager.BaseState", false, loader);
                isInState = method(activityType, "isInState", boolean.class, baseState);
            } catch (ClassNotFoundException | NoSuchMethodException unavailable) { isInState = null; }
            try { getOverviewPanel = launcherType.getMethod("getOverviewPanel"); }
            catch (NoSuchMethodException unavailable) { getOverviewPanel = null; }
            installed.add(module.hook(method(Activity.class, "onResume", void.class))
                    .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (launcherType.isInstance(chain.getThisObject())) {
                    Activity activity = (Activity) chain.getThisObject();
                    launcher = new WeakReference<>(activity);
                    registerPositionReceiver(activity);
                    ui.post(this::prepareGestureGeometry);
                }
                return chain.proceed();
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            isInStableState = null;
        }
    }

    private void installOverviewState(NavigationFollowModule module, ClassLoader loader, ArrayList<HookHandle> installed) {
        try {
            Class<?> view = Class.forName("com.android.quickstep.views.LauncherRecentsView", false, loader);
            Class<?> baseState = Class.forName("com.android.launcher3.statemanager.BaseState", false, loader);
            Class<?> launcherState = Class.forName("com.android.launcher3.LauncherState", false, loader);
            Field overviewUi = launcherState.getField("overviewUi");
            installed.add(module.hook(method(view, "onStateTransitionComplete", void.class, baseState))
                    .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                Object state = chain.getArg(0);
                if (restingHost != null && launcherState.isInstance(state)) {
                    if (!overviewUi.getBoolean(state)) applyRestingAlpha(0f);
                    else if (gestureMotion == Kind.ENTER_RECENTS && !hideInOverview) applyRestingAlpha(1f);
                }
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            // A new gesture still clears the layer when the OEM state callback isn't available.
        }
    }

    private void registerPositionReceiver(Context context) {
        if (registeredPositionReceiver) return;
        registeredPositionReceiver = true;
        try {
            context.getApplicationContext().registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context receiverContext, Intent intent) {
                    if (!SYSTEM_UI.equals(getSentFromPackage())) return;
                    if (NavigationQuickSwitchHandle.ACTION.equals(intent.getAction())) {
                        long id = intent.getLongExtra("gesture", -1);
                        if (id > 0 && id == bottomRequested) {
                            bottomOwned = id;
                            invalidateThumbnails();
                        }
                        return;
                    }
                    if (RESTORE.equals(intent.getAction())) {
                        if (!tracking) {
                            if (restingSurface != null) {
                                restingReleased = true;
                                applyRestingAlpha(0f);
                            } else releaseResting();
                        }
                        return;
                    }
                    if (!POSITION.equals(intent.getAction())) return;
                    int width = intent.getIntExtra("width", 0);
                    int height = intent.getIntExtra("height", 0);
                    int offset = intent.getIntExtra("bottom_offset", 0);
                    if (width <= 0 || height <= 0 || offset < -height / 10 || offset > height / 10) return;
                    var position = new RestingPosition(width, height, offset);
                    if (position.equals(restingPosition)) return;
                    restingPosition = position;
                    if (alpha > 0f) thumbnails.keySet().forEach(View::invalidate);
                    if (Log.isLoggable(NativeNavigationLaunch.TRACE, Log.DEBUG))
                        Log.d(NativeNavigationLaunch.TRACE, "received resting handle bottom offset=" + offset);
                }
            }, restingIntents(), HANDOFF_PERMISSION, ui, Context.RECEIVER_EXPORTED);
        } catch (RuntimeException | LinkageError unavailable) {
            // Some firmware only supports the resource-based preview position.
        }
    }

    private static IntentFilter restingIntents() {
        var filter = new IntentFilter(POSITION);
        filter.addAction(NavigationQuickSwitchHandle.ACTION);
        filter.addAction(RESTORE);
        return filter;
    }

    private boolean atHome(long at) {
        Activity activity = launcher.get();
        if (activity == null || isInStableState == null) return false;
        boolean focused = activity.hasWindowFocus();
        boolean returning = hasHomeFocusGrace(homeCommittedAt, at);
        if (!focused && !returning) return false;
        try {
            // Reading the static state before Launcher's first start runs its initializer too early.
            if (normalState == null) normalState = normalStateField.get(null);
            return (boolean) isInStableState.invoke(activity, normalState)
                    || returning && isInState != null && (boolean) isInState.invoke(activity, normalState);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            isInStableState = null;
            return false;
        }
    }

    static boolean hasHomeFocusGrace(long committedAt, long touchAt) {
        return committedAt >= 0 && touchAt >= committedAt && touchAt - committedAt < HOME_FOCUS_GRACE_MS;
    }

    private void reload(SharedPreferences prefs) {
        Map<String, ?> values = prefs.getAll();
        style = NavigationAppearance.from(values);
        enabled = NavigationTransitionMotion.enabled(values);
        hideInOverview = Boolean.TRUE.equals(values.get(NavigationFollowModule.OVERVIEW_IOS));
        if (!enabled) ui.post(() -> { homeCommittedAt = -1L; clear(); applyRestingAlpha(0f); });
        else if (hideInOverview) ui.post(() -> applyRestingAlpha(0f));
    }

    void recentsStarted(int taskId) {
        ui.post(() -> {
            if (!enabled || fromHome) return;
            boolean sourceChanged = outgoingTask != taskId;
            float previousAlpha = alpha;
            recents = true;
            restingReleased = false;
            outgoingTask = taskId;
            retainedAlpha = 0f;
            ui.removeCallbacks(clear);
            if (!tracking) ui.postDelayed(clear, 900);
            updateAlpha();
            // A newly carried task must stop drawing its preview even if the opacity did not change.
            if (sourceChanged && alpha > 0f && alpha == previousAlpha) invalidateThumbnails();
        });
    }

    private void observe(MotionEvent event) {
        var touch = new Touch(event.getActionMasked(), event.getRawX(), event.getRawY(),
                event.getDownTime(), event.getEventTime());
        if (ui.getLooper().isCurrentThread()) observe(touch);
        else ui.post(() -> observe(touch));
    }

    private void observe(Touch touch) {
        if (!enabled || (touch.action == MotionEvent.ACTION_DOWN
                ? touch.downTime <= touchDownTime : touch.downTime != touchDownTime)) return;
        switch (touch.action) {
            case MotionEvent.ACTION_DOWN -> {
                touchDownTime = touch.downTime;
                prepareGestureGeometry();
                ui.removeCallbacks(clear);
                boolean home = atHome(touch.eventTime);
                if (!home && bottomRequested > 0 && isNavigationTouch(touch.y))
                    signalBottom(false, true);
                bottomRequested = bottomOwned = -1;
                // Quickstep can reuse the same Recents animation for the next physical swipe.
                // The page brought in by the first swipe is still drawn as a thumbnail.
                retainedAlpha = !home && !tracking && (recents && outgoingTask >= 0 || fromHome)
                        && isNavigationTouch(touch.y) ? alpha : 0f;
                if (retainedAlpha > 0f && Log.isLoggable(NativeNavigationLaunch.TRACE, Log.DEBUG))
                    Log.d(NativeNavigationLaunch.TRACE, "continued quick switch thumbnail alpha=" + retainedAlpha);
                fromHome = home;
                if (home) resetOutgoingTask();
                pendingGestureTarget = null;
                restingReleased = false;
                boolean keepOverviewHandle = gestureMotion == Kind.ENTER_RECENTS && restingHost != null
                        && !isNavigationTouch(touch.y);
                if (!keepOverviewHandle) gestureMotion = Kind.QUICK_SWITCH;
                if (restingFade != null) {
                    restingFade.cancel();
                    restingFade = null;
                }
                if (!keepOverviewHandle) {
                    ui.removeCallbacks(expireResting);
                    applyRestingAlpha(0f);
                }
                downX = touch.x;
                downY = touch.y;
                dx = dy = 0;
                tracking = true;
                updateAlpha();
            }
            case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (!tracking) return;
                dx = touch.x - downX;
                dy = touch.y - downY;
                if (!fromHome && stock != null && isNavigationTouch(downY)
                        && dx >= 14f * stock.density && dx >= Math.abs(dy) * 1.4f
                        && hasHomeFocusGrace(homeCommittedAt, touch.eventTime) && atHome(touch.eventTime)) {
                    fromHome = true;
                    resetOutgoingTask();
                }
                if (retainedAlpha > 0f && stock != null && isVerticalDrag(dx, dy, stock.density))
                    retainedAlpha = 0f;
                if (touch.action == MotionEvent.ACTION_MOVE) updateBottomGesture();
                updateAlpha();
                if (touch.action == MotionEvent.ACTION_UP) {
                    tracking = false;
                    if (bottomRequested > 0) signalBottom(false, false);
                    if (pendingGestureTarget != null) {
                        gestureMotion = pendingGestureTarget;
                        pendingGestureTarget = null;
                    }
                    ui.postDelayed(clear, 900);
                }
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> clear();
            default -> { }
        }
    }

    private void resetOutgoingTask() {
        recents = false;
        outgoingTask = -1;
        retainedAlpha = 0f;
        homeCommittedAt = -1L;
    }

    Kind gestureMotion() { return gestureMotion; }

    float overviewWidth(int fullWidth) {
        float width = overviewWidth / (float) fullWidth;
        return NavigationTransitionMotion.isCardWidth(width) ? width : 0f;
    }

    void gestureTarget(String target) {
        long committedAt = SystemClock.uptimeMillis();
        Runnable work = () -> {
            if (!enabled) return;
            Kind destination = switch (target) {
                case "RECENTS" -> Kind.ENTER_RECENTS;
                case "HOME" -> Kind.CLOSE_HOME;
                default -> Kind.QUICK_SWITCH;
            };
            if (destination != Kind.QUICK_SWITCH && bottomRequested > 0) {
                signalBottom(false, true);
                bottomRequested = bottomOwned = -1;
            }
            homeCommittedAt = destination == Kind.CLOSE_HOME ? committedAt : -1L;
            if (destination == Kind.ENTER_RECENTS) prepareGestureGeometry();
            // Some launchers choose a destination before the last touch event reaches this observer.
            if (tracking && isNavigationTouch(downY)) pendingGestureTarget = destination;
            else gestureMotion = destination;
            if (Log.isLoggable(NativeNavigationLaunch.TRACE, Log.DEBUG))
                Log.d(NativeNavigationLaunch.TRACE, "navigation gesture target " + target);
        };
        if (ui.getLooper().isCurrentThread()) work.run();
        else ui.post(work);
    }

    void restingAlpha(SurfaceControl.Transaction transaction, float gain) {
        if (!enabled || hideInOverview) return;
        SurfaceControl layer = restingSurface;
        if (layer != null && layer.isValid()) {
            transaction.setAlpha(layer, gain);
            return;
        }
        Runnable work = () -> {
            if (restingReleased) return;
            if (restingFade != null) {
                restingFade.cancel();
                restingFade = null;
            }
            applyRestingAlpha(gain);
            ui.removeCallbacks(expireResting);
            if (gain > 0f) ui.postDelayed(expireResting, 1400);
        };
        if (ui.getLooper().isCurrentThread()) work.run();
        else ui.post(work);
    }

    boolean fadeRestingForOpen(SurfaceControl.Transaction transaction, float alpha, boolean cardLaidOut) {
        if (restingHost == null || hideInOverview) return false;
        if (cardLaidOut) restingAlpha(transaction, 1f - alpha);
        return true;
    }

    private void applyRestingAlpha(float gain) {
        if (gain == 0f) {
            SurfaceControl layer = restingSurface;
            restingSurface = null;
            if (layer != null) {
                try (var tx = new SurfaceControl.Transaction()) {
                    if (layer.isValid()) tx.reparent(layer, null).apply();
                } finally { layer.release(); }
            } else if (restingHost != null) restingHost.getOverlay().remove(restingHandle);
            restingHost = null;
        } else if (restingHost == null) {
            Activity activity = launcher.get();
            View decor = activity == null ? null : activity.getWindow().peekDecorView();
            if (decor == null || decor.getHeight() <= 0 || stock == null) return;
            restingHost = decor;
            restingHandle.setBounds(0, 0, decor.getWidth(), decor.getHeight());
            if (!createRestingSurface(decor, gain)) decor.getOverlay().add(restingHandle);
        } else if (restingSurface != null && restingSurface.isValid()) {
            try (var tx = new SurfaceControl.Transaction()) {
                tx.setAlpha(restingSurface, gain).apply();
            }
        }
        restingHandle.gain = gain;
        restingHandle.invalidateSelf();
    }

    private boolean createRestingSurface(View decor, float gain) {
        if (setBuffer == null) return false;
        SurfaceControl layer = null;
        Bitmap pixels = null, hardware = null;
        try {
            Object root = viewRoot.invoke(decor);
            if (root == null || !(rootSurface.invoke(root) instanceof SurfaceControl parent) || !parent.isValid())
                return false;
            int height = Math.min(decor.getHeight(), Math.round(stock.density * 64));
            int top = decor.getHeight() - height;
            pixels = Bitmap.createBitmap(decor.getWidth(), height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(pixels);
            canvas.translate(0f, -top);
            restingHandle.gain = 1f;
            restingHandle.draw(canvas);
            hardware = pixels.copy(Bitmap.Config.HARDWARE, false);
            var builder = new SurfaceControl.Builder().setName("COSOverviewRestingHandle").setParent(parent);
            bufferLayer.invoke(builder);
            layer = builder.build();
            try (var tx = new SurfaceControl.Transaction(); var buffer = hardware.getHardwareBuffer()) {
                setBuffer.invoke(tx, layer, buffer);
                tx.setLayer(layer, Integer.MAX_VALUE).setPosition(layer, 0f, top)
                        .setAlpha(layer, gain).setVisibility(layer, true).apply();
            }
            Context context = decor.getContext();
            var options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
            context.sendBroadcast(new Intent(RESTING_LAYER).setPackage(SYSTEM_UI)
                    .putExtra("layer", layer).putExtra("created", SystemClock.uptimeMillis()),
                    HANDOFF_PERMISSION, options.toBundle());
            restingSurface = layer;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (layer != null) {
                try (var tx = new SurfaceControl.Transaction()) {
                    if (layer.isValid()) tx.reparent(layer, null).apply();
                } finally { layer.release(); }
            }
            return false;
        } finally {
            if (hardware != null) hardware.recycle();
            if (pixels != null) pixels.recycle();
        }
    }

    private void releaseResting() {
        if (restingHandle.gain == 0f || restingReleased) return;
        if (restingSurface != null) {
            applyRestingAlpha(0f);
            return;
        }
        restingReleased = true;
        ui.removeCallbacks(expireResting);
        restingFade = ValueAnimator.ofFloat(restingHandle.gain, 0f);
        restingFade.setDuration(160);
        restingFade.setInterpolator(new android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f));
        restingFade.addUpdateListener(value -> applyRestingAlpha((float) value.getAnimatedValue()));
        restingFade.start();
    }

    static boolean isVerticalDrag(float dx, float dy, float density) {
        return Math.abs(dy) >= 14f * density && Math.abs(dx) < Math.abs(dy) * 1.4f;
    }

    static boolean isHorizontalDrag(float dx, float dy, float density) {
        return Math.abs(dx) >= 12f * density && Math.abs(dx) >= 1.4f * Math.abs(dy);
    }

    static boolean shouldRequestBottomPanel(boolean fromHome, float dx, float dy, float density) {
        return fromHome && dx > 0f && isHorizontalDrag(dx, dy, density);
    }

    static float previewAlpha(float dx, float dy, float density, float retainedAlpha) {
        float horizontal = Math.abs(dx);
        if (horizontal < Math.abs(dy) * 1.4f)
            return isVerticalDrag(dx, dy, density) ? 0f : retainedAlpha;
        return Math.max(retainedAlpha, NavigationHandleVisibility.ease(horizontal, 14f * density, 52f * density));
    }

    private boolean isNavigationTouch(float y) {
        return stock != null && stock.screenWidth < stock.screenHeight
                && y >= stock.screenHeight - 28f * stock.density && ValueAnimator.areAnimatorsEnabled();
    }

    private void updateAlpha() {
        float next = 0f;
        if ((fromHome ? dx > 0f : recents || retainedAlpha > 0f) && isNavigationTouch(downY))
            next = previewAlpha(dx, dy, stock.density, retainedAlpha);
        if (alpha == next) return;
        if (alpha == 0f && Log.isLoggable(NativeNavigationLaunch.TRACE, Log.DEBUG))
            Log.d(NativeNavigationLaunch.TRACE, "quick switch thumbnail handle fromHome=" + fromHome);
        alpha = next;
        invalidateThumbnails();
    }

    private void updateBottomGesture() {
        if (!isNavigationTouch(downY) || gestureMotion != Kind.QUICK_SWITCH
                || pendingGestureTarget != null && pendingGestureTarget != Kind.QUICK_SWITCH) return;
        if (bottomRequested < 0 && shouldRequestBottomPanel(fromHome, dx, dy, stock.density)) {
            // App-origin swipes already carry the source handle, even before a
            // rotated destination is published. Only Home needs this stand-in.
            bottomRequested = SystemClock.uptimeMillis();
            signalBottom(true, false);
        } else if (bottomRequested > 0 && isVerticalDrag(dx, dy, stock.density)) {
            signalBottom(false, true);
            bottomRequested = bottomOwned = -1;
            invalidateThumbnails();
        }
    }

    private void signalBottom(boolean begin, boolean cancelled) {
        Activity activity = launcher.get();
        if (activity == null) return;
        try {
            var options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
            activity.sendBroadcast(new Intent(NavigationQuickSwitchHandle.ACTION).setPackage(SYSTEM_UI)
                    .putExtra("gesture", bottomRequested).putExtra("begin", begin).putExtra("cancelled", cancelled)
                    .putExtra("rotation", stockRotation),
                    HANDOFF_PERMISSION, options.toBundle());
        } catch (RuntimeException | LinkageError ignored) { }
    }

    private void invalidateThumbnails() {
        thumbnails.keySet().forEach(View::invalidate);
    }

    private void clear() {
        if (tracking && bottomRequested > 0) signalBottom(false, true);
        bottomRequested = bottomOwned = -1;
        tracking = recents = false;
        pendingGestureTarget = null;
        fromHome = false;
        outgoingTask = -1;
        retainedAlpha = 0f;
        ui.removeCallbacks(clear);
        updateAlpha();
    }

    private void prepareGestureGeometry() {
        Activity activity = launcher.get();
        if (activity == null) return;
        View decor = activity.getWindow().peekDecorView();
        if (decor != null) readStock(decor);
        try {
            if (getOverviewPanel != null) rememberOverviewWidth(getOverviewPanel.invoke(activity));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            getOverviewPanel = null;
        }
    }

    private void readStock(View view) {
        var display = view.getDisplay();
        if (display == null) return;
        int rotation = display.getRotation();
        if (stock != null && stockRotation == rotation) return;
        try {
            stock = Stock.read(view);
            stockRotation = rotation;
        }
        catch (Resources.NotFoundException | android.content.pm.PackageManager.NameNotFoundException unsupported) {
            enabled = false;
        }
    }

    private void rememberOverviewWidth(Object overview) throws ReflectiveOperationException {
        if (getTaskSize != null && overview != null && getTaskSize.getDeclaringClass().isInstance(overview)
                && getTaskSize.invoke(overview) instanceof Rect size && size.width() > 0)
            overviewWidth = size.width();
    }

    private void draw(View thumbnail, Canvas canvas) throws ReflectiveOperationException {
        if (!enabled || !ui.getLooper().isCurrentThread()) return;
        registerPositionReceiver(thumbnail.getContext());
        thumbnails.put(thumbnail, Boolean.TRUE);
        if (stock == null) {
            readStock(thumbnail);
            if (!enabled) return;
            updateAlpha();
        }
        if (getTaskSize != null && thumbnail.isShown() && taskView.invoke(thumbnail) instanceof View task)
            rememberOverviewWidth(getRecentsView.invoke(task));
        if (alpha <= 0f || stock == null || stock.width <= 0 || stock.height <= 0
                || bottomOwned > 0 && bottomOwned == bottomRequested) return;
        Object task = taskView.invoke(thumbnail);
        if (task == null || !(taskIds.invoke(task) instanceof int[] ids)) return;
        int previewId = -1;
        for (int id : ids) {
            if (id < 0) continue;
            if (id == outgoingTask || previewId >= 0) return;
            previewId = id;
        }
        if (previewId < 0) return;
        int flags = (int) systemUiFlags.invoke(thumbnail);
        if ((flags & 3) == 0 || thumbnail.getWidth() <= 0 || thumbnail.getHeight() <= 0) return;
        Bitmap bitmap = getThumbnail != null && getThumbnail.invoke(thumbnail) instanceof Bitmap image
                && !image.isRecycled() ? image : null;
        int gestureOrientation = NavigationTransitionEdge.orientation(stock.screenWidth, stock.screenHeight);
        if (NavigationTransitionEdge.differentOrientations(gestureOrientation,
                NavigationTransitionEdge.orientation(thumbnail.getWidth(), thumbnail.getHeight()))
                || bitmap != null && NavigationTransitionEdge.differentOrientations(gestureOrientation,
                NavigationTransitionEdge.orientation(bitmap.getWidth(), bitmap.getHeight()))) {
            // The launcher thumbnail may already contain a rotated task. Keep only the
            // platform's orientation-aware gesture handle during that switch.
            return;
        }
        boolean lightBackground = lightBackground(bitmap, task, previewId, flags);
        if (alpha == 1f) sendPreviewTone(thumbnail.getContext(), previewId, lightBackground);
        float scale = thumbnail.getWidth() / (float) stock.screenWidth;
        var appearance = style;
        float length = stock.width * (appearance.enabled() ? appearance.lengthPercent() / 100f : 1f) * scale;
        float left = (thumbnail.getWidth() - length) / 2;
        var resting = appearance.shape(stock.width, stock.screenHeight, stock.height, stock.height,
                stock.bottom, stock.radius, stock.density);
        int offset = restingPosition == null ? 0 : restingPosition.offsetFor(stock);
        var shape = NavigationAppearance.projectToCard(resting, stock.screenHeight, thumbnail.getHeight(), offset);
        int color = appearance.activeColor(lightBackground ? stock.dark : stock.light, lightBackground ? 1f : 0f);
        paint.setColor(color);
        paint.setAlpha(Math.round(paint.getAlpha() * alpha));
        canvas.drawRoundRect(left, shape.top(), left + length, shape.bottom(), resting.radius() * scale,
                shape.radius(), paint);
    }

    void rememberTone(int taskId, boolean light) {
        windowTones.put(toneKey(taskId), light);
    }

    private void sendPreviewTone(Context context, int taskId, boolean light) {
        long now = SystemClock.uptimeMillis();
        SentTone prior = sentTones.get(taskId);
        if (prior != null && prior.light == light && (now - prior.at < 600 || !tracking)) return;
        sentTones.put(taskId, new SentTone(light, now));
        try {
            var options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
            context.sendBroadcast(new Intent(HANDOFF).setPackage(SYSTEM_UI)
                    .putExtra("task_id", taskId).putExtra("light", light), HANDOFF_PERMISSION, options.toBundle());
        } catch (RuntimeException | LinkageError ignored) {
            // Firmware without the authenticated signal keeps the native appearance fallback.
        }
    }

    private static String toneKey(int taskId) {
        int night = Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night + "/" + taskId;
    }

    private boolean lightBackground(Bitmap bitmap, Object taskView, int taskId, int flags)
            throws ReflectiveOperationException {
        // The snapshot flags can lag an app that changes its bar after applying the current theme.
        Boolean pictured = thumbnailTone(bitmap);
        if (pictured != null) return pictured;
        if ((flags & 1) != 0) return true;
        Boolean observed = windowTones.get(toneKey(taskId));
        if (observed != null) return observed;
        if (taskDescription == null) return false;
        Object task = getTask.invoke(taskView);
        return task != null && taskDescription.get(task) instanceof TaskDescription description
                && Boolean.TRUE.equals(NavigationAppearance.lightOpaqueBackground(description.getNavigationBarColor()));
    }

    private Boolean thumbnailTone(Bitmap bitmap) {
        if (bitmap == null || bitmap.getWidth() < 24 || bitmap.getHeight() < 48) return null;
        if (!thumbnailTones.containsKey(bitmap) && sampling == null) {
            sampling = bitmap;
            CompletableFuture.supplyAsync(() -> NavigationAppearance.sampleTaskFooter(bitmap)).whenComplete((tone, error) -> ui.post(() -> {
                thumbnailTones.put(bitmap, error == null ? tone : null);
                sampling = null;
                if (alpha > 0f) thumbnails.keySet().forEach(View::invalidate);
            }));
        }
        return thumbnailTones.get(bitmap);
    }

}
