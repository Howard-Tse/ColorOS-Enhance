package dev.howard.colorosenhance.installer;

import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.content.pm.ActivityInfo;
import android.app.ActivityOptions;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Independent system-server hooks for APK routing and ColorOS's ADB confirmation. */
public final class InstallerModule extends XposedModule {
    private final Set<String> warnings = ConcurrentHashMap.newKeySet();
    private boolean systemServer, initialized;
    private record Configuration(boolean enabled,boolean skip,String target,boolean skipAdb) {}
    private static final Configuration OFF = new Configuration(false,false,"",false);
    private volatile Configuration configuration=OFF;
    private SharedPreferences preferences;
    private SharedPreferences.OnSharedPreferenceChangeListener listener;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        systemServer = param.isSystemServer();
    }

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        if (!systemServer || initialized) return;
        initialized = true;
        ClassLoader loader = param.getClassLoader();
        try {
            preferences = getRemotePreferences("installer");
            listener = (prefs,key) -> reload();
            preferences.registerOnSharedPreferenceChangeListener(listener);
            reload();
        } catch (Throwable failure) {
            DiagnosticReporter.unavailable(DiagnosticPoint.ADB_INSTALL_CONFIRM, failure);
            DiagnosticReporter.unavailable(DiagnosticPoint.INSTALLER, failure);
            return;
        }
        try {
            AdbInstallConfirmation.install(this, loader, () -> configuration.skipAdb());
            DiagnosticReporter.report(DiagnosticPoint.ADB_INSTALL_CONFIRM, DiagnosticPoint.State.INSTALLED);
        } catch (Throwable failure) {
            DiagnosticReporter.unavailable(DiagnosticPoint.ADB_INSTALL_CONFIRM, failure);
        }
        installRoutingHooks(loader);
    }

    private void installRoutingHooks(ClassLoader loader) {
        try {
            Class<?> supervisor = Class.forName("com.android.server.wm.ActivityTaskSupervisor",false,loader);
            Class<?> request = Class.forName("com.android.server.wm.ActivityStarter$Request",false,loader);
            Method requestResolve = request.getDeclaredMethod("resolveActivity",supervisor);
            Method resolve = supervisor.getDeclaredMethod("resolveIntent",Intent.class,String.class,
                    int.class,int.class,int.class,int.class);
            InstallerRequestScope scope = new InstallerRequestScope(request);
            InstallerLaunchScope launchScope = new InstallerLaunchScope();
            // Its compiled body may contain an inlined supervisor.resolveIntent call.
            if (!deoptimize(requestResolve)) throw new IllegalStateException("Request resolution deoptimization unavailable");
            // Install the inner hook first. It remains inert if the outer hook cannot be installed.
            hook(resolve).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                Object original = chain.proceed(); // Native failures propagate unchanged and are never retried.
                Configuration config=configuration;
                if (!config.enabled() || config.target().isEmpty()) return original;
                try {
                    if (!InstallerRouting.stockEntry((ResolveInfo) original)) return original;
                    Intent intent = (Intent)chain.getArg(0);
                    String type = (String) chain.getArg(1);
                    int user = (int)chain.getArg(2);
                    InstallerRouting.Origin origin = scope.originFor(intent, type, user, (int) chain.getArg(3),
                            (int) chain.getArg(4), chain.getThisObject());
                    if (origin == null) return original;
                    ResolveInfo routed=InstallerRouting.route(config.enabled(),config.target(),intent,type,user,origin,(ResolveInfo)original,
                            new InstallerRouting.Resolver() {
                                public ResolveInfo resolve(Intent candidate) throws Throwable {
                                    Object[] args = chain.getArgs().toArray(); args[0] = candidate;
                                    return (ResolveInfo)chain.proceed(args);
                                }
                                public java.util.List<ResolveInfo> query(Intent candidate) throws ReflectiveOperationException {
                                    return InstallerHandlerQuery.query(chain.getThisObject(),candidate,type,user);
                                }
                            });
                    if (routed == original) return original;
                    if (origin.source() == InstallerRouting.Source.DIRECT) launchScope.mark(intent,origin,user);
                    DiagnosticPoint.INSTALLER.observed();
                    if (origin.source() == InstallerRouting.Source.SYSTEM_UI_NOTIFICATION)
                        DiagnosticReporter.detail(DiagnosticPoint.INSTALLER, DiagnosticPoint.State.ACTIVE,
                                "SystemUI APK handoff");
                    return routed;
                } catch (Throwable failure) { warn("resolution",failure); return original; }
            });
            hook(requestResolve).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                if (!configuration.enabled()) return chain.proceed();
                return scope.within(chain.getThisObject(),chain::proceed);
            });
            installConfirmationHook(loader,launchScope);
            DiagnosticReporter.report(DiagnosticPoint.INSTALLER, DiagnosticPoint.State.INSTALLED);
            if (!scope.supportsNotifications())
                DiagnosticReporter.detail(DiagnosticPoint.INSTALLER, DiagnosticPoint.State.PARTIAL,
                        "PendingIntentRecord unavailable");
            log(Log.INFO,"ColorOSEnhance","Installer routing hook loaded, notification contract matched="
                    + scope.supportsNotifications());
        } catch (Throwable failure) { DiagnosticReporter.report(DiagnosticPoint.INSTALLER, DiagnosticPoint.State.UNSUPPORTED); warn("initialization",failure); }
    }
    private void installConfirmationHook(ClassLoader loader,InstallerLaunchScope scope) {
        try {
            Class<?> starter=Class.forName("com.android.server.wm.ActivityStarter",false,loader);
            Class<?> record=Class.forName("com.android.server.wm.ActivityRecord",false,loader);
            Class<?> manager=Class.forName("com.android.server.wm.OplusAppStartConfirmManager",false,loader);
            Method execute=starter.getDeclaredMethod("execute");
            Method confirm=manager.getDeclaredMethod("getCheckConformIntent",String.class,ActivityInfo.class,
                    Intent.class,int.class,int.class,record,int.class,int.class,ActivityOptions.class);
            Method check=manager.getDeclaredMethod("checkStartActivityForConfirm",record,ActivityInfo.class,
                    Intent.class,int.class,int.class,String.class,ActivityOptions.class,
                    Class.forName("android.app.ProfilerInfo",false,loader),boolean.class);
            if(!deoptimize(check)) throw new IllegalStateException("Confirmation deoptimization unavailable");
            hook(confirm).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain->{
                Configuration config=configuration;
                try {
                    if(config.enabled() && config.skip() && InstallerLaunchScope.ordinaryConfirmation((int)chain.getArg(7))
                            && scope.matches((Intent)chain.getArg(2),(ActivityInfo)chain.getArg(1),
                                (int)chain.getArg(3),(String)chain.getArg(0),(int)chain.getArg(6),config.target())) {
                        if(warnings.add("confirmation applied"))log(Log.INFO,"ColorOSEnhance","Installer APK opening confirmation skipped");
                        DiagnosticPoint.INSTALLER_CONFIRM.observed();
                        return null; // Earlier malicious-app/blocked-type checks still run natively.
                    }
                } catch(Throwable failure) {warn("confirmation request",failure);}
                return chain.proceed();
            });
            hook(execute).setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain->{
                Configuration config=configuration;
                return config.enabled() && config.skip() ? scope.within(chain::proceed) : chain.proceed();
            });
            DiagnosticReporter.report(DiagnosticPoint.INSTALLER_CONFIRM, DiagnosticPoint.State.INSTALLED);
            log(Log.INFO,"ColorOSEnhance","Installer confirmation hook loaded (request-scoped)");
        } catch(Throwable failure) {DiagnosticReporter.report(DiagnosticPoint.INSTALLER_CONFIRM, DiagnosticPoint.State.UNSUPPORTED);warn("confirmation initialization",failure);}
    }
    private void reload() {
        try {
            var values=preferences.getAll();
            configuration=new Configuration(Boolean.TRUE.equals(values.get("enabled")),
                    Boolean.TRUE.equals(values.get("skip_confirmation")),InstallerPreferences.target(values),
                    Boolean.TRUE.equals(values.get(InstallerPreferences.SKIP_ADB_CONFIRMATION)));
        } catch (RuntimeException failure) {
            configuration=OFF;
            DiagnosticReporter.failure(DiagnosticPoint.ADB_INSTALL_CONFIRM, failure);
            warn("configuration",failure);
        }
    }
    private void warn(String operation,Throwable failure) {
        if (warnings.add(operation)) {
            DiagnosticReporter.failure(DiagnosticPoint.INSTALLER, failure);
            log(Log.WARN,"ColorOSEnhance",
                    "Installer routing "+operation+" unavailable ("+failure.getClass().getSimpleName()+")");
        }
    }
}
