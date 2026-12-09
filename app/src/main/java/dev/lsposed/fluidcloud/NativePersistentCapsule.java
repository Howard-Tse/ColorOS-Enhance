package dev.lsposed.fluidcloud;

import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Publishes one capsule-sized view to the native status-bar entry. */
final class NativePersistentCapsule implements ComponentCallbacks {
    private static final DiagnosticPoint POINT = DiagnosticPoint.CAPSULE_PERSISTENT;
    private static final String KEY = "coloros_enhance:persistent_capsule";
    private static final String LIB = "com.oplus.systemui.plugins.livealert.lib.";
    private final HookEntry module;
    private final Handler main;
    private final Runnable update = this::publish;
    private final Contract contract;
    private final Class<?> containerType;
    private final Method desiredHeight, blankWidth;
    private final int userId;
    private Context context;
    private Context callbacksContext;
    private int orientation;
    private final View.OnLayoutChangeListener configurationLayout =
            (view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                    onConfigurationChanged(view.getResources().getConfiguration());
    private Object listener, model;
    private Content content;
    private ViewGroup container;
    private volatile boolean published;
    private boolean failed;

    private record Contract(boolean legacy, boolean flattened, Class<?> model, Class<?> wrapper, Class<?> lifecycle,
                            Class<?> actionProvider, Object entry, Object source, Object type, Object size,
                            Field repository, Constructor<?> listener, Method publish) {
        static Contract resolve(ClassLoader loader, boolean legacy, boolean flattened) throws ReflectiveOperationException {
            Class<?> entryType = Reflect.type(loader, legacy ? "x3.a" : LIB + "EntryType");
            String r8 = CapsulePluginContract.FLATTENED;
            Class<?> raw = Reflect.type(loader, flattened ? r8 + "rl0" : legacy ? "x3.o" : LIB + "m");
            Class<?> view = Reflect.type(loader, flattened ? r8 + "rb0" : legacy ? "x3.i" : LIB + "h");
            Class<?> lifecycle = Reflect.type(loader, flattened ? r8 + "yc0" : legacy ? "x3.l" : LIB + "j");
            Class<?> sourceType = Reflect.type(loader, legacy ? "x3.q" : LIB + "SourceType");
            if (flattened) {
                Reflect.signature(raw, sourceType);
                Reflect.signature(view, View.class, boolean.class);
            } else {
                Reflect.method(raw, "getSourceType", sourceType);
            }
            Reflect.method(raw, "getKey", String.class);
            Object size = ColorOs16Plugin.state(Reflect.type(loader, legacy ? "x3.r" : LIB + "ViewSize"), "VIEW_SIZE_SM");
            Object type = ColorOs16Plugin.state(Reflect.type(loader, legacy ? "x3.p" : LIB + "LiveAlertType"), "LIVE");
            Object entry = ColorOs16Plugin.state(entryType, "ENTRY_STATUS_BAR");
            Object source = ColorOs16Plugin.state(sourceType, "SOURCE_COMMON");
            if (legacy) {
                Class<?> repository = Reflect.type(loader, "a5.h");
                Class<?> listenerType = Reflect.type(loader, "a5.c");
                var factory = listenerType.getDeclaredConstructor(repository, entryType);
                return new Contract(true, false, raw, view, lifecycle, Reflect.type(loader, "x3.k"), entry, source, type, size,
                        Reflect.field(repository, "n", repository), factory, Reflect.method(listenerType, "b", void.class, List.class));
            }
            var binding = NotificationPluginRepository.resolve(loader, entryType);
            return new Contract(false, flattened, raw, view, lifecycle, null, entry, source, type, size,
                    binding.singleton(), binding.listener(), binding.publish());
        }
    }

    NativePersistentCapsule(HookEntry module, Handler main, Class<?> rootType,
                            ArrayList<XposedInterface.HookHandle> hooks) throws ReflectiveOperationException {
        this.module = module;
        this.main = main;
        ClassLoader loader = rootType.getClassLoader();
        containerType = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        boolean legacy = ColorOs16Plugin.capsule(containerType);
        boolean flattened = CapsulePluginContract.flattened(containerType);
        contract = Contract.resolve(loader, legacy, flattened);
        userId = (int) Reflect.call(Reflect.method(UserHandle.class, "getIdentifier", int.class),
                android.os.Process.myUserHandle());
        desiredHeight = Reflect.method(containerType, "getDesiredCapsuleViewHeight", int.class);
        blankWidth = Reflect.method(containerType, "getBlankWidth", int.class);

        String actions = legacy ? "k4." : "com.oplus.systemui.plugins.seedling.capsule.ui.model.";
        Class<?> tap = Reflect.type(loader, flattened ? CapsulePluginContract.FLATTENED + "wj" : actions + "a");
        Class<?> hold = Reflect.type(loader, flattened ? CapsulePluginContract.FLATTENED + "xj" : actions + "b");
        Class<?> actionType = tap.getSuperclass();
        if (hold.getSuperclass() != actionType) throw new NoSuchMethodException("Capsule touch actions");
        Method dispatch = legacy ? Reflect.signature(Reflect.type(loader, ColorOs16Plugin.CAPSULE_MODEL),
                void.class, actionType) : CapsulePluginContract.dispatch(tap, containerType);
        Field tapKey = actionKey(tap);
        Field holdKey = actionKey(hold);
        hooks.add(module.hook(dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object action = chain.getArg(0);
            Field key = tap.isInstance(action) ? tapKey : hold.isInstance(action) ? holdKey : null;
            // The native touch handler has already started its press feedback.
            return key != null && KEY.equals(Reflect.get(key, action)) ? null : chain.proceed();
        }));
    }

