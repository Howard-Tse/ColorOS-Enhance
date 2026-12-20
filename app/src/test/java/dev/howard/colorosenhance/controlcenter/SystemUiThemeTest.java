package dev.howard.colorosenhance.controlcenter;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.HookBuilder;
import io.github.libxposed.api.XposedInterface.Hooker;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class SystemUiThemeTest {
    private final List<Hooker> hooks = new ArrayList<>();

    @Test public void disabledAtStartupSkipsAllThemeLookupsAndHooks() {
        ClassLoader untouched = new ClassLoader() {
            @Override public Class<?> loadClass(String name) { throw new AssertionError(name); }
        };
        XposedInterface module = proxy(XposedInterface.class, (self, method, args) -> { throw new AssertionError(method); });
        String key = ControlCenterConfig.KEEP_THEME_IN_DARK_MODE;
        for (Map<String, ?> values : List.<Map<String, ?>>of(Map.of(), Map.of("enabled", true),
                Map.of(key, false), Map.of(key, "true"))) {
            SystemUiTheme.install(module, untouched, ControlCenterConfig.from(values).keepThemeInDarkMode());
        }
    }

    @Test public void onlyOverridesRejectedSystemUiResources() throws Throwable {
        install(Base.class);
        assertEquals(1, hooks.size());
        assertFalse(rejected("com.android.systemui", true));
        assertFalse(rejected("com.android.systemui", false));
        assertTrue(rejected("com.android.settings", true));
        assertTrue(rejected("com.android.systemui.plugin", true));
        assertTrue(rejected("framework-res", true));
        assertTrue(rejected("oplus-framework-res", true));
        assertTrue(rejected(null, true));
        assertFalse(rejected("icons", false));
    }

    @Test public void incompatiblePredicateLeavesResourcesAlone() {
        install(InstancePredicate.class);
        install(WrongReturn.class);
        install(Object.class);
        assertTrue(hooks.isEmpty());
    }

    private boolean rejected(String name, boolean original) throws Throwable {
        int[] calls = {0};
        Chain chain = proxy(Chain.class, (self, method, args) -> switch (method.getName()) {
            case "getArg" -> { assertEquals(1, args[0]); yield name; }
            case "proceed" -> { calls[0]++; yield original; }
            default -> throw new AssertionError(method);
        });
        boolean result = (boolean) hooks.getFirst().intercept(chain);
        assertEquals(1, calls[0]);
        return result;
    }

    private void install(Class<?> base) {
        ClassLoader loader = new ClassLoader() {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "android.content.res.OplusBaseFile" -> base;
                    case "android.content.res.IResourcesImplExt" -> ResourcesExt.class;
                    case "android.content.res.OplusThemeResources" -> Theme.class;
                    default -> throw new ClassNotFoundException(name);
                };
            }
        };
        HookBuilder builder = proxy(HookBuilder.class, (self, method, args) -> switch (method.getName()) {
            case "setExceptionMode" -> { assertEquals(XposedInterface.ExceptionMode.PROTECTIVE, args[0]); yield self; }
            case "intercept" -> { hooks.add((Hooker) args[0]); yield null; }
            default -> throw new AssertionError(method);
        });
        XposedInterface module = proxy(XposedInterface.class, (self, method, args) -> switch (method.getName()) {
            case "deoptimize" -> { assertEquals(Theme.class.getDeclaredMethod("checkUpdate"), args[0]); yield true; }
            case "hook" -> {
                assertEquals(Base.class.getDeclaredMethod("rejectTheme", ResourcesExt.class, String.class), args[0]);
                yield builder;
            }
            default -> throw new AssertionError(method);
        });
        var config = ControlCenterConfig.from(Map.of(ControlCenterConfig.KEEP_THEME_IN_DARK_MODE, true));
        assertFalse(config.enabled());
        SystemUiTheme.install(module, loader, config.keepThemeInDarkMode());
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    interface ResourcesExt { }
    static class Theme { boolean checkUpdate() { return true; } }
    static class Base { static boolean rejectTheme(ResourcesExt r, String name) { return true; } }
    static class InstancePredicate { boolean rejectTheme(ResourcesExt r, String name) { return true; } }
    static class WrongReturn { static int rejectTheme(ResourcesExt r, String name) { return 1; } }
}
