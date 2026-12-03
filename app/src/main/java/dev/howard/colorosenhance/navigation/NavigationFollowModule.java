package dev.howard.colorosenhance.navigation;

import android.content.SharedPreferences;
import android.util.Log;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.migration.PackageActivation;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;

/** Lets WindowManager's recents transition carry the real navigation bar surface. */
public final class NavigationFollowModule extends XposedModule {
    public static final String GROUP = "navigation";
    public static final String OVERVIEW_IOS = "overview_ios_style";
    public static final String HIDE_HOME_HANDLE = "hide_handle_on_home";
    private static final String SYSTEM_UI = "com.android.systemui";
    private boolean systemServer, systemUi, initialized;
    private volatile boolean enabled;
    private volatile boolean iosOverview;
    private volatile boolean hideHomeHandle;
    private volatile boolean observed;
    private boolean reportedFailure;
    private SharedPreferences preferences;
    private SharedPreferences.OnSharedPreferenceChangeListener listener;
    private NavigationRenderSurface renderSurface;
    private NativeNavigationOverview overview;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        if (!PackageActivation.allowed(() -> getRemotePreferences("integration"))) return;
        systemServer = param.isSystemServer();
        systemUi = !systemServer && SYSTEM_UI.equals(param.getProcessName());
    }

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        if (!systemServer || initialized) return;
        initialized = true;
        install(param.getClassLoader(), DiagnosticPoint.NAVIGATION_FOLLOW);
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!systemUi || initialized || !param.isFirstPackage() || !SYSTEM_UI.equals(param.getPackageName())) return;
        initialized = true;
        install(param.getClassLoader(), DiagnosticPoint.NAVIGATION_HANDLE);
        new NativeNavigationAppearance(this).install(param.getClassLoader());
    }

    private void install(ClassLoader loader, DiagnosticPoint point) {
        var hooks = new ArrayList<HookHandle>();
        try {
            preferences = getRemotePreferences(GROUP);
            listener = (prefs, key) -> refresh(point);
            preferences.registerOnSharedPreferenceChangeListener(listener);
            if (systemServer) installWindowPolicy(loader, hooks);
            else installHandlePolicy(loader, hooks);
            refresh(point);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            hooks.forEach(HookHandle::unhook);
            if (preferences != null && listener != null) preferences.unregisterOnSharedPreferenceChangeListener(listener);
            enabled = false;
            DiagnosticReporter.report(point, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(point, unavailable);
            log(Log.WARN, "COSNavigation", "Navigation follow interface unavailable", unavailable);
        }
    }

    private void refresh(DiagnosticPoint point) {
        boolean next;
        boolean ios;
        boolean hideHome;
        try {
            next = preferences.getBoolean("enabled", false);
            ios = preferences.getBoolean(OVERVIEW_IOS, false);
            hideHome = preferences.getBoolean(HIDE_HOME_HANDLE, false);
        } catch (RuntimeException unavailable) {
            next = false;
            ios = false;
            hideHome = false;
        }
        boolean changed = enabled != next;
        boolean styleChanged = iosOverview != ios || hideHomeHandle != hideHome;
        if (changed) observed = false;
        enabled = next;
        iosOverview = ios;
        hideHomeHandle = hideHome;
        if (changed && renderSurface != null) renderSurface.refresh();
        if ((changed || styleChanged) && overview != null) overview.refresh();
        DiagnosticReporter.report(point, observed ? DiagnosticPoint.State.ACTIVE
                : next ? DiagnosticPoint.State.WAITING : DiagnosticPoint.State.INSTALLED);
    }

    private void installWindowPolicy(ClassLoader loader, ArrayList<HookHandle> hooks) throws ReflectiveOperationException {
        Class<?> transition = Class.forName("com.android.server.wm.Transition", false, loader);
        Class<?> display = Class.forName("com.android.server.wm.DisplayContent", false, loader);
        Class<?> policy = Class.forName("com.android.server.wm.DisplayPolicy", false, loader);
        Class<?> window = Class.forName("com.android.server.wm.WindowState", false, loader);
        Class<?> info = Class.forName("android.window.TransitionInfo", false, loader);
        Method start = method(transition, "handleLegacyRecentsStartBehavior", void.class, display, info);
        Method restore = method(transition, "legacyRestoreNavigationBarFromApp", void.class);
        Method attach = method(policy, "shouldAttachNavBarToAppDuringTransition", boolean.class);
        Method displayId = method(policy, "getDisplayId", int.class);
        Method keyguard = method(policy, "isKeyguardShowing", boolean.class);
        Method gestures = method(policy, "hasSideGestures", boolean.class);
        Method navigationBar = method(policy, "getNavigationBar", window);
        if (!deoptimize(start)) throw new IllegalStateException("Recents policy call may be inlined");
        var inRecents = new ThreadLocal<Boolean>();
        var handoff = NativeNavigationHandoff.install(this, loader, transition, display, policy, window, restore, hooks);
        hooks.add(hook(attach).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
            Object stock = chain.proceed();
            if (!enabled || !Boolean.TRUE.equals(inRecents.get())) return stock;
            try {
                Object owner = chain.getThisObject();
                if ((int) displayId.invoke(owner) == Display.DEFAULT_DISPLAY
                        && !(boolean) keyguard.invoke(owner) && (boolean) gestures.invoke(owner)
                        && navigationBar.invoke(owner) != null) {
                    observe(DiagnosticPoint.NAVIGATION_FOLLOW);
                    return true;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                reportFailure(DiagnosticPoint.NAVIGATION_FOLLOW, failure);
            }
            return stock;
        }));
        hooks.add(hook(start).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
            if (!enabled) return chain.proceed();
            Boolean previous = inRecents.get();
            inRecents.set(true);
            var startFrame = handoff == null ? null : handoff.begin(chain.getThisObject(), chain.getArg(0));
            try { return chain.proceed(); }
            finally {
                if (startFrame != null) handoff.end(startFrame);
                if (previous == null) inRecents.remove();
                else inRecents.set(previous);
            }
        }));
        // Restoration and cancellation remain owned by WindowManager.
        DiagnosticReporter.detail(DiagnosticPoint.NAVIGATION_FOLLOW, DiagnosticPoint.State.READY,
                start.getName() + "/" + restore.getName());
    }

    private void installHandlePolicy(ClassLoader loader, ArrayList<HookHandle> hooks) throws ReflectiveOperationException {
        String prefix = "com.oplus.systemui.navigationbar.gesture.sidegesture.";
        Class<?> handle = Class.forName(prefix + "OplusNavigationHandle", false, loader);
        Class<?> controller = Class.forName(prefix + "animator.OplusHandleAnimatorController", false, loader);
        Field source = field(controller, "oplusNavigationHandle", handle);
        Field keyguard = field(handle, "isKeyguardShowing", boolean.class);
        installHandleMotionHook(loader, hooks, controller, source, keyguard,
                "OplusHandleOldAnimType", "doHandleOldAnimator", "StartUpTransitionAnim", false,
                "StartLeftTransitionAnim", "StartRightTransitionAnim");
        installHandleMotionHook(loader, hooks, controller, source, keyguard,
                "OplusHandleAnimType", "doHandleAnimator", "StartFollowYHandAnim", true, "StartFollowXHandAnim");
        if (hooks.isEmpty()) throw new NoSuchMethodException("ColorOS gesture handle animator");
        renderSurface = NavigationRenderSurface.install(this, loader, hooks, () -> enabled);
        overview = NativeNavigationOverview.install(this, loader, handle, hooks, () -> enabled, () -> iosOverview,
                () -> hideHomeHandle);
        for (String anonymous : new String[]{"$1", "$2"}) {
            try {
                Class<?> listenerType = Class.forName(handle.getName() + anonymous, false, loader);
                deoptimize(method(listenerType, "onScroll", void.class, MotionEvent.class, MotionEvent.class));
            } catch (ClassNotFoundException | NoSuchMethodException unused) {
                // The callback can have a different generated name on another firmware.
            }
        }
    }

    private void installHandleMotionHook(ClassLoader loader, ArrayList<HookHandle> hooks, Class<?> controller,
            Field source, Field keyguard, String enumName, String methodName, String upwardName, boolean withDistance,
            String... horizontalNames) throws ReflectiveOperationException {
        Method dispatch;
        Object upward;
        Object endPress;
        var horizontal = new HashSet<>();
        try {
            Class<?> kind = Class.forName(controller.getPackageName() + "." + enumName, false, loader);
            dispatch = withDistance ? method(controller, methodName, void.class, kind, float.class)
                    : method(controller, methodName, void.class, kind);
            upward = field(kind, upwardName, kind).get(null);
            endPress = withDistance ? field(kind, "EndLongPressAnim", kind).get(null) : null;
            for (String name : horizontalNames) {
                try { horizontal.add(field(kind, name, kind).get(null)); }
                catch (NoSuchFieldException unsupported) { /* Keep handling the other axes. */ }
            }
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException unsupported) { return; }
        hooks.add(hook(dispatch).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
            boolean suppress = false;
            Object animation = chain.getArg(0);
            if (enabled && (horizontal.contains(animation)
                    || (animation == upward && (!withDistance || (float) chain.getArg(1) < 0)))) {
                try {
                    View handle = (View) source.get(chain.getThisObject());
                    Display display = handle == null ? null : handle.getDisplay();
                    suppress = display != null && display.getDisplayId() == Display.DEFAULT_DISPLAY
                            && handle.isShown() && !keyguard.getBoolean(handle);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    reportFailure(DiagnosticPoint.NAVIGATION_HANDLE, failure);
                }
            }
            if (suppress) {
                observe(DiagnosticPoint.NAVIGATION_HANDLE);
                // Preserve the normal transition out of any press feedback.
                return endPress == null ? null : chain.proceed(new Object[]{endPress, 0f});
            }
            return chain.proceed();
        }));
    }

    private void observe(DiagnosticPoint point) {
        if (!enabled || observed) return;
        observed = true;
        DiagnosticReporter.report(point, DiagnosticPoint.State.ACTIVE);
    }

    private void reportFailure(DiagnosticPoint point, Throwable failure) {
        if (reportedFailure) return;
        reportedFailure = true;
        DiagnosticReporter.failure(point, failure);
        log(Log.WARN, "COSNavigation", "Navigation follow deferred to native behavior", failure);
    }

    static Method method(Class<?> owner, String name, Class<?> result, Class<?>... parameters)
            throws NoSuchMethodException {
        Method method = owner.getDeclaredMethod(name, parameters);
        if (method.getReturnType() != result) throw new NoSuchMethodException(name);
        method.setAccessible(true);
        return method;
    }

    static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type) throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }
}
