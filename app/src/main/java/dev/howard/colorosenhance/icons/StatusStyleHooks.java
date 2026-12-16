package dev.howard.colorosenhance.icons;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.BiConsumer;

/** Registration is limited to IconManager's icon slots and the status bar battery. */
final class StatusStyleHooks {
    private final XposedModule module;
    private final Handler main;
    private final BiConsumer<String, Throwable> warn;
    private final BiConsumer<View, Boolean> radioChanged;
    private final java.util.function.Consumer<View> drawTarget;
    private final Set<View> sharedHosts = Collections.newSetFromMap(new WeakHashMap<>());
    private Method sharedDispatch;
    private final Method measured;
    private final Set<Method> installed = new HashSet<>();
    private final WeakHashMap<View, Rect> omitted = new WeakHashMap<>();
    private final Runnable changed = this::refreshNetwork;
    private final StatusSignals signals;
    private final StatusIconPainter painter;
    private final LockscreenVfx wake;
    private final StackedSignalState stacked = new StackedSignalState();
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener batteryListener =
            (prefs, key) -> readBatterySettings(prefs);
    private android.content.SharedPreferences batteryPreferences;
    private boolean active;
    private final Set<View> inDraw = Collections.newSetFromMap(new WeakHashMap<>());

    StatusStyleHooks(XposedModule module, Handler main, ClassLoader loader, Method inAreas, BiConsumer<String, Throwable> warn,
                     java.util.function.Consumer<View> drawTarget, BiConsumer<View, Boolean> radioChanged)
            throws NoSuchMethodException {
        this.module = module;
        this.main = main;
        this.warn = warn;
        this.radioChanged = radioChanged;
        this.drawTarget = drawTarget;
        measured = IconReflection.method(View.class, "setMeasuredDimension", int.class, int.class);
        signals = new StatusSignals(main, changed, this::refreshPower, this::refreshRinger);
        painter = new StatusIconPainter(new IconArtwork(module.getModuleApplicationInfo().sourceDir), signals, stacked);
        wake = new LockscreenVfx(Handler.createAsync(main.getLooper()), painter::wakeDetail);
        wake.install(module, loader);
        try {
            batteryPreferences = module.getRemotePreferences(com.howard.batterypercentweight.PreferenceKeys.GROUP);
            batteryPreferences.registerOnSharedPreferenceChangeListener(batteryListener);
            readBatterySettings(batteryPreferences);
        } catch (RuntimeException ignored) { /* Remain usable with default iOS text. */ }
        // A stable connection may never recompose after the user enables the feature.
        // Observe the first native binding even when all custom styles are still off.
        stacked.install(module, loader, main, changed);
        observeDoze(loader);
        try {
            Class<?> type = Class.forName("com.oplus.systemui.statusbar.pipeline.battery.ui.view.StatBatteryMeterView", false, loader);
            Method inflate = IconReflection.method(type, "onFinishInflate");
            module.hook(inflate).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (type.isInstance(chain.getThisObject())) register((View) chain.getThisObject(), "battery");
                return result;
            });
            Method dark = IconReflection.optional(type, "onDarkChanged", ArrayList.class, float.class, int.class);
            if (dark != null) module.hook(dark).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View view = (View) chain.getThisObject();
                var item = painter.items.get(view);
                if (item != null && "battery".equals(item.slot)) {
                    float intensity = batteryDark(inAreas, chain.getArg(0), view, (float) chain.getArg(1));
                    boolean changed = Float.compare(item.batteryDark, intensity) != 0;
                    item.batteryDark = intensity;
                    if ((item.setTint((int) chain.getArg(2), false) || changed) && active && painter.active("battery"))
                        view.invalidate();
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // The native icon group discovery also finds panel batteries on older versions.
        }
    }

    @android.annotation.SuppressLint("PrivateApi") // Optional SystemUI host method, resolved only inside its process.
    private void observeDoze(ClassLoader loader) {
        String keyguard = "com.android.systemui.keyguard.";
        observeScreen(loader, keyguard + "WakefulnessLifecycle", "dispatchStartedGoingToSleep", true, int.class);
        observeScreen(loader, keyguard + "WakefulnessLifecycle", "dispatchStartedWakingUp", false, int.class);
        observeScreen(loader, keyguard + "ScreenLifecycle", "dispatchScreenTurningOff", true);
        observeScreen(loader, keyguard + "ScreenLifecycle", "dispatchScreenTurningOn", false);
        try {
            Class<?> type = Class.forName("com.android.systemui.statusbar.StatusBarStateControllerImpl", false, loader);
            Method amount = IconReflection.method(type, "setDozeAmountInternal", float.class);
            module.hook(amount).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                float value = (float) chain.getArg(0);
                if (Looper.myLooper() == main.getLooper()) painter.dozeAmount(value);
                else main.post(() -> painter.dozeAmount(value));
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // VFX samples are independent of the doze tint callback.
        }
    }

    private void observeScreen(ClassLoader loader, String type, String method, boolean sleep, Class<?>... params) {
        try {
            var event = IconReflection.method(Class.forName(type, false, loader), method, params);
            module.hook(event).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (Looper.myLooper() == main.getLooper()) onScreen(sleep);
                else main.post(() -> onScreen(sleep));
                return chain.proceed();
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Lifecycle entry points vary independently across ColorOS builds.
        }
    }

    private void onScreen(boolean sleep) {
        wake.screen(sleep);
    }

    // Match StatBatteryMeterView: the incoming intensity can belong to a
    // different region. If the dispatcher is unavailable use the actual tint.
    static float batteryDark(Method inAreas, Object regions, View view, float intensity) {
        if (!Float.isFinite(intensity) || !(regions instanceof Collection<?> areas)) return Float.NaN;
        if (!areas.isEmpty()) {
            if (inAreas == null) return Float.NaN;
            try {
                if (!Boolean.TRUE.equals(inAreas.invoke(null, areas, view))) return 0;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) { return Float.NaN; }
        }
        return Math.clamp(intensity, 0f, 1f);
    }

    private void readBatterySettings(android.content.SharedPreferences prefs) {
        try {
            var value = com.howard.batterypercentweight.TypographySettings.from(prefs.getAll());
            main.post(() -> {
                if (painter.batteryText.equals(value)) return;
                painter.batteryText = value;
                if (active) painter.items.forEach((view, item) -> {
                    if ("battery".equals(item.slot)) {
                        item.recorded = null;
                        view.invalidate();
                    }
                });
            });
        } catch (RuntimeException ignored) { /* Retain the last valid settings. */ }
    }

    void configure(IconStyles styles, int source, StatusIconConfig display) {
        wake.enable(display.enabled() && display.wakeContrast() && !styles.equals(IconStyles.STOCK));
        if (styles.equals(painter.styles) && signals.source == source
                && painter.display.hidden().equals(display.hidden()) && painter.display.enabled() == display.enabled()
                && painter.display.keyguardFollow() == display.keyguardFollow()
                && painter.display.shadeOnly().equals(display.shadeOnly())) return;
        painter.display = display;
        signals.source = source;
        painter.styles = styles;
        active = source != 0 || !styles.equals(IconStyles.STOCK) || display.hidden("network","HOME");
        scheduleTransfer();
        stacked.hideArrows(styles.has(IconStyles.Flag.NO_MOBILE_DATA));
        omitted.forEach((view, previous) -> {
            Rect current = view.getClipBounds();
            if (current != null && current.isEmpty()) view.setClipBounds(previous);
            view.invalidate();
        });
        omitted.clear();
        for (var entry : List.copyOf(painter.items.entrySet())) {
            View host = entry.getKey();
            if (host == null) continue;
            entry.getValue().release();
            signals.update(host.getContext(), styles);
            prepare(host, entry.getValue().slot);
            refresh(host);
        }
    }

    boolean merged() { return active && painter.styles.has(IconStyles.Flag.MERGE); }
    StatusIconPainter.Item item(View view) { return active ? painter.items.get(view) : null; }

    private void refreshPower() {
        if (!active) return;
        painter.items.forEach((view, item) -> {
            if (!"battery".equals(item.slot) || !painter.active(item.slot)) return;
            if (!view.isShown() || view.getWindowVisibility() != View.VISIBLE) item.batteryMotion = null;
            if (item.cached != null && signals.battery.level() >= 0 && painter.styles.style("battery").ios()) {
                item.recorded = null;
                view.invalidate();
            } else updateContent(view, item);
        });
    }
    private void refreshRinger() {
        if (!active || !painter.active("volume")) return;
        painter.items.forEach((view, item) -> {
            if ("volume".equals(item.slot)) updateContent(view, item);
        });
    }
    void bluetooth(BluetoothStateReader.Display state) {
        if (Objects.equals(painter.bluetooth, state)) return;
        painter.bluetooth = state;
        scheduleTransfer();
        refreshBluetooth();
    }
    private void refreshBluetooth() {
        if (!active || !painter.active("bluetooth")) return;
        painter.items.forEach((view, item) -> {
            if ("bluetooth".equals(item.slot)) updateContent(view, item);
        });
    }
    private void scheduleTransfer() {
        main.removeCallbacks(transfer);
        painter.dimTransfer = false;
        var s = painter.styles;
        if (active && BluetoothStateReader.Display.TRANSFER.equals(painter.bluetooth) && IconParts.pulse(s))
            main.postDelayed(transfer, 500);
    }
    private final Runnable transfer = new Runnable() {
        @Override public void run() {
            painter.dimTransfer = !painter.dimTransfer;
            refreshBluetooth();
            main.postDelayed(this, 500);
        }
    };
    private void refreshNetwork() {
        if (!active) return;
        painter.items.forEach((view, item) -> {
            if (StatusIconPainter.isRadio(item.slot) && painter.active(item.slot)) updateContent(view, item);
        });
    }
    private void updateContent(View host, StatusIconPainter.Item item) {
        if (!host.isAttachedToWindow()) { item.changed(); return; }
        var previous = item.cached;
        var compact = item.compact;
        item.cached = null;
        int height = host.getMeasuredHeight();
        var plan = height > 0 ? painter.prepared(host, item, height) : null;
        if (StatusIconPainter.isRadio(item.slot) && painter.unchangedRadio(previous, plan)) {
            item.cached = previous;
            item.compact = compact;
            return;
        }
        item.recorded = null;
        int width = plan == null ? item.naturalWidth : plan.width();
        if (StatusIconPainter.isRadio(item.slot) || "bluetooth".equals(item.slot))
            radioChanged.accept(host, width != item.lastWidth);
        if (host.getVisibility() != View.GONE && (width != item.lastWidth || height == 0)
                && !host.isLayoutRequested()) host.requestLayout();
        host.invalidate();
    }
    private static void refresh(View view) {
        view.requestLayout();
        view.invalidate();
        if (view.getParent() instanceof View parent) parent.invalidate();
    }
    void register(View view, String slot) {
        register(view,slot,null);
    }
    void register(View view, String slot, String location) {
        if (!StatusIconConfig.validSlot(slot) || "clock".equals(slot) || IconOrder.NOTIFICATIONS.equals(slot)) return;
        slot = DynamicStatusEvents.artwork(view,slot);
        var existing = painter.items.get(view);
        if (existing != null && existing.slot.equals(slot)) {
            if (location != null) existing.keyguard = "KEYGUARD".equals(location);
            return;
        }
        if (existing != null) {
            existing.release();
            if (existing.listener != null) {
                var old = existing.listener.get();
                if (old != null) { view.removeOnAttachStateChangeListener(old); old.onViewDetachedFromWindow(view); }
            }
        }
        var item = new StatusIconPainter.Item(slot);
        item.keyguard = location != null ? "KEYGUARD".equals(location) : existing != null && existing.keyguard;
        painter.items.put(view, item);
        if (StatusIconPainter.isRadio(slot)) {
            var observer = new RadioObserver(view, item);
            item.listener = new java.lang.ref.WeakReference<>(observer);
            view.addOnAttachStateChangeListener(observer);
            if (view.isAttachedToWindow()) observer.onViewAttachedToWindow(view);
        }
        if (active) {
            signals.update(view.getContext(), painter.styles);
            prepare(view, slot);
        }
    }
    boolean tint(View view, int color, boolean modern) {
        var item = painter.items.get(view);
        if (item == null) return true;
        if (item.setTint(color, modern)) {
            if (active && painter.active(item.slot)) view.invalidate();
            return true;
        }
        // For modern radio art the bound tint is authoritative. Other slots
        // may read native drawable state even when the callback color repeats.
        return !active || !item.modernTint || !StatusIconPainter.isRadio(item.slot) || item.recorded == null;
    }
    void shareDispatch(Method dispatch) {
        if (!installed.contains(dispatch)) sharedDispatch = dispatch;
    }
    boolean drawsInGroup(ViewGroup host) { return active && sharedHosts.contains(host); }
    private void prepare(View view, String slot) {
        if (!painter.active(slot)) return;
        try {
            var type = view.getClass();
            var measure = IconReflection.method(type, "onMeasure", int.class, int.class);
            var draw = IconReflection.method(type, view instanceof ViewGroup ? "dispatchDraw" : "onDraw", Canvas.class);
            // Some radio/battery containers inherit ViewGroup.dispatchDraw.
            // Reuse the row hook so unrelated SystemUI groups cross it only once.
            if (draw.equals(sharedDispatch)) {
                drawTarget.accept(view);
                sharedHosts.add(view);
            } else if (installed.add(draw)) module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::draw);
            if (installed.add(measure)) module.hook(measure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (!active || Looper.myLooper() != main.getLooper()) return result;
                        View host = (View) chain.getThisObject();
                        var item = painter.items.get(host);
                        if (item != null && painter.active(item.slot)) {
                            item.naturalWidth = host.getMeasuredWidth();
                            item.layoutPending = false;
                            var plan = painter.prepared(host, item, host.getMeasuredHeight());
                            item.lastWidth = plan == null ? item.naturalWidth : plan.width();
                            if (plan != null && plan.width() != item.naturalWidth)
                                measured.invoke(host, plan.width() | (host.getMeasuredWidthAndState() & View.MEASURED_STATE_MASK),
                                        host.getMeasuredHeightAndState());
                        }
                        return result;
                    });
            if (slot.equals("mobile") || slot.equals("wifi")) markBadges(view);
            if (SpeedStyle.slot(slot)) observeSpeed(type);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { warn.accept("图标样式", error); }
    }

    // The OEM only tints its child TextViews. Our replacement lives on the host.
    // Re-measure a changed reading before the row is drawn, including its panel mirrors.
    private void observeSpeed(Class<?> type) {
        for (Method method : type.getDeclaredMethods()) {
            boolean reading = method.getName().equals("applyNetworkState");
            if ((!reading && !method.getName().equals("setIconTint")) || method.getParameterCount() != 1
                    || method.getReturnType() != void.class || !installed.add(method)) continue;
            module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (active && painter.styles.speed().enabled() && Looper.myLooper() == main.getLooper()
                        && chain.getThisObject() instanceof View host) {
                    var item = painter.items.get(host);
                    if (item != null && SpeedStyle.slot(item.slot)) {
                        if (!reading) host.invalidate();
                        else if (host.getVisibility() == View.VISIBLE && (item.cached == null ||
                                IconReflection.read(host, "mSpeed") instanceof Number n && n.longValue() != item.speed))
                            updateContent(host, item);
                    }
                }
                return result;
            });
        }
    }
    // Only the bound radio views need a bridge for changes made inside a
    // skipped native subtree. Avoid intercepting every SystemUI invalidation.
    private final class RadioObserver implements View.OnAttachStateChangeListener, android.view.ViewTreeObserver.OnPreDrawListener {
        private final View host;
        private final StatusIconPainter.Item item;
        private final ArrayList<View> sources = new ArrayList<>();
        private android.view.ViewTreeObserver tree;
        private int previous;
        RadioObserver(View host, StatusIconPainter.Item item) { this.host = host; this.item = item; }
        @Override public void onViewAttachedToWindow(View view) {
            item.changed();
            tree = view.getViewTreeObserver();
            if (!"stacked_mobile".equals(item.slot)) collect(view);
            previous = signature();
            tree.addOnPreDrawListener(this);
            if (active && !main.hasCallbacks(changed)) main.post(changed);
        }
        private void collect(View view) {
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i));
            } else if (view instanceof android.widget.ImageView || view instanceof android.widget.TextView) {
                sources.add(view);
            }
        }
        @Override public void onViewDetachedFromWindow(View view) {
            if (tree != null && tree.isAlive()) tree.removeOnPreDrawListener(this);
            tree = null;
            sources.clear();
            item.release();
            if (active && !main.hasCallbacks(changed)) main.post(changed);
        }
        private int signature() {
            int hash = host.getVisibility();
            for (int i = 0; i < sources.size(); i++) {
                View child = sources.get(i);
                if (omitted.containsKey(child) && !(child instanceof android.widget.TextView)) continue;
                hash = hash * 31 + child.getVisibility();
                if (child instanceof android.widget.ImageView icon) {
                    var drawable = icon.getDrawable();
                    hash = hash * 31 + System.identityHashCode(drawable);
                    if (drawable != null) hash = hash * 31 + drawable.getLevel();
                } else if (child instanceof android.widget.TextView text)
                    hash = hash * 31 + text.getText().hashCode();
            }
            return hash;
        }
        @Override public boolean onPreDraw() {
            if (!active || !painter.active(item.slot)) return true;
            int current = signature();
            if (current != previous) {
                previous = current;
                if (!main.hasCallbacks(changed)) main.post(changed);
            }
            return true;
        }
    }

    private void markBadges(View root) {
        var item = painter.items.get(root);
        markBadges(root, item != null && painter.hidden(item, "network"));
    }
    private void markBadges(View root, boolean hideType) {
        if (!(root instanceof ViewGroup group)) return;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            String name = "";
            if (child.getId() != View.NO_ID) try { name = child.getResources().getResourceEntryName(child.getId()); }
            catch (android.content.res.Resources.NotFoundException ignored) { }
            if (omit(painter.styles, name) || hideType && typeBadge(name)) {
                // A cached parent display list can bypass drawChild on the next frame.
                // Clip only the badge RenderNode without touching the OEM visibility state.
                if (!omitted.containsKey(child)) omitted.put(child, child.getClipBounds());
                drawTarget.accept(group);
                child.setClipBounds(new Rect());
                child.invalidate();
            } else markBadges(child,hideType);
        }
    }
    private static boolean typeBadge(String name) {
        return switch (name) {
            case "mobile_type", "mobile_type_image", "mobile_type_text", "mobile_type_alone", "mobile_type_container" -> true;
            default -> false;
        };
    }
    static boolean omit(IconStyles styles, String name) {
        return switch (name) {
            case "wifi_left", "wifi_left_tv" -> styles.has(IconStyles.Flag.NO_WIFI_VERSION);
            case "wifi_inout", "wifi_in", "wifi_out" -> styles.has(IconStyles.Flag.NO_WIFI_DATA);
            case "data_inout", "data_inout_alone", "mobile_in", "mobile_out" -> styles.has(IconStyles.Flag.NO_MOBILE_DATA);
            default -> styles.has(IconStyles.Flag.NO_TYPE) && typeBadge(name);
        };
    }
    boolean skip(View child) { return active && !omitted.isEmpty() && omitted.containsKey(child); }

    Object draw(XposedInterface.Chain chain) throws Throwable {
        if (!active || Looper.myLooper() != main.getLooper()) return chain.proceed();
        View host = (View) chain.getThisObject();
        var item = painter.items.get(host);
        if (item == null || !painter.active(item.slot) || !inDraw.add(host)) return chain.proceed();
        Canvas canvas = (Canvas) chain.getArg(0);
        int save = canvas.save();
        try {
            var plan = painter.prepared(host, item, host.getHeight());
            int width = plan == null ? item.naturalWidth : plan.width();
            if (width != item.lastWidth && !item.layoutPending && !host.isLayoutRequested()) {
                item.layoutPending = true;
                host.post(() -> {
                    if (item.layoutPending && active && host.isAttachedToWindow()) host.requestLayout();
                    item.layoutPending = false;
                });
            }
            if (plan == null) return chain.proceed();
            plan = item.displayed(plan);
            if (plan.main() != null && plan.main().original() == host) {
                var b = plan.main().box();
                float scale = painter.styles.style(item.slot).size() / 100f;
                canvas.translate(b.x() + b.width() / 2, b.y() + b.height() / 2);
                canvas.scale(scale, scale);
                canvas.translate(-host.getWidth() / 2f, -host.getHeight() / 2f);
                return chain.proceed();
            }
            return painter.draw(canvas, host, item, plan) ? null : chain.proceed();
        } finally {
            canvas.restoreToCount(save);
            inDraw.remove(host);
        }
    }
}
