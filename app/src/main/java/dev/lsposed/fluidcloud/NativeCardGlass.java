package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** ColorOS 17 templates draw their own glass, independently of the outer card's blur. */
final class NativeCardGlass {
    private static final String TEMPLATE = "com.oplus.systemui.plugins.shared.template.";
    private final HookEntry module;
    private final Supplier<CloudCorners.Style> currentStyle;
    private final NativeCameraCard cameraCards;
    private final Class<?> card, instant;
    private final Set<ClassLoader> attempted = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> outlineHosts = Collections.newSetFromMap(new WeakHashMap<>());
    private final WeakHashMap<View, AnchorGravity> centered = new WeakHashMap<>();
    private final Materials materials = new Materials();
    private final ArrayList<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private boolean closed;
    private NativeTemplateStroke sharedStroke;
    private NativeTemplateStroke.Contour sharedContour;
    private NativeFlashlightBeam flashlight;
    private final Set<View> alignedStrokeHosts = Collections.newSetFromMap(new WeakHashMap<>());
    private record AnchorGravity(FrameLayout.LayoutParams params, int original, int applied) { }

    NativeCardGlass(HookEntry module, Supplier<CloudCorners.Style> currentStyle, NativeCameraCard cameraCards,
                    Class<?> instant) {
        this.module = module;
        this.currentStyle = currentStyle;
        this.cameraCards = cameraCards;
        this.card = cameraCards.cardType;
        this.instant = instant;
    }

    synchronized void install(ClassLoader loader) throws ReflectiveOperationException {
        installSharedTemplate(loader);
        try { installSharedStroke(loader); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.error("Native shared-template stroke unavailable", unavailable);
        }
        boolean flat = cameraCards.flattened;
        Class<?> cardItem = flat ? FlattenedPlugin.row(name -> Reflect.type(loader, name))
                : Reflect.type(loader, "com.oplus.systemui.plugins.seedling.card.ui.model.o");
        Class<?> instantState = flat ? instant.getDeclaredMethod("getUiState").getReturnType()
                : Reflect.type(loader, "com.oplus.systemui.plugins.seedling.card.ui.model.n");
        Field serviceId = null;
        try {
            serviceId = Reflect.field(cardItem, "b", String.class);
            flashlight = new NativeFlashlightBeam(module, cameraCards);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.info("Native flashlight card binding unavailable");
        }
        watchContent(Reflect.method(card, flat ? "f" : "h", void.class, cardItem),
                Reflect.method(card, "getContentView", View.class), serviceId);
        watchContent(Reflect.method(instant, flat ? "l" : "k", void.class, instantState, boolean.class, boolean.class),
                Reflect.method(instant, "getInstantView", View.class), null);
    }

