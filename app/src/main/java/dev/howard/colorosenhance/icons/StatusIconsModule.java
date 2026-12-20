package dev.howard.colorosenhance.icons;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.diagnostics.ProcessCrashGuard;
import dev.lsposed.fluidcloud.CapsuleAvoidance;
import dev.lsposed.fluidcloud.CloudConfig;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BooleanSupplier;

/** ColorOS 16/17 use separate HOME and QS native icon instances. */
public final class StatusIconsModule extends XposedModule {
    private volatile StatusIconConfig config = StatusIconConfig.from(Map.of());
    private final Set<Method> hooked = new HashSet<>();
    private final Map<Class<?>, Method> slotMethods = new HashMap<>();
    private final Set<String> warned = new HashSet<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IconVisibility visibility = new IconVisibility(() -> config);
    private final ShadeProgress progress = new ShadeProgress();
    private SharedPreferences preferences;
    private SharedPreferences.OnSharedPreferenceChangeListener listener;
    private SharedPreferences cloudPreferences;
    private SharedPreferences.OnSharedPreferenceChangeListener cloudListener;
    private boolean allowed, initialized;
    private int diagnosticFraction = -1;
    private final Map<Object,List<String>> homeBlocks = new WeakHashMap<>();
    private Method setBlocks;
    private HomeIconOrder ordering;
    private NativeNotificationOverflow notificationOverflow;
    private NativeStatusClockSize nativeClockSize;
    private StatusStyleHooks styles;
    private final CarrierNames carrierNames = new CarrierNames();
    private ShadeIconOrder shadeOrdering;
    private final Map<Object, java.lang.ref.WeakReference<View>> controlMirrors=new WeakHashMap<>();
    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        if (!dev.howard.colorosenhance.migration.PackageActivation.allowed(this::getRemotePreferences)) return;
        allowed = !param.isSystemServer() && "com.android.systemui".equals(param.getProcessName());
    }
    @Override public void onPackageReady(PackageReadyParam param) {
        if (!allowed || initialized || !param.isFirstPackage() || !"com.android.systemui".equals(param.getPackageName())) return;
        if (!ProcessCrashGuard.allowHooks(this, param)) return;
        initialized = true;
        ClassLoader loader = param.getClassLoader();
        Method inAreas = null;
        try {
            Class<?> dispatcher = Class.forName("com.android.systemui.plugins.DarkIconDispatcher", false, loader);
            inAreas = IconReflection.method(dispatcher, "isInAreas", Collection.class, View.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            warn("图标取色区域", unavailable);
        }
        try { styles = new StatusStyleHooks(this, main, loader, inAreas, this::warn, visibility::trackDrawing, (view, resized) -> {
            if (resized && shadeOrdering != null) shadeOrdering.nativeChanged(view);
            if (resized && view.getParent() instanceof View parent) parent.invalidate();
            orderedTintChanged(view);
        }); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { warn("图标样式", unavailable); }
        for (var point : List.of(DiagnosticPoint.ICON_STYLE, DiagnosticPoint.ICON_RADIO, DiagnosticPoint.ICON_POWER,
                DiagnosticPoint.ICON_SPEED, DiagnosticPoint.ICON_ACCESSORY))
            DiagnosticReporter.report(point, styles == null ? DiagnosticPoint.State.UNSUPPORTED : DiagnosticPoint.State.INSTALLED);
        try {
            preferences = getRemotePreferences(StatusIconConfig.GROUP);
            listener = (prefs, key) -> reload();
            preferences.registerOnSharedPreferenceChangeListener(listener);
            reload();
        } catch (RuntimeException unavailable) { warn("配置通道", unavailable); DiagnosticReporter.report(DiagnosticPoint.ICONS, DiagnosticPoint.State.UNSUPPORTED); return; }
        installOrdering(loader, inAreas);
        installCapsuleAvoidance(loader);
        DiagnosticReporter.report(DiagnosticPoint.ICON_HOME_ORDER, ordering == null
                ? DiagnosticPoint.State.UNSUPPORTED : DiagnosticPoint.State.INSTALLED);
        if (ordering != null) installRightPrivacyFade(loader);
        try {
            notificationOverflow = NativeNotificationOverflow.install(this, loader,
                    () -> config.showsOverflowCount(), row -> ordering == null ? 1 : ordering.notificationScale(row),
                    error -> warn("通知溢出数量", error));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            warn("通知溢出数量", unavailable);
        }
        installNativeClockSize(loader);
        if (ordering != null) NativeStatusClockBounds.install(this, loader, ordering,
                () -> ordering.smartAvoidance() || config.placesSystemIcons() || config.homeAppearance().adjustsLeftBoundaries());
        installSeamless(loader);
        try {
            ShadeBackdropHandoff.install(this, loader, () -> config.enabled() && visibility.seamless());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            log(Log.DEBUG, "StatusIcons", "Native panel backdrop handoff unavailable", missing);
        }
        if(shadeOrdering!=null)installShadeOrdering(loader);
        DiagnosticReporter.report(DiagnosticPoint.ICON_LOCK_ORDER, shadeOrdering == null
                ? DiagnosticPoint.State.UNSUPPORTED : DiagnosticPoint.State.INSTALLED);
        if (shadeOrdering == null) DiagnosticReporter.report(DiagnosticPoint.ICON_SHADE_HANDOFF, DiagnosticPoint.State.UNSUPPORTED);
        installSlots(loader);
        DynamicEventHooks.install(this, loader, () -> config, (view, slot) -> {
            if (styles != null) styles.register(view, slot);
            visibility.lockNativeChanged(view);
            if (shadeOrdering != null) shadeOrdering.nativeChanged(view);
            if (view.getParent() instanceof View parent) parent.invalidate();
            view.requestLayout();
            view.invalidate();
        });
        installHomeOverrides(loader);
        installPanelClock(loader);
        if (ordering != null) {
            try { NotificationClockTransition.install(this, loader, ordering); }
            catch (ReflectiveOperationException | RuntimeException unavailable) {
                warn("通知中心时钟交接", unavailable);
            }
        }
        installBluetooth(loader);
        installSpecials(loader);
        for (boolean lock : new boolean[]{false, true}) {
            var point = lock ? DiagnosticPoint.ICON_LOCK_NAME : DiagnosticPoint.ICON_PANEL_NAME;
            try {
                carrierNames.install(this, loader, lock);
                DiagnosticReporter.report(point, DiagnosticPoint.State.INSTALLED);
            }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                if (lock) {
                    DiagnosticReporter.report(point, DiagnosticPoint.State.UNSUPPORTED);
                    warn("锁屏运营商名称", unavailable);
                } else {
                    // Panel replacement has its own setting and probe. A missing callback
                    // must not pin the general layout probe to PARTIAL.
                    DiagnosticReporter.unavailable(point, unavailable);
                }
            }
        }
        synchronized (warned) { DiagnosticReporter.report(DiagnosticPoint.ICONS, warned.isEmpty() ? DiagnosticPoint.State.INSTALLED : DiagnosticPoint.State.PARTIAL); }
    }
    private void installCapsuleAvoidance(ClassLoader loader) {
        var point = DiagnosticPoint.CAPSULE_AVOIDANCE;
        if (ordering == null) {
            DiagnosticReporter.report(point, DiagnosticPoint.State.UNSUPPORTED);
            return;
        }
        NativeCapsuleAreas installed = null;
        try {
            installed = NativeCapsuleAreas.install(this, loader);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            log(Log.INFO, "StatusIcons", "小胶囊原厂避让接口不可用，保留模块排序避让");
        }
        NativeCapsuleAreas bridge = installed;
        try {
            cloudPreferences = getRemotePreferences(CloudConfig.GROUP);
            Runnable read = () -> {
                try {
                    ordering.avoidance(CapsuleAvoidance.from(cloudPreferences.getAll()), bridge);
                } catch (RuntimeException unavailable) {
                    ordering.avoidance(CapsuleAvoidance.DEFAULT, bridge);
                    DiagnosticReporter.report(point, DiagnosticPoint.State.FAILED);
                }
            };
            cloudListener = (prefs, key) -> {
                if (key == null || key.equals("enabled") || key.startsWith("capsule_")) {
                    main.removeCallbacks(read);
                    main.post(read);
                }
            };
            cloudPreferences.registerOnSharedPreferenceChangeListener(cloudListener);
            DiagnosticReporter.report(point, bridge == null ? DiagnosticPoint.State.PARTIAL : DiagnosticPoint.State.INSTALLED);
            main.post(read);
        } catch (RuntimeException unavailable) {
            DiagnosticReporter.report(point, DiagnosticPoint.State.UNSUPPORTED);
        }
    }
    private void reload() {
        StatusIconConfig previous=config;
        Map<String, ?> values;
        try { values = preferences.getAll(); }
        catch (RuntimeException unavailable) { values = Map.of(); warn("配置读取", unavailable); }
        config = StatusIconConfig.from(values);
        IconStyles next = config.enabled() ? IconStyles.from(values) : IconStyles.STOCK;
        if (styles != null) {
            boolean invalid = values.containsKey(IconStyles.KEY) && next == IconStyles.STOCK && config.enabled();
            DiagnosticReporter.report(DiagnosticPoint.ICON_STYLE, invalid ? DiagnosticPoint.State.FAILED : DiagnosticPoint.State.READY);
            if (invalid) DiagnosticReporter.detail(DiagnosticPoint.ICON_STYLE, DiagnosticPoint.State.FAILED, "invalid_style_snapshot");
        }
        StatusIconConfig current = config;
        MobileDisplay display = config.enabled() ? MobileDisplay.from(values) : MobileDisplay.DEFAULT;
        LockCarrierPolicy lockLayout = LockCarrierPolicy.from(values);
        main.post(()->{
            visibility.lockOrder.configure(lockLayout);
            carrierNames.configure(display);
            if (styles != null) styles.configure(next, display.source(), current);
            visibility.refresh();
            if(ordering!=null)ordering.refresh();
            if(notificationOverflow!=null)notificationOverflow.refresh();
            if(shadeOrdering!=null)shadeOrdering.refresh();
        });
        if(previous.enabled()!=config.enabled() || previous.forceHdHome()!=config.forceHdHome()) main.post(this::refreshHomeOverrides);
    }
    private void installOrdering(ClassLoader loader, Method inAreas){
        try{
            Class<?> container=Class.forName("com.android.systemui.statusbar.phone.StatusIconContainer",false,loader);
            Class<?> state=Class.forName("com.android.systemui.statusbar.phone.StatusIconContainer$StatusIconState",false,loader);
            Method update=IconReflection.method(container,"updateStates");
            Method apply=IconReflection.method(state,"applyToView",View.class);
            Method setX=IconReflection.method(state,"setXTranslation",float.class);
            Method setAlpha=IconReflection.alphaSetter(state);
            var visible=state.getDeclaredField("visibleState");visible.setAccessible(true);
            java.lang.reflect.Field independentAlpha;
            try {
                independentAlpha = state.getDeclaredField("allowIndependentAlphaAnimation");
                independentAlpha.setAccessible(true);
            } catch (NoSuchFieldException older) { independentAlpha = null; }
            var occlusionFade = independentAlpha;
            var adapter=new HomeIconOrder(()->config,update,error->warn("自定义图标排序",error));
            if (styles != null) adapter.styles(styles::item, styles::merged);
            hook(apply).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                if(adapter.placesIcons()&&chain.getArg(0) instanceof View view){
                    if (config.ordersKeyguard()) visibility.lockNativeChanged(view);
                    if(shadeOrdering!=null)shadeOrdering.nativeChanged(view);
                    try{
                        var target=adapter.target(view);
                        if(target!=null){
                            visible.setInt(chain.getThisObject(),target.visible()?0:2);
                            if(target.visible()){
                                // OEM uses positions in this right-side container to size the
                                // notification area. Put left-side positions in drawing only.
                                if(!target.drawOnly())setX.invoke(chain.getThisObject(),target.x());
                                // A left glyph uses the left budget, so a fade requested
                                // for its source coordinates on the right no longer applies.
                                if(target.drawOnly() && occlusionFade!=null)occlusionFade.setBoolean(chain.getThisObject(),false);
                                IconReflection.applyOrderAlpha(setAlpha,chain.getThisObject());
                            }
                        }
                    }catch(ReflectiveOperationException|RuntimeException error){warn("排序动画状态",error);}
                }
                return chain.proceed();
            });
            deoptimize(update);ordering=adapter;visibility.ordering(adapter);
            installNotificationOverflow(loader, adapter);
            if (inAreas != null) installTintRegions(inAreas, adapter);
            log(Log.INFO,"StatusIcons","保留原生索引的左右排序接口已加载");
        }catch(ReflectiveOperationException|RuntimeException error){warn("左右图标排序接口",error);}
    }
    private void installRightPrivacyFade(ClassLoader loader) {
        try {
            Class<?> binder = Class.forName(
                    "com.oplus.systemui.statusbar.pipeline.shared.ui.binder.OplusHomeStatusBarViewBinderImpl", false, loader);
            Class<?> ref = Class.forName("kotlin.jvm.internal.Ref$ObjectRef", false, loader);
            var element = ref.getField("element");
            Method alpha = null;
            for (Method candidate : binder.getDeclaredMethods()) {
                if (java.lang.reflect.Modifier.isStatic(candidate.getModifiers())
                        && candidate.getReturnType().getName().equals("kotlin.Unit")
                        && Arrays.equals(candidate.getParameterTypes(), new Class<?>[]{ref, View.class, binder, float.class})) {
                    if (alpha != null) return;
                    alpha = candidate;
                }
            }
            if (alpha == null) return;
            alpha.setAccessible(true);
            hook(alpha).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (Looper.myLooper() == main.getLooper() && element.get(chain.getArg(0)) instanceof View target
                        && target != chain.getArg(1)) {
                    // Only the privacy event's right-side fade. A fullscreen event
                    // fades the shared contents and still applies to both sides.
                    ordering.privacyEventAlpha(target, (float) chain.getArg(3));
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Firmware without this split event keeps its original alpha path.
        }
    }

    private void installTintRegions(Method inAreas, HomeIconOrder adapter) {
        try {
            Method inArea = IconReflection.method(inAreas.getDeclaringClass(), "isInArea", Rect.class, View.class);
            if (inArea.getReturnType() != boolean.class) return;
            deoptimize(inAreas);
            hook(inArea).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (!config.placesSystemIcons() || Looper.myLooper() != main.getLooper()
                        || !(chain.getArg(0) instanceof Rect region) || region.isEmpty()
                        || !(chain.getArg(1) instanceof View icon)) return chain.proceed();
                int dx = adapter.tintOffset(icon);
                if (dx == 0) return chain.proceed();
                Rect translated = new Rect(region);
                translated.offset(-dx, 0);
                return chain.proceed(new Object[]{translated, icon});
            });
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            warn("左侧图标取色区域", unavailable);
        }
    }
    private void installNotificationOverflow(ClassLoader loader, HomeIconOrder adapter) {
        try {
            Class<?> container = Class.forName("com.android.systemui.statusbar.phone.NotificationIconContainer", false, loader);
            Method width = IconReflection.method(container, "getActualWidth");
            Method update = IconReflection.method(container, "updateState");
            Method right = IconReflection.method(container, "getRightBound");
            Method calculate = IconReflection.method(container, "calculateIconXTranslations");
            if (width.getReturnType() != int.class || update.getReturnType() != void.class
                    || calculate.getReturnType() != void.class || right.getReturnType() != float.class)
                throw new NoSuchMethodException("Notification icon overflow");
            deoptimize(right);
            deoptimize(calculate);
            hook(width).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                int nativeWidth = (int) chain.proceed();
                return chain.getThisObject() instanceof ViewGroup group && Looper.myLooper() == main.getLooper()
                        ? adapter.notificationWidth(group, nativeWidth) : nativeWidth;
            });
            adapter.notificationReflow(update);
            installNotificationDot(loader, adapter);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            warn("通知图标原生溢出", unavailable);
        }
    }
    private void installNotificationDot(ClassLoader loader, HomeIconOrder adapter) {
        try {
            Class<?> icon = Class.forName("com.android.systemui.statusbar.StatusBarIconView", false, loader);
            var radius = icon.getDeclaredField("mStaticDotRadius");
            var iconAmount = icon.getDeclaredField("mIconAppearAmount");
            radius.setAccessible(true);
            iconAmount.setAccessible(true);
            adapter.notificationDot(IconReflection.method(icon, "getVisibleState"), radius);
            hook(IconReflection.method(icon, "onDraw", Canvas.class))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        View child = (View) chain.getThisObject();
                        if (!(child.getParent() instanceof ViewGroup parent) || adapter.notificationGlyphFits(parent, child))
                            return chain.proceed();
                        // An overflow dot or number can fit even while its old app glyph is fading out.
                        float before = iconAmount.getFloat(child);
                        iconAmount.setFloat(child, 0);
                        try { return chain.proceed(); }
                        finally { iconAmount.setFloat(child, before); }
                    });
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            warn("通知溢出图标边界", unavailable);
        }
    }

    private void installHomeOverrides(ClassLoader loader) {
        try {
            Class<?> manager=Class.forName("com.android.systemui.statusbar.phone.ui.IconManager",false,loader);
            setBlocks=IconReflection.method(manager,"setBlockList",List.class);
            hook(setBlocks).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object managerObject=chain.getThisObject();
                String location=String.valueOf(IconReflection.field(managerObject,"mLocation"));
                if(!"HOME".equals(location))return chain.proceed();
                Object input=chain.getArg(0);
                if(!(input instanceof List<?> list) || list.stream().anyMatch(item->!(item instanceof String)))return chain.proceed();
                List<String> original=list.stream().map(String.class::cast).toList();
                homeBlocks.put(managerObject,original);
                return chain.proceed(new Object[]{HomeIconPolicy.effective(original,location,config)});
            });
            log(Log.INFO,"StatusIcons","普通状态栏高清通话策略接口已加载");
        }catch(ReflectiveOperationException | RuntimeException failure){warn("高清通话默认限制",failure);}
    }
    private void refreshHomeOverrides() {
        if(setBlocks==null)return;
        for(var entry:new ArrayList<>(homeBlocks.entrySet())) {
            try {setBlocks.invoke(entry.getKey(),entry.getValue());}
            catch(ReflectiveOperationException | RuntimeException failure){warn("高清通话刷新",failure);}
        }
    }
    private void installPanelClock(ClassLoader loader) {
        try {
            Class<?> header=Class.forName("com.oplus.systemui.separate.OplusQSSimpleHeader",false,loader);
            hook(IconReflection.method(header,"onInit")).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                try {
                    Object owner=chain.getThisObject();
                    View clock=(View)IconReflection.call(owner,"getClockView");
                    visibility.panelClock(clock);
                    log(Log.INFO,"StatusIcons","通知中心时钟过渡接口已加载");
                }catch(ReflectiveOperationException | RuntimeException failure){warn("通知中心时钟",failure);}
                return result;
            });
        }catch(ReflectiveOperationException | RuntimeException failure){warn("通知中心时钟接口",failure);}
    }
    private void installSlots(ClassLoader loader) {
        try {
            Class<?> manager = Class.forName("com.android.systemui.statusbar.phone.ui.IconManager", false, loader);
            Class<?> container = Class.forName("com.android.systemui.statusbar.phone.StatusIconContainer", false, loader);
            Method add = Arrays.stream(manager.getDeclaredMethods()).filter(m -> m.getName().equals("addHolder")
                    && m.getParameterCount() == 4 && m.getParameterTypes()[1] == String.class).findFirst().orElseThrow();
            hook(add).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    ViewGroup group = (ViewGroup) IconReflection.field(chain.getThisObject(), "mGroup");
                    Object location = IconReflection.field(chain.getThisObject(), "mLocation");
                    if (styles != null && result instanceof View view && chain.getArg(1) instanceof String slot)
                        styles.register(view, slot, String.valueOf(location));
                    NativeIconPolicy policy=NativeIconPolicy.read(chain.getThisObject(),group);
                    visibility.group(group, String.valueOf(location),policy);
                    if(ordering!=null&&"HOME".equals(String.valueOf(location)))ordering.group(group,policy);
                    if(shadeOrdering!=null&&Set.of("QS","SHADE_CARRIER_GROUP").contains(String.valueOf(location)))
                        shadeOrdering.group(group,policy);
                    if(Set.of("QS","SHADE_CARRIER_GROUP","KEYGUARD").contains(String.valueOf(location)))
                        registerPanelBattery(group,String.valueOf(location));
                    if(!policy.known())warn("系统图标隐藏策略",new IllegalStateException("Unknown native hide collections"));
                    if (result instanceof View view) installVisibleMethod(view);
                } catch (ReflectiveOperationException | RuntimeException unavailable) { warn("图标容器", unavailable); }
                return result;
            });
            // Native callers can inline isIconVisible; make these two layout decisions observable.
            deoptimize(IconReflection.method(container, "onMeasure", int.class, int.class));
            deoptimize(IconReflection.method(container, "updateStates"));
            log(Log.INFO, "StatusIcons", "原生图标分组接口已加载");
        } catch (ReflectiveOperationException | RuntimeException unavailable) { warn("图标接口", unavailable); }
    }
    private void installVisibleMethod(View view) throws ReflectiveOperationException {
        Method visible = IconReflection.method(view.getClass(), "isIconVisible");
        Method slot = IconReflection.method(view.getClass(), "getSlot");
        Method blocked = IconReflection.method(view.getClass(), "isIconBlocked");
        if (visible.getReturnType() != boolean.class || slot.getReturnType() != String.class) return;
        String name=(String)slot.invoke(view);
        if (styles != null) styles.register(view, name);
        visibility.icon(view,name,visible,blocked);
        if(shadeOrdering!=null)shadeOrdering.icon(view,name,visible,blocked);
        installOrderedTint(view.getClass());
        slotMethods.put(view.getClass(), slot);
        if (!hooked.add(visible)) return;
        hook(visible).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            if (!config.enabled() || (config.hidden().isEmpty() && config.bluetoothMode() == 0 && (visibility.seamless()
                    || config.shadeOnly().isEmpty() && !config.keyguardFollow()))
                    || !Boolean.TRUE.equals(result) || !(chain.getThisObject() instanceof View icon)) return result;
            try {
                // Different subclasses can share isIconVisible but override getSlot.
                if (Looper.myLooper() == main.getLooper()) {
                    String known = visibility.registeredSlot(icon);
                    if (known != null) return visibility.visible(icon, known, true);
                }
                Method getter = slotMethods.get(icon.getClass());
                if (getter == null) return result;
                String slotName = (String) getter.invoke(icon);
                return visibility.visible(icon, slotName, true);
            } catch (ReflectiveOperationException | RuntimeException unavailable) { warn("图标可见性", unavailable); return result; }
        });
    }
    private void installOrderedTint(Class<?> type) {
        // ModernStatusBarView's old callbacks are empty on ColorOS 17. The
        // contrasting color is a secondary ink, not the alpha of the first.
        Method contrast = IconReflection.optional(type, "onDarkChangedWithContrast", ArrayList.class, int.class, int.class);
        if (contrast != null && hooked.add(contrast)) {
            hook(contrast).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View icon = (View) chain.getThisObject();
                Object applied = IconReflection.read(icon, "lastAppliedTint");
                if (styles == null || styles.tint(icon, applied instanceof Integer tint ? tint : (int) chain.getArg(1), true))
                    orderedTintChanged(icon);
                return result;
            });
        }
        Method colors = IconReflection.optional(type, "setStaticDrawableColor", int.class, int.class);
        if (colors != null && hooked.add(colors)) {
            hook(colors).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View icon = (View) chain.getThisObject();
                if (styles == null || styles.tint(icon, (int) chain.getArg(0), true)) orderedTintChanged(icon);
                return result;
            });
        }
        Method dark = IconReflection.optional(type, "onDarkChanged", ArrayList.class, float.class, int.class);
        if (dark != null && hooked.add(dark)) {
            hook(dark).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View icon = (View) chain.getThisObject();
                if (styles == null || styles.tint(icon, (int) chain.getArg(2), false)) orderedTintChanged(icon);
                return result;
            });
        }
        Method color = IconReflection.optional(type, "setStaticDrawableColor", int.class);
        if (color != null && hooked.add(color)) {
            hook(color).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                View icon = (View) chain.getThisObject();
                if (styles == null || styles.tint(icon, (int) chain.getArg(0), false)) orderedTintChanged(icon);
                return result;
            });
        }
    }
    private void orderedTintChanged(View icon) {
        if (!config.placesSystemIcons() || Looper.myLooper() != main.getLooper()) return;
        if (ordering != null && ordering.onLeft(icon)) ordering.invalidateRoot(icon);
        if (config.ordersKeyguard()) visibility.lockOrder.pixels(icon);
        if (shadeOrdering != null) shadeOrdering.pixelsChanged(icon);
    }
    private void installSeamless(ClassLoader loader) {
        var installed=new ArrayList<XposedInterface.HookHandle>();
        try {
            Class<?> fraction=Class.forName("com.oplus.systemui.panelanimation.OplusPanelAnimationExImpl$PanelExpandedFraction",false,loader);
            Class<?> callback=Class.forName("com.android.systemui.panelanimation.PanelAnimationEx$ExpandedFractionChangeListener",false,loader);
            Method add=IconReflection.method(fraction,"addCallback",callback);
            Method read=IconReflection.method(fraction,"getRawFraction");
            Method controls=dev.howard.colorosenhance.controlcenter.NativePanelExpansion.controls(loader);
            Method dispatch=ViewGroup.class.getDeclaredMethod("dispatchDraw",Canvas.class);
            Method draw=ViewGroup.class.getDeclaredMethod("drawChild",Canvas.class,View.class,long.class);
            Class<?> fake=Class.forName("com.oplus.systemui.seamless.widget.StatusBarFakeFrame",false,loader);
            Method source=IconReflection.method(fake,"getMView");
            Method bind=Arrays.stream(fake.getDeclaredMethods()).filter(m->m.getName().equals("setFakeView")
                    && m.getParameterCount()==2 && m.getParameterTypes()[0]==View.class).findFirst().orElseThrow();
            List<Method> mirrors=new ArrayList<>();
            for(String name:List.of("StatusBarFakeFrame","NotificationFakeFrame","SystemIconFakeFrame"))
                mirrors.add(IconReflection.method(Class.forName("com.oplus.systemui.seamless.widget."+name,false,loader),"dispatchDraw",Canvas.class));
            if(read.getReturnType()!=float.class || !callback.isInterface())throw new NoSuchMethodException("Native shade fraction");
            for(var constructor:fraction.getDeclaredConstructors()) {
                installed.add(hook(constructor).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();
                    try {
                        Object listener=Proxy.newProxyInstance(loader,new Class<?>[]{callback},(proxy,method,args)->{
                            if(method.getDeclaringClass()==Object.class)return switch(method.getName()) {
                                case "hashCode"->System.identityHashCode(proxy);
                                case "equals"->args!=null && args.length==1 && proxy==args[0];
                                default->"ColorOSEnhanceIconFraction";
                            };
                            if("onFractionChanged".equals(method.getName()) && args!=null && args.length==1 && args[0] instanceof Float value)
                                updateFraction(value);
                            return null;
                        });
                        add.invoke(chain.getThisObject(),listener);
                        updateFraction((Float)read.invoke(chain.getThisObject()));
                        log(Log.INFO,"StatusIcons","已接入系统下拉进度");
                    }catch(ReflectiveOperationException | RuntimeException failure){visibility.seamless(false);warn("下拉进度注册",failure);}
                    return result;
                }));
            }
            installed.add(hook(controls).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();float value=(Float)chain.getArg(0);
                // A resting lockscreen may report a fully expanded notification
                // shade. Only a control-center pull reveals its hidden slots.
                visibility.keyguardFraction(value);
                updateFraction("controls",value,progress.controls(value));return result;
            }));
            installed.add(hook(dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                if(!config.enabled() || Looper.myLooper()!=main.getLooper())return chain.proceed();
                ViewGroup parent = (ViewGroup) chain.getThisObject();
                if (!visibility.needsDrawing(parent)) return chain.proceed();
                if (styles != null && styles.drawsInGroup(parent)) return styles.draw(chain);
                IconVisibility.Frame frame = visibility.begin(parent);
                try {
                    Object result = chain.proceed();
                    visibility.drawOrderedLeft(parent, (Canvas) chain.getArg(0));
                    return result;
                } finally { visibility.end(frame); }
            }));
            installed.add(hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                if (!config.enabled() || Looper.myLooper()!=main.getLooper()) return chain.proceed();
                ViewGroup parent=(ViewGroup)chain.getThisObject();
                if (!visibility.needsDrawing(parent)) return chain.proceed();
                View child=(View)chain.getArg(1);
                if (styles != null && styles.skip(child)) return false;
                if (!visibility.tracks(parent)
                        && (ordering == null || !ordering.tracksNotification(parent,child))) return chain.proceed();
                var transform=visibility.transform(parent,child);
                // Even at zero alpha, let Android record the child. OEM mirrors reuse that
                // display list after the source status-bar window stops drawing.
                float notificationClip = visibility.notificationClip(parent);
                float notificationScale = ordering == null ? 1 : ordering.notificationScale(parent);
                if (transform.dx() == 0 && transform.alpha() == 1 && !Float.isFinite(notificationClip) && notificationScale == 1)
                    return chain.proceed();
                Canvas canvas=(Canvas)chain.getArg(0);int save=canvas.save();
                try {
                    if (Float.isFinite(notificationClip)) canvas.clipRect(0, 0, notificationClip, parent.getHeight());
                    canvas.translate(transform.dx(),0);
                    if (notificationScale != 1) {
                        canvas.scale(notificationScale, notificationScale, child.getX() + child.getWidth() / 2f,
                                child.getY() + child.getHeight() / 2f);
                    }
                    if(transform.alpha()<1) {
                        if(visibility.reveal(child)) {
                            IconDrawPlan.revealFromRight(canvas,child.getX(),child.getY(),child.getWidth(),child.getHeight(),transform.alpha());
                        }
                        canvas.saveLayerAlpha(null,Math.round(255*transform.alpha()));
                    }
                    return chain.proceed();
                }finally{canvas.restoreToCount(save);}
            }));
            for(Method mirror:mirrors) {
                boolean systemIconFrame="SystemIconFakeFrame".equals(mirror.getDeclaringClass().getSimpleName());
                boolean notificationFrame="NotificationFakeFrame".equals(mirror.getDeclaringClass().getSimpleName());
                installed.add(hook(mirror).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    View original=(View)source.invoke(chain.getThisObject());
                    var transform=visibility.mirrored(original);
                    ShadeIconOrder shade=shadeOrdering;
                    View mirrorView=(View)chain.getThisObject();
                    ShadeIconOrder.MirrorScope previous=null;
                    boolean systemMirror=shade!=null&&systemIconFrame;
                    if(systemMirror)previous=shade.enterMirror(mirrorView);
                    try {
                        // Only fade the panel's transient copy. Keep the notification
                        // views, their home display lists and their hit targets untouched.
                        float fade=notificationFrame && shade!=null ? shade.notificationOpacity(mirrorView) : 1;
                        if(transform.dx()==0 && transform.alpha()==1 && fade==1)return chain.proceed();
                        Canvas canvas=(Canvas)chain.getArg(0);int save=canvas.save();
                        try {
                            canvas.translate(transform.dx(),0);
                            if (fade<=0) canvas.clipRect(0,0,0,0);
                            else if (fade<1) canvas.saveLayerAlpha(null,Math.round(255*fade));
                            if(transform.alpha()<1) {
                                if(visibility.reveal(original)) {
                                    IconDrawPlan.revealFromRight(canvas,0,0,original.getWidth(),original.getHeight(),transform.alpha());
                                }
                                canvas.saveLayerAlpha(null,Math.round(255*transform.alpha()));
                            }
                            return chain.proceed();
                        }finally{canvas.restoreToCount(save);}
                    }finally{if(systemMirror)shade.exitMirror(previous);}
                }));
                deoptimize(mirror);
            }
            installed.add(hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();String type=String.valueOf(chain.getArg(1));
                visibility.lockOrder.mirror((View)chain.getThisObject(),
                        "KEYGUARD_FAKE_CARRIER".equals(type) ? (View)chain.getArg(0) : null);
                visibility.mirror((View)chain.getThisObject(),chain.getArg(0) == null ? null : type);
                return result;
            }));
            deoptimize(dispatch);
            visibility.seamless(true);
            if(ordering!=null){
                shadeOrdering=new ShadeIconOrder(()->config,ordering,visibility::overlayAlpha,error->warn("下拉图标布局",error));
                visibility.shadeOrdering(shadeOrdering);
            }
            log(Log.INFO,"StatusIcons","保留原生布局的下拉绘制接口已加载");
            if (styles != null) styles.shareDispatch(dispatch);
        }catch(ReflectiveOperationException | RuntimeException unavailable) {
            for(var handle:installed)handle.unhook();
            visibility.seamless(false);warn("下拉无缝绘制",unavailable);
        }
    }
    private void installShadeOrdering(ClassLoader loader) {
        boolean notifications = installShadeRow(loader,"com.oplus.systemui.separate.OplusSimpleQSFakeController",false);
        boolean controls = installShadeRow(loader,"com.oplus.systemui.plugins.qs.seamless.SeparateQSFakeStatusController",true);
        ordering.rootDrawing(notifications && controls);
        DiagnosticReporter.report(DiagnosticPoint.ICON_SHADE_HANDOFF,
                notifications && controls ? DiagnosticPoint.State.INSTALLED
                        : notifications || controls ? DiagnosticPoint.State.PARTIAL : DiagnosticPoint.State.UNSUPPORTED);
        if (notifications && controls) try {
            NativeShadeSwitch.install(this, loader, shadeOrdering);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Alternate firmware can still use the two panels' presentation state.
        }
    }
    private boolean installShadeRow(ClassLoader loader,String className,boolean controls) {
        String surface=controls?"控制中心":"通知中心";
        try {
            Class<?> type=Class.forName(className,false,loader);
            Class<?> fake=Class.forName("com.oplus.systemui.seamless.widget.SystemIconFakeFrame",false,loader);
            Method source=IconReflection.method(fake,"getMView");
            Method init=controls?IconReflection.method(type,"onInit"):IconReflection.method(type,"initView",View.class);
            hook(init).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                try {
                    Object controller=chain.getThisObject();
                    View right=(View)IconReflection.field(controller,controls?"statusIconsView":"oplusStatusBarIconContainer");
                    View carrier=controls?controlCarrier(controller)
                            :(View)IconReflection.call(IconReflection.field(controller,"oplusQSSimpleHeader"),"getNITZContainer");
                    View mirror=panelMirror(controller,controls?"fakeStatusIconContainer":"fakeStatusBarIconsContainer",fake);
                    if(right!=null && carrier!=null && mirror!=null){
                        BooleanSupplier keyguardVisible = controls ? controlKeyguardVisibility(controller) : () -> false;
                        var notifications = panelNotificationMirror(controller, controls, source.getDeclaringClass());
                        visibility.panelCarrier(carrier);
                        shadeOrdering.register(right,carrier,mirror,notifications,source,controls,keyguardVisible);
                        if(controls)controlMirrors.put(controller,new java.lang.ref.WeakReference<>(mirror));
                    } else DiagnosticReporter.detail(DiagnosticPoint.ICON_SHADE_HANDOFF, DiagnosticPoint.State.PARTIAL,
                            controls ? "controls: native row unavailable" : "notifications: native row unavailable");
                }catch(ReflectiveOperationException|RuntimeException error){
                    warn(surface+"图标容器",error);
                    DiagnosticReporter.failure(DiagnosticPoint.ICON_SHADE_HANDOFF, error);
                }
                return result;
            });
            if(controls){
                Method update=IconReflection.method(type,"updateRightArea",float.class);
                hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();
                    var reference=controlMirrors.get(chain.getThisObject());
                    View mirror=reference==null?null:reference.get();
                    if(mirror!=null)shadeOrdering.controlsFraction(mirror,(float)chain.getArg(0));
                    return result;
                });
                deoptimize(update);
            }
            return true;
        }catch(ReflectiveOperationException|RuntimeException error){warn(surface+"图标排序接口",error);return false;}
    }
    private static View controlCarrier(Object controller)throws ReflectiveOperationException {
        try{return (View)IconReflection.field(controller,"carrierContainer");}
        catch(NoSuchFieldException older){return (View)IconReflection.field(controller,"clockContainer");}
    }

    private BooleanSupplier controlKeyguardVisibility(Object controller) {
        try {
            Method visible = IconReflection.optional(controller.getClass(), "isKeyguardVisible");
            if (visible != null && visible.getReturnType() == boolean.class)
                return keyguardVisibility(controller, visible, null);
            // Older controllers make the same decision directly on their native stub.
            Object stub = IconReflection.field(controller, "stub");
            Method showing = IconReflection.method(stub.getClass(), "isKeyguardShowing");
            Method occluded = IconReflection.method(stub.getClass(), "isKeyguardOccluded");
            if (showing.getReturnType() != boolean.class || occluded.getReturnType() != boolean.class)
                throw new NoSuchMethodException("Native control center keyguard visibility");
            return keyguardVisibility(stub, showing, occluded);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            warn("控制中心锁屏状态接口", unavailable);
            return () -> false;
        }
    }

    private BooleanSupplier keyguardVisibility(Object owner, Method showing, Method occluded) {
        var reference = new java.lang.ref.WeakReference<>(owner);
        return () -> {
            Object target = reference.get();
            try {
                return target != null && Boolean.TRUE.equals(showing.invoke(target))
                        && (occluded == null || Boolean.FALSE.equals(occluded.invoke(target)));
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                warn("控制中心锁屏状态", unavailable);
                return false;
            }
        };
    }

    private static ShadeIconOrder.NotificationMirror panelNotificationMirror(
            Object controller, boolean controls, Class<?> mirrorType) {
        try {
            View mirror = panelMirror(controller,
                    controls ? "fakeNotificationIconContainer" : "fakeNotificationContainer", mirrorType);
            if (mirror != null && IconReflection.call(mirror, "getOffsetX") instanceof Number inset)
                return new ShadeIconOrder.NotificationMirror(mirror, inset.intValue());
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            // Older controllers can still use their system-icon mirror.
        }
        return null;
    }

    private static View panelMirror(Object controller,String containerField,Class<?> mirrorType)throws ReflectiveOperationException {
        Object container=IconReflection.field(controller,containerField);
        if(container instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            View child=group.getChildAt(i);
            if(mirrorType.isInstance(child))return child;
        }
        return null;
    }

    private void updateFraction(float value) {
        updateFraction("notification",value,progress.notification(value));
    }
    private void updateFraction(String source,float value,float combined) {
        visibility.fraction(combined);
        if(shadeOrdering!=null && "notification".equals(source))shadeOrdering.notificationFraction(value);
        if(Log.isLoggable("COSIconDraw",Log.DEBUG)) {
            int step=Math.round(combined*10);
            if(step!=diagnosticFraction) {diagnosticFraction=step;Log.d("COSIconDraw",source+" fraction="+value+", combined="+combined);}
        }
    }
    private final java.util.concurrent.atomic.AtomicInteger bluetoothEvent = new java.util.concurrent.atomic.AtomicInteger();
    private void installBluetooth(ClassLoader loader) {
        try {
            Class<?> policy = Class.forName("com.oplus.systemui.statusbar.phone.OplusPhoneStatusBarPolicyExImpl", false, loader);
            Method update = IconReflection.optional(policy, "updateBluetooth$1");
            if (update == null) update = IconReflection.method(policy, "updateBluetooth");
            hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                Object owner = chain.getThisObject();
                int event = bluetoothEvent.incrementAndGet();
                // Some cached-device getters call Bluetooth services. Use the policy's worker,
                // and discard older reads if the accessory disconnects before delivery.
                Runnable sample = () -> {
                    if (bluetoothEvent.get() != event) return;
                    BluetoothStateReader.Snapshot state;
                    try { state = BluetoothStateReader.snapshot(owner); }
                    catch (RuntimeException | LinkageError error) { warn("蓝牙状态读取", error); return; }
                    main.post(() -> {
                        if (bluetoothEvent.get() != event) return;
                        try {
                            visibility.bluetooth(state.visibility());
                            if (styles != null) styles.bluetooth(state.display());
                        } catch (RuntimeException | LinkageError error) { warn("蓝牙状态更新", error); }
                    });
                };
                if (!(IconReflection.read(owner, "bgHandler") instanceof Handler worker) || !worker.post(sample))
                    sample.run();
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException unavailable) { warn("蓝牙接口", unavailable); }
    }
    private void installSpecials(ClassLoader loader) {
        try {
            Class<?> bar = Class.forName("com.android.systemui.statusbar.phone.PhoneStatusBarView", false, loader);
            hook(IconReflection.method(bar, "onFinishInflate")).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof ViewGroup group) {
                    registerSpecials(group);if(ordering!=null)ordering.root(group);
                }
                return result;
            });
            // Clock and battery are separate views, not IconManager slots. Only registered
            // descendants of PhoneStatusBarView are affected; header/lockscreen views are untouched.
            hook(View.class.getDeclaredMethod("setVisibility", int.class)).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (Looper.myLooper() != main.getLooper()) return chain.proceed();
                int requested = (Integer) chain.getArg(0);
                int effective = visibility.visibility((View) chain.getThisObject(), requested);
                return effective == requested ? chain.proceed() : chain.proceed(new Object[]{effective});
            });
        } catch (ReflectiveOperationException | RuntimeException unavailable) { warn("时钟与电池接口", unavailable); }
        try {
            Class<?> keyguard=Class.forName("com.android.systemui.statusbar.phone.KeyguardStatusBarView",false,loader);
            hook(IconReflection.method(keyguard,"onFinishInflate")).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                if(chain.getThisObject() instanceof ViewGroup group) {
                    registerSpecials(group,"KEYGUARD");
                    visibility.lockOrder.register(group);
                }
                return result;
            });
            log(Log.INFO,"StatusIcons","锁屏状态栏图标接口已加载");
        }catch(ReflectiveOperationException | RuntimeException unavailable){warn("锁屏状态栏接口",unavailable);}
    }
    private void installNativeClockSize(ClassLoader loader) {
        if (ordering == null) return;
        try {
            nativeClockSize = new NativeStatusClockSize(this, loader, () -> config.homeAppearance().clockSize());
            ordering.clockBaseline(nativeClockSize::baseline);
        } catch (ClassNotFoundException unavailable) {
            // Ordinary TextView-based clocks already use the configured size during measurement.
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            warn("时钟原生测量接口", unavailable);
        }
    }
    private void registerSpecials(View view) {
        registerSpecials(view,"HOME");
    }
    private void registerSpecials(View view,String location) {
        String type = view.getClass().getName();
        if (isSubclass(view.getClass(), "com.android.systemui.statusbar.policy.Clock")) {
            visibility.special(view, "clock",location);
            if (nativeClockSize != null && "HOME".equals(location) && view instanceof android.widget.TextView clock)
                nativeClockSize.registerHome(clock);
        }
        else if (type.endsWith("BatteryMeterView")) {
            visibility.special(view, "battery",location);
            if (styles != null) styles.register(view, "battery", location);
        }
        else if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) registerSpecials(group.getChildAt(i),location);
    }
    private void registerPanelBattery(ViewGroup icons,String location) {
        View current=icons;
        for(int depth=0;depth<4 && current.getParent() instanceof ViewGroup parent;depth++,current=parent) {
            if(registerBatteryDraws(parent,icons,location))return;
        }
    }
    private boolean registerBatteryDraws(View view, ViewGroup icons,String location) {
        if(view.getClass().getName().endsWith("BatteryMeterView")) {
            if (styles != null) styles.register(view, "battery", location);
            visibility.panelBattery(icons,view,location);return true;
        }
        boolean found=false;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)found|=registerBatteryDraws(group.getChildAt(i),icons,location);
        return found;
    }
    private static boolean isSubclass(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) if (name.equals(current.getName())) return true;
        return false;
    }
    private void warn(String part, Throwable error) {
        synchronized (warned) { if (!warned.add(part)) return; }
        DiagnosticReporter.report(DiagnosticPoint.ICONS, DiagnosticPoint.State.PARTIAL);
        DiagnosticReporter.failure(DiagnosticPoint.ICONS, error);
        log(Log.WARN, "StatusIcons", part + "不匹配，保留对应系统处理", error);
    }
}
