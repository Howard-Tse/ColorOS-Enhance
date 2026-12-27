package dev.howard.colorosenhance;

import android.app.Application;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class ModuleStartupTest {
    @Test public void everyEntryCanLoadBeforeTheSettingsAppHasRun() throws Exception {
        var metadata = Path.of("src/main/resources/META-INF/xposed");
        var entries = Files.readAllLines(metadata.resolve("java_init.list"));
        var scopes = Files.readAllLines(metadata.resolve("scope.list"));
        assertFalse(entries.isEmpty());
        assertFalse(scopes.isEmpty());
        for (String name : entries) {
            var entry = Class.forName(name).asSubclass(XposedModule.class).getConstructor();
            for (String scope : scopes) {
                var module = entry.newInstance();
                var framework = (XposedInterface) Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{XposedInterface.class}, (self, method, args) -> {
                            if (method.getName().equals("log")) return null;
                            throw new AssertionError(name + " in " + scope + " called " + method.getName());
                        });
                module.attachFramework(framework, () -> {});
                module.onModuleLoaded(new ModuleLoadedParam() {
                    public boolean isSystemServer() { return scope.equals("system"); }
                    public String getProcessName() { return isSystemServer() ? "system_server" : scope; }
                });
            }
        }
    }
}
