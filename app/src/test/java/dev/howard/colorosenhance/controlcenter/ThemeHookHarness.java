package dev.howard.colorosenhance.controlcenter;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.HookBuilder;
import io.github.libxposed.api.XposedInterface.Hooker;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

/** Invoke the registered interceptors against a simulated OEM class layout. */
final class ThemeHookHarness extends ClassLoader {
    final Map<String, Class<?>> types = new HashMap<>();
    final Map<Executable, Hooker> hooks = new HashMap<>();
    final XposedInterface module = proxy(XposedInterface.class, (self, method, args) -> switch (method.getName()) {
        case "deoptimize" -> true;
        case "hook" -> builder((Executable) args[0]);
        default -> throw new AssertionError(method);
    });

    @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
        Class<?> type = types.get(name);
        if (type == null) throw new ClassNotFoundException(name);
        return type;
    }

    interface Original { Object call() throws Throwable; }

    Object invoke(Executable target, Object receiver, Original original, Object... arguments) throws Throwable {
        Hooker hook = hooks.get(target);
        assertNotNull(target.toString(), hook);
        int[] calls = {0};
        Chain chain = proxy(Chain.class, (self, method, args) -> switch (method.getName()) {
            case "getArg" -> arguments[(int) args[0]];
            case "getThisObject" -> receiver;
            case "proceed" -> { calls[0]++; yield original.call(); }
            default -> throw new AssertionError(method);
        });
        try {
            return hook.intercept(chain);
        } finally {
            assertEquals(1, calls[0]);
        }
    }

    private HookBuilder builder(Executable target) {
        return proxy(HookBuilder.class, (self, method, args) -> switch (method.getName()) {
            case "setExceptionMode" -> { assertEquals(XposedInterface.ExceptionMode.PROTECTIVE, args[0]); yield self; }
            case "intercept" -> { assertNull(hooks.put(target, (Hooker) args[0])); yield null; }
            default -> throw new AssertionError(method);
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
