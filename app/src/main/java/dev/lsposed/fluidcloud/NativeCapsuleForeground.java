package dev.lsposed.fluidcloud;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

/** Controls the OEM front-app interceptor only for the status-bar entry. */
final class NativeCapsuleForeground {
    static final String KEY = "capsule_keep_in_foreground";
    private final Field repository;
    private final Method refreshEntry;
    private final Object statusBar;
    private final BooleanSupplier enabled;
    private boolean applied;

    NativeCapsuleForeground(HookEntry module, ClassLoader loader, BooleanSupplier enabled,
                            java.util.List<XposedInterface.HookHandle> hooks) throws ReflectiveOperationException {
        this.enabled = enabled;
        String prefix = "com.oplus.systemui.plugins.";
        Class<?> container = Reflect.type(loader, NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        var templates = ColorOs16Plugin.templates(container);
        boolean alternate = templates != null;
        boolean original = ColorOs16Plugin.originalCapsule(container);
        boolean flattened = CapsulePluginContract.flattened(container);
        Class<?> entryType = original ? ColorOs16Plugin.originalEntry(loader)
                : Reflect.type(loader, alternate ? "x3.a" : prefix + "livealert.lib.EntryType");
        var binding = alternate ? null : NotificationPluginRepository.resolve(loader, entryType);
        Class<?> model = alternate ? Reflect.type(loader, templates.repository + "i") : binding.wrapped();
        boolean pad = templates == ColorOs16Plugin.Templates.PAD;
        String filters = prefix + "seedling.data.interceptor.";
        Class<?> multiplex = flattened ? Reflect.type(loader, CapsulePluginContract.FLATTENED + "y7") : null;
        FrontFilter front = flattened ? new FrontFilter(multiplex, Reflect.field(multiplex, "a", byte.class))
                : original || alternate ? new FrontFilter(Reflect.type(loader, original ? "p5.a" : pad ? "x4.a" : "b5.a"), null)
                : FrontFilter.resolve(Reflect.type(loader, filters + "a"), Reflect.type(loader, filters + "b"),
                        Reflect.type(loader, filters + "c"));
        Method filter = Reflect.uniqueMethod(front.owner(), method -> method.getName().equals("a")
                && method.getReturnType() == boolean.class && method.getParameterCount() == 2
                && method.getParameterTypes()[0] == model);
        // R8 renames the enum field; its serialized enum name stays stable.
        statusBar = ColorOs16Plugin.state(entryType, "ENTRY_STATUS_BAR");
        Method entry = flattened ? Reflect.signature(model, entryType) : Reflect.method(model, "k", entryType);
        Field suppressed = Reflect.field(model, "e", boolean.class);
        if (original && filter.getParameterTypes()[1] != Reflect.type(loader, "p5.d")
                || pad && filter.getParameterTypes()[1] != Reflect.type(loader, "x4.d"))
            throw new NoSuchMethodException("Native app-front chain");
        Method proceed = Reflect.method(filter.getParameterTypes()[1], flattened ? "f" : alternate || original ? "c" : "g", boolean.class, model);
        Class<?> repositoryType = alternate ? Reflect.type(loader, templates.repository + "h") : binding.singleton().getType();
        repository = alternate ? Reflect.uniqueField(repositoryType,
                field -> !Reflect.instance(field) && field.getType() == repositoryType) : binding.singleton();
        refreshEntry = Reflect.method(repositoryType, "c", void.class, entryType, boolean.class);
        hooks.add(module.hook(filter).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object item = chain.getArg(0);
            // This synthetic class also implements deep-brick and super-power interceptors.
            if (!enabled.getAsBoolean() || front.kind() != null && front.kind().getInt(chain.getThisObject()) != 0
                    || Reflect.call(entry, item) != statusBar) return chain.proceed();
            suppressed.setBoolean(item, false);
            return Reflect.call(proceed, chain.getArg(1), item);
        }));
    }

    record FrontFilter(Class<?> owner, Field kind) {
        static FrontFilter resolve(Class<?> front, Class<?> multiplex, Class<?> api) throws ReflectiveOperationException {
            if (api.isAssignableFrom(front)) {
                front.getDeclaredConstructor();
                Reflect.field(front, "a", boolean.class);
                return new FrontFilter(front, null);
            }
            // In the older layout the front filter shares a class with two unrelated policy branches.
            Reflect.field(front, "b", multiplex);
            if (!api.isAssignableFrom(multiplex)) throw new NoSuchMethodException("Native foreground interceptor");
            return new FrontFilter(multiplex, Reflect.field(multiplex, "a", int.class));
        }
    }

    void refresh() {
        boolean next = enabled.getAsBoolean();
        if (next == applied) return;
        Object source = Reflect.get(repository, null);
        if (source != null) {
            Reflect.call(refreshEntry, source, statusBar, false);
            applied = next;
        }
    }
}
