package dev.lsposed.fluidcloud;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Projects the session's selected native slot into the system-owned keyguard bar. */
public final class LockCapsuleHost implements ViewTreeObserver.OnPreDrawListener, DisplayManager.DisplayListener {
    private static WeakReference<LockCapsuleHost> current = new WeakReference<>(null);
    private final HookEntry module;
    private final ClassLoader loader;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LockCapsuleSources sources;
    private final Method inflate, stateChanged;
    private final Field showing, occluded, bouncer, leaving;
    private WeakReference<Object> state = new WeakReference<>(null);
    private ViewGroup bar;
    private View nativeContainer;
    private PowerManager power;
    private DisplayManager displays;
    private LockCapsuleSurface surface;
    private LockCapsuleContent frame;
    private final LockCapsuleSwipe swipe = new LockCapsuleSwipe();
    private NativeCapsuleSelection.Pill gestureStart;
    private String observedKey;
    private WeakReference<View> observedPill = new WeakReference<>(null);
    private boolean pixelsDirty;
    private final Rect cutout = new Rect();
    private final int[] location = new int[2];
    private int width, height, shift, leftGuard, rightGuard;
    private boolean panoramic, supportsAod, ambient, wasReady, queued, disabled, rowsDirty;
    private boolean controlsOpen, recording;
    private String lastRender;
    private int lastWidth, lastHeight;
    private Method panoramaEnabled;
    private long lastDraw;
    private final Runnable refresh = () -> {
        queued = false;
        try { update(); }
        catch (RuntimeException | LinkageError failure) { failed(); }
    };

    LockCapsuleHost(HookEntry module, ClassLoader loader) throws ReflectiveOperationException {
        this.module = module;
        this.loader = loader;
        Class<?> view = Reflect.type(loader,"com.android.systemui.statusbar.phone.KeyguardStatusBarView");
        Class<?> controller = Reflect.type(loader,"com.android.systemui.statusbar.policy.KeyguardStateControllerImpl");
        inflate = Reflect.method(view,"onFinishInflate",void.class);
        stateChanged = Reflect.method(controller,"notifyKeyguardState",void.class,boolean.class,boolean.class);
        showing = Reflect.field(controller,"mShowing",boolean.class);
        occluded = Reflect.field(controller,"mOccluded",boolean.class);
        bouncer = Reflect.field(controller,"mPrimaryBouncerShowing",boolean.class);
        leaving = Reflect.field(controller,"mKeyguardGoingAway",boolean.class);
        sources = new LockCapsuleSources(module, loader);
    }

