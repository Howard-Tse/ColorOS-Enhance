package dev.howard.colorosenhance.diagnostics;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.pm.ApplicationInfo;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.AtomicFile;
import android.util.Log;
import dev.howard.colorosenhance.BuildConfig;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One gate shared by all feature entry points in each protected host process. */
public final class ProcessCrashGuard {
    private static final String TAG = "ColorOSEnhanceSafety";
    private static final int FILE_LIMIT = 24_576;

    private static Boolean allowed;
    private static AtomicFile file;
    private static State state;

    private record State(int version, String retry, boolean safe, long enabledAt, long trackingSince,
                         List<CrashLoopPolicy.Run> runs) { }

    private ProcessCrashGuard() { }

    public static synchronized boolean allowHooks(XposedModule module, PackageReadyParam param) {
        DiagnosticPoint point = pointFor(param.getPackageName());
        if (point == null || !param.isFirstPackage() || param.getApplicationInfo().uid != Process.myUid()) return true;
        if (allowed != null) return allowed;

        long now = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();
        try {
            file = stateFile(param.getApplicationInfo());
            State previous = readState();
            String retry = retryRequest(module, point.scope);
            boolean requested = !retry.isEmpty() && !retry.equals(previous.retry);
            var exits = systemExits(param.getPackageName());
            var runs = CrashLoopPolicy.reconcile(previous.runs, exits == null ? List.of() : exits, now);
            boolean freshVersion = previous.version != BuildConfig.VERSION_CODE;
            long trackingSince = requested || freshVersion ? now : previous.trackingSince;
            boolean safe = !requested && (previous.safe || !freshVersion
                    && CrashLoopPolicy.requiresSafeMode(runs, now, elapsed, trackingSince));
            long enabledAt = safe ? (previous.safe ? previous.enabledAt : now) : 0;

            var nextRuns = new ArrayList<>(runs);
            if (!safe) nextRuns.add(new CrashLoopPolicy.Run(Process.myPid(), now, elapsed, null));
            if (nextRuns.size() > CrashLoopPolicy.MAX_RUNS) nextRuns.removeFirst();
            state = new State(BuildConfig.VERSION_CODE, requested ? retry : previous.retry, safe, enabledAt,
                    trackingSince, nextRuns);
            allowed = !safe;
            boolean persisted = writeState(state);
            boolean javaObserver = !safe && persisted && installJavaObserver(module);

            for (var run : runs) reportExit(point, run.exit(), now);
            if (safe) {
                DiagnosticReporter.report(point, DiagnosticPoint.State.SAFE_MODE);
                DiagnosticReporter.history(point, DiagnosticPoint.State.SAFE_MODE, enabledAt,
                        "Three confirmed crash exits in 120 seconds; feature hooks suspended");
                Log.w(TAG, "Feature hooks suspended for " + param.getPackageName());
            } else {
                DiagnosticReporter.report(point, persisted && exits != null
                        ? DiagnosticPoint.State.READY : DiagnosticPoint.State.PARTIAL);
                if (requested && persisted)
                    DiagnosticReporter.detail(point, DiagnosticPoint.State.READY, "Manual retry applied");
                if (exits == null)
                    DiagnosticReporter.detail(point, DiagnosticPoint.State.PARTIAL, javaObserver
                            ? "Android exit history unavailable; watching uncaught Java exceptions"
                            : "Android exit history and Java crash callback unavailable");
            }
            if (!persisted)
                DiagnosticReporter.detail(point, DiagnosticPoint.State.PARTIAL, "Cannot persist crash protection state");
        } catch (ReflectiveOperationException | IOException | RuntimeException | LinkageError unavailable) {
            if (allowed == null) allowed = true;
            DiagnosticReporter.report(point, allowed ? DiagnosticPoint.State.PARTIAL : DiagnosticPoint.State.SAFE_MODE);
            DiagnosticReporter.detail(point, DiagnosticPoint.State.PARTIAL, "Crash protection initialization incomplete");
        }
        return allowed;
    }