    private void installSharedTemplate(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> page = Reflect.type(loader, TEMPLATE + "page.view.PageBackgroundView");
        Class<?> media = Reflect.type(loader, TEMPLATE + "component.media.view.MediaBackGroundView");
        boolean flat = cameraCards.flattened;
        String r8 = CapsulePluginContract.FLATTENED;
        Class<?> light = Reflect.type(loader, TEMPLATE + (flat ? "component.light.b" : "component.light.f"));
        Class<?> shader = Reflect.type(loader, flat ? r8 + "mv0" : TEMPLATE + "component.light.g");
        var engine = Reflect.field(light, "e", shader);
        var mode = Reflect.field(shader, "b", int.class);
        var uniforms = Reflect.field(shader, "d", float[].class);
        var modeDirty = Reflect.field(shader, "c", boolean.class);
        var uniformsDirty = Reflect.field(shader, "e", boolean.class);
        installMaterial(light, Reflect.signature(light, void.class, Integer.class, Float.class, Float.class),
                host -> page.isInstance(host) || media.isInstance(host), 1, new Surface() {
                    public Shape read(Drawable drawable) {
                        Object nativeShader = Reflect.get(engine, drawable);
                        return readUniforms((int) Reflect.get(mode, nativeShader),
                                (float[]) Reflect.get(uniforms, nativeShader));
                    }
                    public void write(Drawable drawable, Shape shape) throws IllegalAccessException {
                        Object nativeShader = Reflect.get(engine, drawable);
                        float[] values = (float[]) Reflect.get(uniforms, nativeShader);
                        values[6] = shape.first();
                        values[7] = shape.second();
                        values[8] = shape.third();
                        values[9] = shape.fourth();
                        values[10] = shape.weight();
                        mode.setInt(nativeShader, shape.mode());
                        modeDirty.setBoolean(nativeShader, true);
                        uniformsDirty.setBoolean(nativeShader, true);
                    }
                });
        // The animated light draws through the media view's separately cached outline.
        Class<?> provider = flat ? FlattenedPlugin.outline(name -> Reflect.type(loader, name)) : PluginClasses.outline(card);
        Class<?> tuple = Reflect.type(loader, "kotlin.Triple");
        var mask = Reflect.field(provider, "a", android.graphics.Rect.class);
        var profile = tuple.getDeclaredConstructor(Object.class, Object.class, Object.class);
        var constructor = flat ? null : provider.getDeclaredConstructor(android.graphics.Rect.class, tuple);
        var nativeProfile = flat ? Reflect.field(provider, "b", tuple) : null;
        Method outline = Reflect.method(provider, "getOutline", void.class, View.class, Outline.class);
        var original = module.getInvoker(outline).setType(XposedInterface.Invoker.Type.ORIGIN);
        hooks.add(module.hook(outline).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            CloudCorners.Style style = currentStyle.get();
            View view = (View) chain.getArg(0);
            if (!style.enabled() || !(media.isInstance(view) || cameraCards.isSharedStrokeHost(view)) || !inExpandedCard(view))
                return chain.proceed();
            float radius = style.dp() * view.getResources().getDisplayMetrics().density;
            Object corners = profile.newInstance(style.continuous() ? 2 : 0, radius,
                    style.continuous() ? 3f : 0f);
            Object owner = chain.getThisObject();
            if (nativeProfile != null) {
                Object previous = nativeProfile.get(owner);
                nativeProfile.set(owner, corners);
                try { return chain.proceed(); }
                finally { nativeProfile.set(owner, previous); }
            }
            return original.invoke(constructor.newInstance(Reflect.get(mask, owner), corners), view, chain.getArg(1));
        }));
        module.deoptimize(Reflect.method(page, "b", void.class));
        module.deoptimize(Reflect.method(Reflect.type(loader, flat ? r8 + "uz0" : TEMPLATE + "page.view.a"),
                "draw", void.class, Canvas.class));
        module.info("Native shared-template card glass corners installed");
    }

    private void installSharedStroke(ClassLoader loader) throws ReflectiveOperationException {
        boolean flat = cameraCards.flattened;
        Class<?> page = Reflect.type(loader, TEMPLATE + (flat ? "page.entity.d" : "page.entity.t"));
        Class<?> continuation = Reflect.type(loader, "kotlin.coroutines.Continuation");
        Class<?> updates = flat ? FlattenedPlugin.find(loader, "if1", "jf1", type ->
                type.getDeclaredField("d").getType() == page && type.getDeclaredField("c").getType() == byte.class
                        && type.getDeclaredMethod("a", Object.class, continuation).getReturnType() == Object.class)
                : Reflect.type(loader, TEMPLATE + "page.entity.s");
        var owner = Reflect.field(updates, flat ? "d" : "c", page);
        var branch = Reflect.field(updates, flat ? "c" : "b", flat ? byte.class : int.class);
        var root = Reflect.field(page, "k", ViewGroup.class);
        Method update = Reflect.method(updates, "a", Object.class, Object.class, continuation);
        sharedStroke = new NativeTemplateStroke(loader);
        try {
            sharedContour = new NativeTemplateStroke.Contour(NativeTemplateStroke.materialPath(loader));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            module.error("Native full-card stroke outline unavailable", unavailable);
        }
        hooks.add(module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object callback = chain.getThisObject();
            int phase = branch.getInt(callback);
            if (flat && phase != 1 && phase != 2) return chain.proceed();
            View view = (View) Reflect.get(root, Reflect.get(owner, callback));
            cameraCards.registerSharedStroke(view);
            if (phase == 2) cameraCards.exposeSharedStroke(view);
            Object result = chain.proceed();
            refreshSharedStroke(view);
            return result;
        }));
    }

    private void refreshSharedStroke(View view) throws IllegalAccessException {
        View owner = expandedCard(view);
        if (owner == null) return;
        Drawable foreground = view.getForeground();
        if (foreground instanceof CardHeaderDrawable wrapper) foreground = wrapper.nativeDrawable;
        if (foreground instanceof GradientDrawable gradient) {
            CloudCorners.Style style = currentStyle.get();
            GradientDrawable original = NativeTemplateStroke.original(gradient);
            sharedStroke.apply(original, style, view.getResources().getDisplayMetrics().density);
            if (sharedContour != null && (style.enabled() || module.config.expandFromCamera())) {
                GradientDrawable aligned = sharedContour.wrap(gradient, owner, currentStyle,
                        cardView -> cameraCards.cameraContentInset(cardView) > 0);
                if (aligned != gradient) {
                    cameraCards.exposeSharedStroke(view);
                    view.setForeground(aligned);
                    NativeTemplateStroke.bind(aligned);
                    alignedStrokeHosts.add(view);
                }
            } else if (original != gradient) restoreAlignedStroke(view);
        }
        view.invalidateOutline();
    }

    private void restoreAlignedStroke(View host) {
        cameraCards.exposeSharedStroke(host);
        if (host.getForeground() instanceof GradientDrawable gradient) {
            GradientDrawable original = NativeTemplateStroke.original(gradient);
            if (original != gradient) host.setForeground(original);
        }
        alignedStrokeHosts.remove(host);
    }

    private static Shape readUniforms(int mode, float[] values) {
        // Native shader u_commonArray keeps its four radii and smoothness after the size and offset.
        return new Shape(mode, values[10], values[6], values[7], values[8], values[9]);
    }

    private void watchContent(Method bind, Method getter, Field serviceId) {
        hooks.add(module.hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            View owner = (View) chain.getThisObject();
            View view = (View) Reflect.call(getter, owner);
            if (serviceId != null && flashlight != null) {
                try {
                    flashlight.bind(owner, view, (String) Reflect.get(serviceId, chain.getArg(0)));
                } catch (RuntimeException | LinkageError failure) {
                    disableFlashlight(failure);
                }
            }
            if (view != null) captureTemplate(view);
            return result;
        }));
    }

    NativeFlashlightBeam.Frame prepareBeam(View owner, boolean fromCamera) {
        if (flashlight == null || !flashlight.isBound(owner)) return null;
        try {
            if (!cameraCards.containerType.isInstance(owner.getParent()) || !canExtendBeam(owner, fromCamera)) {
                flashlight.reset(owner);
                return null;
            }
            return flashlight.prepare(owner);
        } catch (RuntimeException | LinkageError failure) {
            disableFlashlight(failure);
            return null;
        }
    }

    void drawBeam(NativeFlashlightBeam.Frame frame, Canvas canvas) {
        if (flashlight == null || frame == null) return;
        try {
            flashlight.draw(frame, canvas);
        } catch (RuntimeException | LinkageError failure) {
            disableFlashlight(failure);
        }
    }

    boolean canExtendBeam(View owner, boolean fromCamera) {
        // Padding can satisfy the radius on the first measure without a centering pass.
        // Leave stock cards alone and let the actual artwork/outline gap decide the length.
        return cameraCards.spacing.expandsVertically() || currentStyle.get().enabled()
                || fromCamera && cameraCards.cameraContentInset(owner) > 0;
    }

    private void disableFlashlight(Throwable failure) {
        flashlight.close();
        flashlight = null;
        module.error("Native flashlight beam unavailable", failure);
    }

    private void captureTemplate(View view) throws IllegalAccessException {
        // SystemUI can use a Seedling loader distinct from the plugin manager exposed to clients.
        if (cameraCards.isSharedStrokeHost(view)) refreshSharedStroke(view);
        String name = view.getClass().getName();
        View anchor = view.getClass().getClassLoader() != View.class.getClassLoader() ? cardAnchor(view) : null;
        if (anchor != null || name.startsWith("v6.") || name.startsWith("com.oplus.ule.lite.")) {
            if (anchor != null && (currentStyle.get().enabled() || centered.containsKey(anchor))) view.requestLayout();
            installSdk(view.getClass().getClassLoader());
            return;
        }
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) captureTemplate(group.getChildAt(i));
    }

    private synchronized void installSdk(ClassLoader sdk) {
        if (closed || !attempted.add(sdk)) return;
        installSdkPart("compact template sizing", () -> installCompactSizing(sdk));
        installSdkPart("glass", () -> installSdkGlass(sdk));
        SdkChrome chrome;
        try { chrome = SdkChrome.resolve(sdk); }
        catch (ReflectiveOperationException | LinkageError unavailable) {
            module.error("Seedling stroke and outline interfaces unavailable", unavailable);
            return;
        }
        installSdkPart("stroke", () -> installSdkStroke(chrome));
        installSdkPart("outline", () -> installOutline(chrome));
        installSdkPart("COE", () -> installCoe(sdk, chrome));
    }

    private void installCompactSizing(ClassLoader sdk) throws ReflectiveOperationException {
        Class<?> anchorLayout = resolveAnchorLayout(sdk);
        Method measure = anchorLayout.getDeclaredMethod("onMeasure", int.class, int.class);
        hooks.add(module.hook(measure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            View root = (View) chain.getThisObject();
            CloudCorners.Style style = currentStyle.get();
            if (!style.enabled() && centered.isEmpty()) return result;
            View anchor = cardAnchor(root);
            if (anchor == null) return result;
            int heightSpec = (int) chain.getArg(1);
            int initial = root.getMeasuredHeight();
            View owner = style.enabled() ? expandedCard(root) : null;
            int height = owner != null
                    ? CloudCorners.compactCardHeight(initial, root.getMeasuredWidth(), heightSpec,
                            style.requested(root.getResources().getDisplayMetrics().density),
                            cameraCards.cameraInsetOutsideMeasure(root, owner))
                    : initial;
            if (height == initial) {
                center(anchor, false);
                return result;
            }
            Object resized = chain.proceed(new Object[]{chain.getArg(0),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)});
            center(anchor, root.getMeasuredHeight() > initial);
            return resized;
        }));
    }

    private static Class<?> resolveAnchorLayout(ClassLoader sdk) throws ReflectiveOperationException {
        for (String name : new String[]{"q7.a", "p7.a", "x7.a"}) {
            try {
                Class<?> type = Reflect.type(sdk, name);
                if (anchorSizedLayout(type)) return type;
            } catch (ClassNotFoundException | LinkageError ignored) { }
        }
        return PluginClasses.of(NativeCardMaterial.sdkLightType(sdk)).unique("q7.", NativeCardGlass::anchorSizedLayout);
    }

    private static boolean anchorSizedLayout(Class<?> type) {
        return FrameLayout.class.isAssignableFrom(type)
                && PluginClasses.has(type, void.class, int.class, int.class)
                && PluginClasses.has(type, void.class, View.class, int.class, int.class)
                && PluginClasses.has(type, void.class, String.class, int.class, int.class);
    }

    private static View cardAnchor(View view) {
        if (!(view instanceof ViewGroup root)) return null;
        View anchor = null;
        boolean background = false, stroke = false;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            Object tag = child.getTag();
            if ("expandedView".equals(tag)) anchor = child;
            else if ("cardBackground".equals(tag)) background = true;
            else if ("cardStroke".equals(tag)) stroke = true;
        }
        return background && stroke && anchor != null && anchor.getVisibility() != View.GONE
                && anchor.getLayoutParams() instanceof FrameLayout.LayoutParams params
                && params.height == ViewGroup.LayoutParams.WRAP_CONTENT ? anchor : null;
    }

    private void center(View anchor, boolean enabled) {
        AnchorGravity previous = centered.remove(anchor);
        if (previous != null && previous.params().gravity == previous.applied()) previous.params().gravity = previous.original();
        if (!enabled || !(anchor.getLayoutParams() instanceof FrameLayout.LayoutParams params)) return;
        int original = params.gravity;
        int applied = centeredGravity(original);
        centered.put(anchor, new AnchorGravity(params, original, applied));
        params.gravity = applied;
    }

    private static int centeredGravity(int original) {
        int gravity = original == -1 ? Gravity.START : original;
        return (gravity & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL;
    }

    private interface Install { void run() throws ReflectiveOperationException; }

    private void installSdkPart(String part, Install install) {
        int start = hooks.size();
        try {
            install.run();
            module.info("Native Seedling card " + part + " corners installed");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            while (hooks.size() > start) hooks.removeLast().unhook();
            module.error("Seedling card " + part + " corner interface unavailable", unavailable);
        }
    }

    private record SdkChrome(Class<?> chrome, Class<?> provider, Class<?> stroke, String strokeUpdate,
                             String coeClass, String coeUpdate) {
        static SdkChrome resolve(ClassLoader sdk) throws ReflectiveOperationException {
            String[][] contracts = {
                    {"f7.m2", "f7.g5", "d7.hk", "i1", "d7.c3", "f1"},
                    {"g7.i2", "g7.r4", "e7.gk", "i1", "e7.c3", "f1"},
                    {"g7.f2", "g7.i4", "e7.sj", "h1", "e7.c3", "e1"},
                    {"n7.m2", "n7.g5", "l7.hk", "i1", "l7.c3", "f1"}
            };
            for (String[] names : contracts) {
                try { return resolve(sdk, names[0], names[1], names[2], names[3], names[4], names[5]); }
                catch (ReflectiveOperationException | LinkageError unavailable) { }
            }
            return discover(sdk);
        }

        private static SdkChrome discover(ClassLoader sdk)throws ReflectiveOperationException{
            var index=PluginClasses.of(NativeCardMaterial.sdkLightType(sdk));
            Class<?> chrome=index.unique("g7.",type->PluginClasses.has(type,void.class,FrameLayout.class,View.class));
            Class<?> provider=index.unique("g7.",type->{
                if(!android.view.ViewOutlineProvider.class.isAssignableFrom(type))return false;
                try{type.getDeclaredConstructor(float.class,int.class,Float.class);return true;}
                catch(NoSuchMethodException missing){return false;}
            });
            Method stroke=Reflect.uniqueMethod(chrome,method->!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    &&method.getParameterCount()==0
                    &&Drawable.class.isAssignableFrom(method.getReturnType())
                    &&PluginClasses.has(method.getReturnType(),void.class,float.class,float.class,int.class));
            return new SdkChrome(chrome,provider,stroke.getReturnType(),null,"e7.c3",null);
        }

        private static SdkChrome resolve(ClassLoader sdk, String chrome, String provider, String stroke,
                                         String strokeUpdate, String coeClass, String coeUpdate)
                throws ReflectiveOperationException {
            Class<?> chromeType = Reflect.type(sdk, chrome);
            Class<?> providerType = Reflect.type(sdk, provider);
            Class<?> strokeType = Reflect.type(sdk, stroke);
            if (!android.view.ViewOutlineProvider.class.isAssignableFrom(providerType)
                    || !Drawable.class.isAssignableFrom(strokeType)) throw new NoSuchMethodException(chrome);
            Reflect.method(chromeType, "g0", void.class, FrameLayout.class, View.class);
            providerType.getDeclaredConstructor(float.class, int.class, Float.class);
            Reflect.method(strokeType, "e", void.class, float.class, float.class, int.class);
            return new SdkChrome(chromeType, providerType, strokeType, strokeUpdate, coeClass, coeUpdate);
        }
    }

    private void installSdkGlass(ClassLoader sdk) throws ReflectiveOperationException {
        Class<?> glass = NativeCardMaterial.sdkLightType(sdk);
        String shaderPackage = glass.getPackageName();
        Class<?> shader = Reflect.type(sdk, shaderPackage + ".g0");
        var engine = Reflect.method(glass, "b", shader);
        var mode = Reflect.field(shader, "c", int.class);
        var uniforms = Reflect.field(shader, "e", float[].class);
        var setMode = Reflect.method(shader, "x", void.class, int.class);
        var setRadii = Reflect.method(shader, "y", void.class, float.class, float.class, float.class, float.class);
        var setWeight = Reflect.method(shader, "V", void.class, float.class);
        installMaterial(glass, Reflect.method(glass, "f", void.class, int.class, Float.class, Float.class),
                host -> "cardBackground".equals(host.getTag()), 1, new Surface() {
                    public Shape read(Drawable drawable) {
                        Object nativeShader = Reflect.call(engine, drawable);
                        return readUniforms((int) Reflect.get(mode, nativeShader),
                                (float[]) Reflect.get(uniforms, nativeShader));
                    }
                    public void write(Drawable drawable, Shape shape) {
                        Object nativeShader = Reflect.call(engine, drawable);
                        Reflect.call(setMode, nativeShader, shape.mode());
                        Reflect.call(setRadii, nativeShader, shape.first(), shape.second(), shape.third(), shape.fourth());
                        Reflect.call(setWeight, nativeShader, shape.weight());
                    }
                });
        try { module.deoptimize(Reflect.method(Reflect.type(sdk, shaderPackage + ".e0"), "c0", void.class)); }
        catch (ClassNotFoundException | NoSuchMethodException | LinkageError ignored) {
            // Some SDKs configure the same Drawable without this particular caller.
        }
    }

    private void installSdkStroke(SdkChrome chrome) throws ReflectiveOperationException {
        Class<?> stroke = chrome.stroke();
        var radius = Reflect.field(stroke, "a", float.class);
        var weight = Reflect.field(stroke, "b", float.class);
        var type = Reflect.field(stroke, "c", Integer.class);
        installMaterial(stroke, Reflect.method(stroke, "e", void.class, float.class, float.class, int.class),
                host -> "cardStroke".equals(host.getTag()), 0, new Surface() {
                    public Shape read(Drawable drawable) {
                        Integer nativeType = (Integer) Reflect.get(type, drawable);
                        return nativeType == null ? null : Shape.uniform(nativeType, (float) Reflect.get(weight, drawable),
                                (float) Reflect.get(radius, drawable));
                    }
                    public void write(Drawable drawable, Shape shape) throws IllegalAccessException {
                        type.set(drawable, shape.mode());
                        weight.setFloat(drawable, shape.weight());
                        radius.setFloat(drawable, shape.first());
                    }
                });
        if(chrome.strokeUpdate()!=null)module.deoptimize(Reflect.method(chrome.chrome(),chrome.strokeUpdate(),void.class,int.class));
        else for(Method caller:chrome.chrome().getDeclaredMethods())
            if(java.lang.reflect.Modifier.isPrivate(caller.getModifiers())&&caller.getReturnType()==void.class
                    &&java.util.Arrays.equals(caller.getParameterTypes(),new Class<?>[]{int.class}))module.deoptimize(caller);
    }

    private void installMaterial(Class<?> type, Method configure, Predicate<View> isMaterialHost, int roundMode, Surface surface)
            throws ReflectiveOperationException {
        Method draw = Reflect.method(type, "draw", void.class, Canvas.class);
        hooks.add(module.hook(configure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            materials.restore((Drawable) chain.getThisObject());
            return chain.proceed();
        }));
        hooks.add(module.hook(draw).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Drawable drawable = (Drawable) chain.getThisObject();
            CloudCorners.Style style = currentStyle.get();
            View host = style.enabled() ? Materials.drawableHost(drawable) : null;
            if (host != null && isMaterialHost.test(host) && inExpandedCard(host) && !drawable.getBounds().isEmpty()) {
                float density = host.getResources().getDisplayMetrics().density;
                var bounds = drawable.getBounds();
                float radius = style.radius(density, bounds.width(), bounds.height());
                materials.apply(drawable, surface, Shape.uniform(style.continuous() ? 2 : roundMode,
                        style.continuous() ? 3f : 0f, radius));
            } else materials.restore(drawable);
            return chain.proceed();
        }));
    }

    private void installOutline(SdkChrome chrome) throws ReflectiveOperationException {
        var outlineHost = Reflect.field(chrome.chrome(), "b", View.class);
        var bind = Reflect.signature(chrome.chrome(), void.class, FrameLayout.class, View.class);
        hooks.add(module.hook(bind).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            outlineHosts.add((View) Reflect.get(outlineHost, chain.getThisObject()));
            return chain.proceed();
        }));
        Class<?> provider = chrome.provider();
        var constructor = provider.getDeclaredConstructor(float.class, int.class, Float.class);
        Method method = Reflect.method(provider, "getOutline", void.class, View.class, Outline.class);
        var original = module.getInvoker(method).setType(XposedInterface.Invoker.Type.ORIGIN);
        hooks.add(module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(
                new XposedInterface.Hooker() {
                    private CloudCorners.Style cached;
                    private Object replacement;
                    @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        CloudCorners.Style style = currentStyle.get();
                        View view = (View) chain.getArg(0);
                        if (!style.enabled() || view == null || !inExpandedCard(view)
                                || !isChromeOutline(view))
                            return chain.proceed();
                        if (!style.equals(cached)) {
                            replacement = constructor.newInstance((float) style.dp(), style.continuous() ? 2 : 0,
                                    style.continuous() ? 3f : 0f);
                            cached = style;
                        }
                        return original.invoke(replacement, view, chain.getArg(1));
                    }
                }));
    }

    private boolean isChromeOutline(View view) {
        if ("cardBackground".equals(view.getTag()) || outlineHosts.contains(view)) return true;
        // The first template can already be bound when its SDK hooks are installed.
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++)
                if ("cardBackground".equals(group.getChildAt(i).getTag())) return true;
        return false;
    }

    private void installCoe(ClassLoader sdk, SdkChrome chrome) throws ReflectiveOperationException {
        Class<?> coe = Reflect.type(sdk, chrome.coeClass());
        var host = Reflect.field(coe, "B", View.class);
        Method configure = Reflect.method(coe, "J0", void.class, float.class, float.class, float.class);
        if(chrome.coeUpdate()!=null)module.deoptimize(Reflect.method(chrome.chrome(),chrome.coeUpdate(),void.class));
        else for(Method caller:chrome.chrome().getDeclaredMethods())
            if(java.lang.reflect.Modifier.isPrivate(caller.getModifiers())&&caller.getReturnType()==void.class
                    &&caller.getParameterCount()==0)module.deoptimize(caller);
        hooks.add(module.hook(configure).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            CloudCorners.Style style = currentStyle.get();
            if (style.enabled() && Reflect.get(host, chain.getThisObject()) instanceof View view
                    && "cardBackground".equals(view.getTag()) && inExpandedCard(view)) {
                float radius = style.dp() * view.getResources().getDisplayMetrics().density;
                return chain.proceed(new Object[]{style.continuous() ? 2f : 0f, radius, style.continuous() ? 3f : 0f});
            }
            return chain.proceed();
        }));
    }

    private boolean inExpandedCard(View view) {
        return expandedCard(view) != null;
    }

    private View expandedCard(View view) {
        for (View node = view; node != null; node = node.getParent() instanceof View parent ? parent : null)
            if (card.isInstance(node) || instant.isInstance(node)) return node;
        return null;
    }

    interface Surface {
        Shape read(Drawable drawable);
        void write(Drawable drawable, Shape shape) throws IllegalAccessException;
    }
    record Shape(int mode, float weight, float first, float second, float third, float fourth) {
        static Shape uniform(int mode, float weight, float radius) {
            return new Shape(mode, weight, radius, radius, radius, radius);
        }
    }
    static final class Materials {
        private record Owned(Surface surface, Shape stock, Shape applied) { }
        private final WeakHashMap<Drawable, Owned> shapes = new WeakHashMap<>();

        static View drawableHost(Drawable drawable) {
            Drawable.Callback callback = drawable.getCallback();
            // PageLightDrawable and the camera-header wrapper both act as Drawable callbacks.
            for (int depth = 0; depth < 8 && callback instanceof Drawable wrapper; depth++)
                callback = wrapper.getCallback();
            return callback instanceof View view ? view : null;
        }

        void apply(Drawable drawable, Surface surface, Shape target) throws IllegalAccessException {
            Owned previous = shapes.get(drawable);
            Shape current = surface.read(drawable);
            if (current == null || current.equals(target)) return;
            Shape stock = previous != null && previous.applied().equals(current) ? previous.stock() : current;
            surface.write(drawable, target);
            shapes.put(drawable, new Owned(surface, stock, target));
        }

        void restore(Drawable drawable) throws IllegalAccessException {
            Owned owned = shapes.remove(drawable);
            if (owned != null && owned.applied().equals(owned.surface().read(drawable)))
                owned.surface().write(drawable, owned.stock());
        }
    }

    synchronized void close() {
        closed = true;
        for (var hook : hooks) hook.unhook();
        hooks.clear();
        if (flashlight != null) {
            flashlight.close();
            flashlight = null;
        }
        for (Drawable drawable : new ArrayList<>(materials.shapes.keySet())) {
            if (drawable == null) continue;
            try { materials.restore(drawable); }
            catch (IllegalAccessException | RuntimeException error) {
                module.error("Could not restore native Seedling material", error);
            }
        }
        outlineHosts.clear();
        for (View host : new ArrayList<>(alignedStrokeHosts)) if (host != null) restoreAlignedStroke(host);
        for (View anchor : new ArrayList<>(centered.keySet())) if (anchor != null) {
            center(anchor, false);
            anchor.requestLayout();
        }
        if (sharedStroke != null) {
            try { sharedStroke.restore(); }
            catch (IllegalAccessException | RuntimeException failure) {
                module.error("Could not restore native shared-template stroke", failure);
            }
        }
    }
}