    void install() {
        installSwipe();
        module.hook(stateChanged).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            state = new WeakReference<>(chain.getThisObject());
            if (!Boolean.TRUE.equals(chain.getArg(0)) || Boolean.TRUE.equals(chain.getArg(1))) {
                if (!Boolean.TRUE.equals(chain.getArg(0))) sources.reset();
                changed(true);
            } else changed(false);
            return result;
        });
        module.hook(inflate).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            register((ViewGroup) chain.getThisObject());
            return result;
        });
        sources.install(() -> {
            // This callback precedes the notification stack's layout. Its visibility
            // flags are authoritative on the next pre-draw, not during the mutation.
            rowsDirty = true;
            if (bar != null && !disabled && (wasReady || surface != null)) bar.invalidate();
        }, () -> changed(false));
        try {
            String name = "com.oplus.systemui.aod.display.SmoothTransitionController";
            Class<?> type = Reflect.type(loader, name);
            Class<?> ui = Reflect.type(loader, name + "$SmoothTransitionUiState");
            Method change = Reflect.method(type, "updateCurrentUiState", void.class, ui, boolean.class);
            panoramaEnabled = Reflect.method(type, "isPanoramicAodEnable", boolean.class, Context.class);
            module.hook(change).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                String next = ((Enum<?>)chain.getArg(0)).name();
                boolean nextAmbient = "PANORAMIC_AOD".equals(next);
                if (panoramic != nextAmbient) {
                    panoramic = nextAmbient;
                    if (module.mediaWaves != null) module.mediaWaves.ambientChanged(panoramic);
                    if (!panoramic) shift = 0;
                    changed(true);
                }
                return chain.proceed();
            });
            Class<?> controller = Reflect.type(loader,"com.oplus.systemui.aod.controller.PanoramicAODUIDeBurnInControllerImpl");
            Method offset = Reflect.method(controller,"performAodUpdate",void.class);
            module.hook(offset).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (panoramic && module.lockOptions.aod() && bar != null && surface != null) {
                    int limit = Math.round(2 * bar.getResources().getDisplayMetrics().density);
                    shift = shift <= 0 ? limit : -limit;
                    bar.invalidate();
                }
                return result;
            });
            supportsAod = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.info("Panoramic AOD transition or positioning unavailable");
        }
        current = new WeakReference<>(this);
        module.report(DiagnosticPoint.LOCK_CAPSULE, DiagnosticPoint.State.INSTALLED);
        module.report(DiagnosticPoint.AOD_CAPSULE, supportsAod ? DiagnosticPoint.State.INSTALLED : DiagnosticPoint.State.UNSUPPORTED);
    }

    private void installSwipe() {
        try {
            Class<?> shade = Reflect.type(loader,"com.android.systemui.shade.NotificationShadeWindowView");
            Method dispatch = Reflect.method(shade,"dispatchTouchEvent",boolean.class,MotionEvent.class);
            if (dispatch.getDeclaringClass() != shade) throw new NoSuchMethodException("Shade dispatch");
            module.hook(dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                MotionEvent event = (MotionEvent) chain.getArg(0);
                if (bar != null && event != null && chain.getThisObject() == bar.getRootView()
                        && (swipe.tracking() || event.getActionMasked() == MotionEvent.ACTION_DOWN)) {
                    try { observeSwipe(event); }
                    catch (RuntimeException | LinkageError unavailable) { cancelSwipe(); }
                }
                return chain.proceed();
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.info("Keyguard swipe observation unavailable");
        }
    }

    private void cancelSwipe() { swipe.reset(); gestureStart = null; }
    private void observeSwipe(MotionEvent event) {
        if (frame == null || !frame.switchable(ambient || panoramic) || surface == null
                || surface.getVisibility() != View.VISIBLE || !module.lockOptions.lock()
                || !allowed() || stockVisible(nativeContainer) || !surface.nativeReady()) {
            cancelSwipe();
            return;
        }
        boolean down = event.getActionMasked() == MotionEvent.ACTION_DOWN;
        if (down) gestureStart = frame.pill();
        boolean inside = false;
        if (down) {
            surface.getLocationOnScreen(location);
            float x = event.getRawX()-location[0], y = event.getRawY()-location[1];
            inside = x >= 0 && x < surface.getWidth() && y >= 0 && y < surface.getHeight();
        }
        int direction = swipe.observe(event,frame.pill().equals(gestureStart),inside,
                ViewConfiguration.get(bar.getContext()).getScaledTouchSlop(),
                24*bar.getResources().getDisplayMetrics().density);
        if (!swipe.tracking()) gestureStart = null;
        if (direction >= 0 && sources.slide(frame.pill(),direction)) {
            changed(false);
            bar.invalidate();
        }
    }

    @SuppressLint("DiscouragedApi")
    private void register(ViewGroup root) {
        int id = root.getResources().getIdentifier("keyguard_seeding_card_container", "id", "com.android.systemui");
        View container = id == 0 ? null : root.findViewById(id);
        if (container == null) {
            module.report(DiagnosticPoint.LOCK_CAPSULE, DiagnosticPoint.State.UNSUPPORTED);
            return;
        }
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { attach(root, container); }
            @Override public void onViewDetachedFromWindow(View view) { if (bar == view) detach(); }
        });
        if (root.isAttachedToWindow()) attach(root, container);
    }

    private void attach(ViewGroup root, View container) {
        if (root.getDisplay() == null || root.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) return;
        detach();
        bar = root;
        nativeContainer = container;
        disabled = false;
        power = root.getContext().getSystemService(PowerManager.class);
        displays = root.getContext().getSystemService(DisplayManager.class);
        root.getViewTreeObserver().addOnPreDrawListener(this);
        if (displays != null) displays.registerDisplayListener(this, main);
        changed(false);
    }

    private void detach() {
        if (bar == null) return;
        clear();
        if (displays != null) displays.unregisterDisplayListener(this);
        if (bar.getViewTreeObserver().isAlive()) bar.getViewTreeObserver().removeOnPreDrawListener(this);
        bar = null;
        nativeContainer = null;
        wasReady = false;
        width = height = leftGuard = rightGuard = 0;
    }

    void configure() { changed(true); }
    void mediaChanged(Object owner, String action) {
        if (!module.lockOptions.enabled()) return;
        if (Looper.myLooper() != main.getLooper()) { main.post(() -> mediaChanged(owner, action)); return; }
        sources.media(owner, action);
        changed(false);
    }
    void changed(boolean revoke) {
        if (Looper.myLooper() != main.getLooper()) { main.post(() -> changed(revoke)); return; }
        if (revoke) {
            clear();
            wasReady = false;
        }
        if (disabled || bar == null || !module.lockOptions.enabled()) return;
        main.removeCallbacks(refresh);
        queued = true;
        if (revoke) main.postAtFrontOfQueue(refresh);
        else main.post(refresh);
    }

    boolean keepOnSleep() {
        if (bar == null || disabled || !module.lockOptions.enabled()) return false;
        try {
            boolean aod = supportsAod && Boolean.TRUE.equals(Reflect.call(panoramaEnabled, null, bar.getContext()));
            return aod && module.lockOptions.aod() || !aod && module.lockOptions.lock();
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    private boolean allowed() {
        if (disabled || controlsOpen && !panoramic || module.desktopPresenting()
                || bar == null || !bar.isShown() || bar.getWindowVisibility() != View.VISIBLE
                || power == null || nativeContainer == null || !nativeContainer.isAttachedToWindow()) return false;
        Display display = bar.getDisplay();
        Object owner = state.get();
        if (owner == null || display == null || display.getDisplayId() != Display.DEFAULT_DISPLAY
                || !(boolean)Reflect.get(showing, owner) || (boolean)Reflect.get(occluded, owner)
                || (boolean)Reflect.get(bouncer, owner) || (boolean)Reflect.get(leaving, owner)) return false;
        int mode = display.getState();
        return module.lockOptions.visible(panoramic, supportsAod, mode, power.isInteractive());
    }

    private boolean stockVisible(View view) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0 || view.getWidth() == 0) return false;
        if (view.getClass().getName().equals(NativeCapsuleAppearance.VIEWS + "CapsuleContainer")) return true;
        if (view instanceof ViewGroup children)
            for (int i=0;i<children.getChildCount();i++) if (stockVisible(children.getChildAt(i))) return true;
        return false;
    }

    private void update() {
        if (!allowed() || stockVisible(nativeContainer) || bar.getWidth() <= 0 || bar.getHeight() <= 0) {
            wasReady = false;
            clear();
            return;
        }
        var source = module.nativeCapsules();
        observedKey = source == null ? null : source.selectedKey();
        var selected = source == null ? null : source.selected();
        observedPill = new WeakReference<>(selected == null ? null : selected.view());
        LockCapsuleContent content = sources.current(panoramic,selected);
        if (content == null) { clear(); return; }
        long now = SystemClock.elapsedRealtime();
        boolean resize = width != bar.getWidth() || height != bar.getHeight();
        long delay = module.lockOptions.delay(panoramic, !resize && ambient == panoramic && content.sameSource(frame)
                        && surface != null && surface.nativeReady(),
                pixelsDirty || content.changed(frame), content.important(frame), now-lastDraw);
        if (delay < 0) return;
        if (delay > 0) {
            main.removeCallbacks(refresh);
            queued = true;
            main.postDelayed(refresh, delay);
            return;
        }
        if (resize) {
            width = bar.getWidth();
            height = bar.getHeight();
            leftGuard = 0;
            rightGuard = width;
            cutout.setEmpty();
            bar.getLocationOnScreen(location);
            var hole = bar.getDisplay().getCutout();
            if (hole != null) {
                cutout.set(hole.getBoundingRectTop());
                cutout.offset(-location[0],-location[1]);
                if (cutout.width() > width/4 || cutout.centerX() < width/4 || cutout.centerX() > width*3/4) cutout.setEmpty();
            }
        }
        if (surface == null) {
            surface = new LockCapsuleSurface(bar.getContext());
            surface.failure = this::failed;
        }
        var waves = module.mediaWaves;
        var template = waves == null || content.nativePill() || content.mediaPlayer() == null ? null : waves.lockTemplate();
        if (template != null && !template.fits(width,bar.getDisplay().getRotation(),height)) template = null;
        if (panoramic && !ambient && waves != null) waves.lockTarget(null);
        pixelsDirty = false;
        recording = true;
        try {
            if (!surface.bind(content, module.config, panoramic, module.lockOptions.opacity(), width, height,
                    cutout, waves, template, sources.showIndicators(content,panoramic))) {
                clear();
                return;
            }
            if (source != null && content.nativePill()) {
                var area = source.lockBounds(content.pill().view(),width,height);
                surface.nativePlacement(area);
            }
        } finally { recording = false; }
        ambient = panoramic;
        frame = content;
        lastDraw = now;
        if (surface.getParent() == null) bar.getOverlay().add(surface);
        position();
        String render = (ambient ? "ambient " : "keyguard ") + (content.nativePill() ? "native"
                : content.mediaPlayer() != null ? template != null ? "media-layout" : "media"
                : content.nativeMini()!=null ? "mini" : "converted");
        if (!render.equals(lastRender)) {
            lastRender = render;
            module.info("Lock capsule rendering " + render);
        }
    }

    private void position() {
        if (surface == null) return;
        boolean visible = surface.place(width, height, leftGuard, rightGuard, ambient ? shift : 0);
        surface.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        if (module.mediaWaves != null) module.mediaWaves.lockTarget(visible && surface.liveWave() ? surface : null);
    }

    public static void controlCenter(float progress) {
        LockCapsuleHost host = current.get();
        if (host == null || !Float.isFinite(progress)) return;
        boolean open = progress > 0;
        if (host.controlsOpen == open) return;
        host.controlsOpen = open;
        if (!host.panoramic && host.module.lockOptions.lock()) host.changed(open);
    }

    // Stock chronometers and third-party templates can invalidate descendants
    // without going through any of the plugin's own drawable callbacks.
    void sourceTraversal(NativeCapsuleSource source) {
        if (recording || disabled || !wasReady || bar == null) return;
        try {
            var slot = source.selected();
            if (!java.util.Objects.equals(observedKey,source.selectedKey())
                    || observedPill.get() != (slot == null ? null : slot.view())) {
                if (surface != null) clear();
                changed(false);
                return;
            }
            if (frame == null || !frame.nativePill() || queued) return;
            if (ambient && module.lockOptions.mode() == LockCapsuleOptions.FREEZE) return;
            if (source.pending(frame.pill().view())) nativeChanged(frame.pill().view(),false);
        } catch (RuntimeException | LinkageError unavailable) { failed(); }
    }

    void nativeChanged(View source, boolean layout) {
        if (recording || disabled || !wasReady || bar == null || Looper.myLooper() != main.getLooper()) return;
        if (layout) {
            pixelsDirty = true;
            if (!queued) changed(false);
            return;
        }
        if (frame == null || !frame.nativePill() || ambient && module.lockOptions.mode() == LockCapsuleOptions.FREEZE) return;
        View pill = frame.pill().view();
        for (View v=source; v!=null; v=v.getParent() instanceof View parent ? parent : null) {
            if (v != pill) continue;
            if (!ambient) surface.invalidate();
            else if (!queued) { pixelsDirty = true; changed(false); }
            break;
        }
    }

    public static boolean present(View root) {
        LockCapsuleHost host = current.get();
        return host != null && host.bar == root && host.surface != null;
    }
    public static boolean ambient(View root) {
        LockCapsuleHost host = current.get();
        return host != null && host.bar == root && host.panoramic;
    }

    public static Rect bounds(View root, int left, int right) {
        LockCapsuleHost host = current.get();
        if (host == null || root != host.bar || host.surface == null) return null;
        if (host.leftGuard != left || host.rightGuard != right) {
            host.leftGuard = left;
            host.rightGuard = right;
            host.position();
        }
        var view = host.surface;
        return view.getVisibility() == View.VISIBLE ? new Rect(view.getLeft(),view.getTop(),view.getRight(),view.getBottom()) : null;
    }

    @Override public boolean onPreDraw() {
        if (disabled || !module.lockOptions.enabled()) return true;
        try {
            boolean hadSurface = surface != null;
            boolean ready = allowed() && !stockVisible(nativeContainer);
            if (!ready) {
                if (surface != null) clear();
            } else if (rowsDirty || !wasReady || selectionChanged() || lastWidth != bar.getWidth() || lastHeight != bar.getHeight()
                    || surface != null && ambient != panoramic) {
                rowsDirty = false;
                main.removeCallbacks(refresh);
                refresh.run();
            } else if (surface != null && ambient) position();
            lastWidth = bar.getWidth();
            lastHeight = bar.getHeight();
            wasReady = ready;
            // The icon listener may have run first. Let it reserve the new width before drawing.
            if (ready && hadSurface != (surface != null)) return false;
        } catch (RuntimeException | LinkageError unavailable) { failed(); }
        return true;
    }

    private boolean selectionChanged() {
        var source = module.nativeCapsules();
        return !java.util.Objects.equals(observedKey,source == null ? null : source.selectedKey())
                || frame != null && frame.pill() != null && !frame.pill().current()
                || surface != null && !surface.nativeReady();
    }

    private void failed() {
        disabled = true;
        clear();
        module.report(panoramic ? DiagnosticPoint.AOD_CAPSULE : DiagnosticPoint.LOCK_CAPSULE, DiagnosticPoint.State.FAILED);
    }

    private void clear() {
        cancelSwipe();
        pixelsDirty = false;
        if (surface != null && module.mediaWaves != null) module.mediaWaves.lockTarget(null);
        if (queued) main.removeCallbacks(refresh);
        queued = false;
        frame = null;
        if (surface != null) {
            surface.clear();
            bar.getOverlay().remove(surface);
            surface = null;
        }
    }

    @Override public void onDisplayAdded(int id) { }
    @Override public void onDisplayRemoved(int id) {
        if (id == Display.DEFAULT_DISPLAY) { wasReady = false; clear(); }
    }
    @Override public void onDisplayChanged(int id) {
        if (id != Display.DEFAULT_DISPLAY || !module.lockOptions.enabled()) return;
        if (bar == null || bar.getDisplay() == null || bar.getDisplay().getState() == Display.STATE_OFF) {
            wasReady = false;
            clear();
        } else changed(false);
    }
}