    private static DiagnosticPoint pointFor(String name) {
        if (DiagnosticPoint.Scope.UI.packageName.equals(name)) return DiagnosticPoint.CRASH_SYSTEM_UI;
        if (DiagnosticPoint.Scope.LAUNCHER.packageName.equals(name)) return DiagnosticPoint.CRASH_LAUNCHER;
        return null;
    }

    private static String retryRequest(XposedModule module, DiagnosticPoint.Scope scope) {
        try {
            String cached = module.getRemotePreferences(CrashLoopPolicy.PREFERENCES)
                    .getString(CrashLoopPolicy.retryKey(scope), "");
            return cached != null && cached.length() <= 64 ? cached : "";
        } catch (RuntimeException | LinkageError unavailable) { return ""; }
    }

    @SuppressLint("PrivateApi") // PackageReady runs before Application.attach. Use the host's own DE directory.
    private static AtomicFile stateFile(ApplicationInfo info) throws ReflectiveOperationException, IOException {
        String path = (String) ApplicationInfo.class.getField("deviceProtectedDataDir").get(info);
        if (path == null) throw new IOException("Missing device-protected directory");
        File folder = new File(path, "files");
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())
            throw new IOException("Cannot open host state directory");
        return new AtomicFile(new File(folder, BuildConfig.PUBLIC_APPLICATION_ID + ".crash-guard.json"));
    }

    private static State readState() throws IOException {
        try (var source = file.openRead()) {
            byte[] data = source.readNBytes(FILE_LIMIT + 1);
            if (data.length > FILE_LIMIT) return emptyState();
            JSONObject object = new JSONObject(new String(data, StandardCharsets.UTF_8));
            JSONArray entries = object.getJSONArray("runs");
            if (entries.length() > CrashLoopPolicy.MAX_RUNS) return emptyState();
            var runs = new ArrayList<CrashLoopPolicy.Run>(entries.length());
            for (int i = 0; i < entries.length(); i++) {
                JSONArray row = entries.getJSONArray(i);
                int pid = row.getInt(0);
                CrashLoopPolicy.Exit exit = row.length() == 7 ? new CrashLoopPolicy.Exit(pid, row.getLong(3),
                        CrashLoopPolicy.Kind.valueOf(row.getString(4)), row.getInt(5), row.getString(6)) : null;
                runs.add(new CrashLoopPolicy.Run(pid, row.getLong(1), row.getLong(2), exit));
            }
            return new State(object.getInt("version"), object.getString("retry"), object.getBoolean("safe"),
                    object.getLong("enabled_at"), object.optLong("tracking_since"), runs);
        } catch (java.io.FileNotFoundException | JSONException | IllegalArgumentException invalidOrAbsent) {
            return emptyState();
        }
    }

    private static State emptyState() {
        return new State(BuildConfig.VERSION_CODE, "", false, 0, 0, List.of());
    }

    private static boolean writeState(State value) {
        FileOutputStream output = null;
        try {
            JSONArray entries = new JSONArray();
            for (var run : value.runs) {
                JSONArray row = new JSONArray().put(run.pid()).put(run.start()).put(run.elapsed());
                if (run.exit() != null) {
                    var exit = run.exit();
                    row.put(exit.time()).put(exit.kind().name()).put(exit.status()).put(exit.detail());
                }
                entries.put(row);
            }
            var object = new JSONObject().put("version", value.version).put("retry", value.retry)
                    .put("safe", value.safe).put("enabled_at", value.enabledAt)
                    .put("tracking_since", value.trackingSince).put("runs", entries);
            output = file.startWrite();
            output.write(object.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
            return true;
        } catch (IOException | JSONException | RuntimeException failure) {
            if (output != null) file.failWrite(output);
            return false;
        }
    }

    @SuppressLint("PrivateApi") // The caller is the protected package's own UID, before its Context is available.
    private static List<CrashLoopPolicy.Exit> systemExits(String packageName) {
        try {
            Object service = ActivityManager.class.getDeclaredMethod("getService").invoke(null);
            Class<?> type = Class.forName("android.app.IActivityManager");
            int userId = (int) UserHandle.class.getMethod("getUserId", int.class).invoke(null, Process.myUid());
            Object slice = type.getMethod("getHistoricalProcessExitReasons", String.class,
                    int.class, int.class, int.class).invoke(service, packageName, 0, 24, userId);
            if (slice == null) return List.of();
            if (!(slice.getClass().getMethod("getList").invoke(slice) instanceof List<?> records)) return null;
            var exits = new ArrayList<CrashLoopPolicy.Exit>();
            for (Object item : records) {
                if (!(item instanceof ApplicationExitInfo exit) || exit.getPackageUid() != Process.myUid()
                        || !packageName.equals(exit.getProcessName())) continue;
                var kind = switch (exit.getReason()) {
                    case ApplicationExitInfo.REASON_CRASH -> CrashLoopPolicy.Kind.JAVA;
                    case ApplicationExitInfo.REASON_CRASH_NATIVE -> CrashLoopPolicy.Kind.NATIVE;
                    case ApplicationExitInfo.REASON_SIGNALED -> nativeCrashSignal(exit.getStatus())
                            ? CrashLoopPolicy.Kind.NATIVE : CrashLoopPolicy.Kind.OTHER;
                    default -> CrashLoopPolicy.Kind.OTHER;
                };
                exits.add(new CrashLoopPolicy.Exit(exit.getPid(), exit.getTimestamp(), kind, exit.getStatus(), ""));
            }
            return exits;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static boolean nativeCrashSignal(int signal) {
        // Some firmware records native aborts as a signal exit before crash reporting catches up.
        return signal == android.system.OsConstants.SIGABRT || signal == android.system.OsConstants.SIGSEGV
                || signal == android.system.OsConstants.SIGBUS || signal == android.system.OsConstants.SIGILL
                || signal == android.system.OsConstants.SIGFPE || signal == android.system.OsConstants.SIGTRAP;
    }

    @SuppressLint("PrivateApi") // Keep Android's original fatal handler and observe it before process death.
    private static boolean installJavaObserver(XposedModule module) {
        try {
            var handler = Class.forName("com.android.internal.os.RuntimeInit$LoggingHandler");
            var uncaught = handler.getDeclaredMethod("uncaughtException", Thread.class, Throwable.class);
            module.hook(uncaught).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                try {
                    if (chain.getArg(1) instanceof Throwable fatal) rememberJavaCrash(fatal);
                } catch (Throwable ignored) {
                    // Fatal reporting must never replace Android's crash handling.
                }
                return chain.proceed();
            });
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static synchronized void rememberJavaCrash(Throwable error) {
        if (state == null || state.safe || state.runs.isEmpty()) return;
        var runs = state.runs;
        var last = runs.getLast();
        if (last.pid() != Process.myPid() || last.exit() != null) return;
        var exit = new CrashLoopPolicy.Exit(last.pid(), System.currentTimeMillis(), CrashLoopPolicy.Kind.JAVA,
                0, DiagnosticFailure.describe(error));
        runs.set(runs.size() - 1, last.withExit(exit));
        writeState(state);
    }

    private static void reportExit(DiagnosticPoint point, CrashLoopPolicy.Exit exit, long now) {
        if (exit == null || !exit.crashed() || exit.time() <= 0 || exit.time() > now
                || exit.time() < now - DiagnosticStore.RETENTION_MS) return;
        String detail = "Uncaught Java exception";
        if (exit.kind() == CrashLoopPolicy.Kind.NATIVE)
            detail = exit.status() > 0 ? "Native crash, signal=" + exit.status() : "Native crash";
        if (DiagnosticReporter.validDetail(exit.detail()) && !exit.detail().isEmpty())
            detail += " | " + exit.detail();
        if (detail.length() > DiagnosticReporter.MAX_DETAIL) detail = detail.substring(0, DiagnosticReporter.MAX_DETAIL);
        DiagnosticReporter.history(point, DiagnosticPoint.State.FAILED, exit.time(), detail);
    }
}
