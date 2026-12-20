package dev.howard.colorosenhance.installer;

import android.app.Application;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller.SessionParams;
import dev.howard.colorosenhance.migration.PackageActivation;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.HookBuilder;
import io.github.libxposed.api.XposedInterface.Hooker;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static dev.howard.colorosenhance.installer.InstallerPreferences.SKIP_ADB_CONFIRMATION;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class AdbInstallConfirmationTest {
    interface Observer {}
    static class Manager {
        public boolean allowInterceptAdbInstallInInstallStage(int uid, SessionParams params, File stage,
                                                             String name, Observer observer) { return true; }
    }
    static class WrongReturn {
        public int allowInterceptAdbInstallInInstallStage(int uid, SessionParams params, File stage,
                                                         String name, Observer observer) { return 1; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final SharedPreferences preferences = app.getSharedPreferences("installer", 0);
    private Hooker hook;
    private int registrations;

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private void start(Class<?> manager) {
        var loader = new ClassLoader() {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "com.android.server.pm.OplusPackageInstallInterceptManager" -> manager;
                    case "android.content.pm.IPackageInstallObserver2" -> Observer.class;
                    default -> throw new ClassNotFoundException(name); // APK routing unavailable.
                };
            }
        };
        app.getSharedPreferences(PackageActivation.GROUP, 0).edit().putBoolean(PackageActivation.READY, true).commit();
        var module = new InstallerModule();
        module.attachFramework(proxy(XposedInterface.class, (self, method, args) -> switch (method.getName()) {
            case "getRemotePreferences" -> app.getSharedPreferences((String) args[0], 0);
            case "log" -> null;
            case "hook" -> {
                registrations++;
                assertEquals(Manager.class.getDeclaredMethod("allowInterceptAdbInstallInInstallStage",
                        int.class, SessionParams.class, File.class, String.class, Observer.class), args[0]);
                yield proxy(HookBuilder.class, (builder, call, values) -> switch (call.getName()) {
                    case "setExceptionMode" -> builder;
                    case "intercept" -> { hook = (Hooker) values[0]; yield null; }
                    default -> throw new AssertionError(call);
                });
            }
            default -> throw new AssertionError(method);
        }), () -> {});
        module.onModuleLoaded(proxy(ModuleLoadedParam.class, (self, method, args) -> true));
        module.onSystemServerStarting(() -> loader);
        module.onSystemServerStarting(() -> loader);
    }

    private Object[] request(int uid, int flags) throws Exception {
        var params = new SessionParams(SessionParams.MODE_FULL_INSTALL);
        SessionParams.class.getField("installFlags").setInt(params, flags);
        return new Object[]{uid, params, new File("stage"), "example.app", new Observer() {}};
    }

    private void check(boolean skip, Object[] request) throws Throwable {
        int[] original = {0};
        Object result = hook.intercept(proxy(Chain.class, (self, method, args) -> switch (method.getName()) {
            case "getArg" -> request[(int) args[0]];
            case "proceed" -> { original[0]++; yield true; }
            default -> throw new AssertionError(method);
        }));
        assertEquals(!skip, result);
        assertEquals(skip ? 0 : 1, original[0]);
    }

    @Test public void liveToggleIsIndependentOfApkRoutingAndDoesNotRewriteFlags() throws Throwable {
        start(Manager.class);
        assertEquals(1, registrations);
        assertNotNull(hook);
        Object[] adb = request(2000, 0x22); // -r can also be a first install.
        check(false, adb);
        preferences.edit().putBoolean("enabled", true).putBoolean("skip_confirmation", true).commit();
        check(false, adb);
        preferences.edit().putBoolean("enabled", false).putBoolean(SKIP_ADB_CONFIRMATION, true).commit();
        check(true, adb);
        assertEquals(0x22, SessionParams.class.getField("installFlags").getInt(adb[1]));
        preferences.edit().putBoolean("enabled", true).commit();
        check(true, adb);
        preferences.edit().putBoolean(SKIP_ADB_CONFIRMATION, false).commit();
        check(false, adb);
        preferences.edit().putString(SKIP_ADB_CONFIRMATION, "true").commit();
        check(false, adb);
    }

    @Test public void onlyDirectShellAdbSessionsAreEligible() throws Throwable {
        preferences.edit().putBoolean(SKIP_ADB_CONFIRMATION, true).commit();
        start(Manager.class);
        check(true, request(2000, 0x20));
        for (int uid : new int[]{-1, 0, 1000, 10123, 1002000}) check(false, request(uid, 0x20));
        for (int flags : new int[]{0, 2, 0x10000000, 0x10000020}) check(false, request(2000, flags));
        for (int index = 1; index < 5; index++) {
            Object[] incomplete = request(2000, 0x20);
            incomplete[index] = null;
            check(false, incomplete);
        }
        Object[] unnamed = request(2000, 0x20);
        unnamed[3] = "";
        check(false, unnamed);
    }

    @Test public void stockFailureIsPropagatedOnce() throws Throwable {
        start(Manager.class);
        var failure = new SecurityException("original");
        int[] calls = {0};
        var chain = proxy(Chain.class, (self, method, args) -> {
            assertEquals("proceed", method.getName());
            calls[0]++;
            throw failure;
        });
        assertSame(failure, assertThrows(SecurityException.class, () -> hook.intercept(chain)));
        assertEquals(1, calls[0]);
    }

    @Test public void missingOrChangedContractsAreNotHooked() {
        start(Object.class);
        start(WrongReturn.class);
        assertEquals(0, registrations);
    }
}