    private static Field actionKey(Class<?> type) throws NoSuchFieldException {
        Field key = null;
        for (Field field : type.getDeclaredFields()) {
            if (field.getType() != String.class || !Reflect.instance(field)) continue;
            if (key != null) throw new NoSuchFieldException("Ambiguous capsule action key");
            key = field;
        }
        if (key == null) throw new NoSuchFieldException("Missing capsule action key");
        key.setAccessible(true);
        return key;
    }

    void bind(View root, Context hostContext) {
        ViewGroup host = findContainer(root);
        if (host == null) return;
        if (context == null) {
            context = host.getContext();
            // Some plugin view contexts do not have an attached application.
            callbacksContext = hostContext.getApplicationContext();
            if (callbacksContext != null) callbacksContext.registerComponentCallbacks(this);
            module.report(POINT, DiagnosticPoint.State.READY);
        }
        if (container != host) {
            if (container != null) container.removeOnLayoutChangeListener(configurationLayout);
            container = host;
            if (callbacksContext == null) host.addOnLayoutChangeListener(configurationLayout);
        }
        refresh();
    }

    private ViewGroup findContainer(View view) {
        if (containerType.isInstance(view)) return (ViewGroup) view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ViewGroup host = findContainer(group.getChildAt(i));
                if (host != null) return host;
            }
        }
        return null;
    }

    boolean owns(View view) {
        return view instanceof ViewGroup group && group.getChildCount() == 1 && group.getChildAt(0) == content;
    }

    boolean replacesEmptySlot() { return published; }

    void refresh() {
        if (context != null && !failed && !main.hasCallbacks(update)) main.post(update);
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        if (orientation != configuration.orientation) refresh();
    }
    @Override public void onLowMemory() { }

    private void publish() {
        var options = module.config.persistentCapsule();
        orientation = container.getResources().getConfiguration().orientation;
        boolean landscape = orientation == Configuration.ORIENTATION_LANDSCAPE;
        boolean show = options.showsIn(landscape);
        if (content != null) content.requestLayout();
        if (published == show) return;
        try {
            if (listener == null) {
                Object repository = Reflect.get(contract.repository(), null);
                if (repository == null) throw new IllegalStateException("Native capsule repository unavailable");
                listener = contract.listener().newInstance(repository, contract.entry());
                content = new Content(context);
                model = createModel();
            }
            Reflect.call(contract.publish(), listener, show ? List.of(model) : List.of());
            published = show;
            module.report(POINT, DiagnosticPoint.State.READY);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            failed = true;
            try { withdraw(); }
            catch (RuntimeException | LinkageError cleanupFailure) { unavailable.addSuppressed(cleanupFailure); }
            module.report(POINT, DiagnosticPoint.State.FAILED);
            DiagnosticReporter.failure(POINT, unavailable);
            module.error("Native persistent capsule could not be published", unavailable);
        }
    }

    private void withdraw() {
        if (listener == null) return;
        try {
            Reflect.call(contract.publish(), listener, List.of());
        } finally {
            published = false;
            listener = null;
            model = null;
        }
    }

    void close() {
        main.removeCallbacks(update);
        if (callbacksContext != null) callbacksContext.unregisterComponentCallbacks(this);
        if (container != null) container.removeOnLayoutChangeListener(configurationLayout);
        withdraw();
        callbacksContext = null;
        context = null;
        container = null;
    }

    private Object createModel() {
        Object lifecycle = proxy(contract.lifecycle(), method -> null);
        Object action = contract.actionProvider() == null ? null : proxy(contract.actionProvider(), method -> null);
        Class<?> sizeType = ((Enum<?>) contract.size()).getDeclaringClass();
        Object wrapper = proxy(contract.wrapper(), method -> {
            if (method.getReturnType() == sizeType) return contract.size();
            if (method.getReturnType() == View.class) return content;
            // A native fallback that calls the view directly still consumes selection.
            return method.getReturnType() == Boolean.class ? Boolean.TRUE : null;
        });
        var views = List.of(wrapper);
        Bundle metadata = new Bundle();
        metadata.putInt("supportEntrance", 64);
        return proxy(contract.model(), method -> {
            Class<?> type = method.getReturnType();
            if (type.isEnum()) {
                for (Object value : List.of(contract.entry(), contract.source(), contract.type()))
                    if (type.isInstance(value)) return value;
            }
            if (type == String.class) {
                return switch (method.getName()) {
                    case "getKey", "q" -> KEY;
                    case "getId" -> contract.flattened() ? KEY : "";
                    // Package fields describe a launchable owner, which this capsule has no relation to.
                    default -> "";
                };
            }
            if (type == List.class) return views;
            if (type == Map.class) return Map.of();
            if (type == Bundle.class) return metadata;
            if (type == contract.lifecycle()) return lifecycle;
            if (type == contract.actionProvider()) return action;
            // The stock list sorts tiers in ascending order before scoring items within a tier.
            if (type == int.class && method.getName().equals(contract.flattened() ? "n" : contract.legacy() ? "h" : "g"))
                return Integer.MAX_VALUE;
            if (contract.flattened() && type == boolean.class)
                return method.getName().equals("q") || method.getName().equals("i");
            return switch (method.getName()) {
                case "getUserId" -> userId;
                case "m", "r" -> true; // View already built, and allowed in the status-bar entry.
                // The registered capsule has no card, reminder, foreground app or expiry.
                default -> null;
            };
        });
    }

    private static Object proxy(Class<?> contract, Function<Method, Object> implementation) {
        return Proxy.newProxyInstance(contract.getClassLoader(), new Class<?>[]{contract}, (self, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> self == args[0];
                    case "hashCode" -> System.identityHashCode(self);
                    default -> KEY;
                };
            }
            Object value = implementation.apply(method);
            if (value != null) return value;
            Class<?> type = method.getReturnType();
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == float.class) return 0f;
            if (type == long.class) return 0L;
            return null;
        });
    }

    private final class Content extends View {
        Content(Context context) {
            super(context);
            setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            ViewGroup host = container;
            if (host == null) {
                super.onMeasure(widthSpec, heightSpec);
                return;
            }
            float density = getResources().getDisplayMetrics().density;
            int available = getResources().getDisplayMetrics().widthPixels;
            int width = module.config.persistentCapsule().widthPx(density,
                    (int) Reflect.call(blankWidth, host), available);
            int nativeHeight = (int) Reflect.call(desiredHeight, host);
            int height = module.config.capsuleSize().heightPx(nativeHeight, density, Math.max(nativeHeight, host.getHeight()));
            setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(height, heightSpec));
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            if (width > 0 && height > 0) module.report(POINT, DiagnosticPoint.State.ACTIVE);
        }
    }
}
