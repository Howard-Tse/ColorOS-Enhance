package dev.howard.colorosenhance.diagnostics;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.UserManager;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Process-local, batched diagnostics. Hook and frame callbacks never perform I/O. */
public final class DiagnosticReporter {
    private record Signal(DiagnosticPoint point, DiagnosticPoint.State state, long elapsed, String detail, long historyTime) {
        Signal(DiagnosticPoint point, DiagnosticPoint.State state, long elapsed, String detail) {
            this(point, state, elapsed, detail, 0);
        }
    }
    private record Detail(DiagnosticPoint point, DiagnosticPoint.State state, String text) { }
    static final int MAX_DETAIL = 700;
    private static final int MAX_PENDING = 96;
    private static final long MIN_INTERVAL_MS = 1_000;
    private static final Binder PROCESS = new Binder();
    private static final ArrayDeque<Signal> pending = new ArrayDeque<>();
    private static final EnumMap<DiagnosticPoint, Signal> last = new EnumMap<>(DiagnosticPoint.class);
    private static final java.util.LinkedHashMap<Detail, Long> recentDetails =
            new java.util.LinkedHashMap<>(16, .75f, true);
    private static final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "coloros-diagnostics");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private static boolean scheduled;
    private static int retries;
    private static BroadcastReceiver bootUnlock;

    static {
        worker.setKeepAliveTime(10, TimeUnit.SECONDS);
        worker.allowCoreThreadTimeOut(true);
    }

    private DiagnosticReporter() { }

    public static void execute(Runnable task) { worker.execute(task); }

    public static synchronized void report(DiagnosticPoint point, DiagnosticPoint.State state) {
        long now = SystemClock.elapsedRealtime();
        Signal previous = last.get(point);
        if (previous != null && previous.state == state) return;
        Signal next = new Signal(point, state, now, "");
        last.put(point, next);
        point.reported = state;
        // Coalesce a burst for a single probe while retaining its final state.
        if (previous != null && now - previous.elapsed < MIN_INTERVAL_MS) pending.remove(previous);
        enqueue(next);
    }

    static synchronized void observed(DiagnosticPoint point, String reason) {
        var state = point.reported;
        if (state != DiagnosticPoint.State.INSTALLED && state != DiagnosticPoint.State.READY
                && state != DiagnosticPoint.State.WAITING && state != DiagnosticPoint.State.NATIVE) return;
        report(point, DiagnosticPoint.State.ACTIVE);
        if (reason != null) detail(point, DiagnosticPoint.State.ACTIVE, reason);
    }

    /** Adds bounded technical context to history without changing the live Hook state. */
    public static synchronized void detail(DiagnosticPoint point, DiagnosticPoint.State state, String detail) {
        if (!validDetail(detail) || detail.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        var key = new Detail(point, state, detail);
        Long previous = recentDetails.get(key);
        long interval = state == DiagnosticPoint.State.FAILED ? 15_000 : MIN_INTERVAL_MS;
        if (previous != null && now - previous < interval) return;
        recentDetails.put(key, now);
        if (recentDetails.size() > MAX_PENDING) recentDetails.pollFirstEntry();
        enqueue(new Signal(point, state, now, detail));
    }

    static synchronized void history(DiagnosticPoint point, DiagnosticPoint.State state, long time, String detail) {
        if (!point.isCrashGuard() || time <= 0 || !validDetail(detail) || detail.isEmpty()) return;
        enqueue(new Signal(point, state, SystemClock.elapsedRealtime(), detail, time));
    }

    public static void failure(DiagnosticPoint point, Throwable error) {
        exceptionDetail(point, DiagnosticPoint.State.FAILED, error);
    }

    /** Keep an optional hook's installation failure and its detail on the same probe. */
    public static void unavailable(DiagnosticPoint point, Throwable error) {
        var state = error instanceof ReflectiveOperationException
                ? DiagnosticPoint.State.UNSUPPORTED : DiagnosticPoint.State.FAILED;
        report(point, state);
        exceptionDetail(point, state, error);
    }

    private static void exceptionDetail(DiagnosticPoint point, DiagnosticPoint.State state, Throwable error) {
        if (error == null) return;
        try { detail(point, state, DiagnosticFailure.describe(error)); }
        catch (RuntimeException | LinkageError ignored) { /* Never interrupt error recovery. */ }
    }

    static boolean validDetail(String detail) {
        if (detail == null || detail.length() > MAX_DETAIL) return false;
        for (int i = 0; i < detail.length(); i++)
            if (detail.charAt(i) < ' ' || detail.charAt(i) > '~') return false;
        return true;
    }

    private static void enqueue(Signal signal) {
        if (pending.size() == MAX_PENDING) pending.removeFirst();
        pending.addLast(signal);
        retries = 0;
        schedule(650);
    }

    private static void schedule(long delay) {
        if (!scheduled) {
            scheduled = true;
            worker.schedule(DiagnosticReporter::flush, delay, TimeUnit.MILLISECONDS);
        }
    }

    private static void flush() {
        ArrayList<Signal> batch;
        synchronized (DiagnosticReporter.class) { batch = new ArrayList<>(pending); }
        boolean sent = false;
        long delay = 2_000;
        try {
            Context context = currentContext();
            UserManager users = context == null ? null : context.getSystemService(UserManager.class);
            if (users != null && !users.isUserUnlocked()) {
                delay = 30_000;
                waitForUnlock(context);
            }
            else if (context != null) {
                Bundle request = new Bundle();
                String[] points = new String[batch.size()], states = new String[points.length];
                String[] details = new String[points.length];
                long[] times = new long[points.length], historyTimes = new long[points.length];
                for (int i = 0; i < batch.size(); i++) {
                    Signal signal = batch.get(i);
                    points[i] = signal.point.name(); states[i] = signal.state.name(); times[i] = signal.elapsed;
                    details[i] = signal.detail;
                    historyTimes[i] = signal.historyTime;
                }
                request.putStringArray("points", points); request.putStringArray("states", states);
                request.putStringArray("details", details);
                request.putLongArray("times", times); request.putLongArray("history_times", historyTimes);
                request.putBinder("process", PROCESS);
                Bundle response = context.getContentResolver().call(DiagnosticProvider.URI, "record",
                        batch.getFirst().point.scope.name(), request);
                sent = response != null;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // The reporter must not affect the behavior of an injected scope.
        }
        synchronized (DiagnosticReporter.class) {
            scheduled = false;
            if (sent) { pending.removeAll(batch); retries = 0; }
            if (!pending.isEmpty() && (sent || retries++ < 12)) schedule(sent ? 650 : delay);
        }
    }

    private static synchronized void waitForUnlock(Context context) {
        if (bootUnlock != null) return;
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context source, Intent intent) {
                context.unregisterReceiver(this);
                synchronized (DiagnosticReporter.class) {
                    bootUnlock = null;
                    retries = 0;
                    schedule(0);
                }
            }
        };
        context.registerReceiver(receiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED), Context.RECEIVER_NOT_EXPORTED);
        bootUnlock = receiver;
    }

    @SuppressLint("PrivateApi") // Early injected hooks have no Application context. Failure drops diagnostics only.
    private static Context currentContext() throws ReflectiveOperationException {
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Context application = (Context) thread.getMethod("currentApplication").invoke(null);
        if (application != null || android.os.Process.myUid() != android.os.Process.SYSTEM_UID) return application;
        Object current = thread.getMethod("currentActivityThread").invoke(null);
        return current == null ? null : (Context) thread.getMethod("getSystemContext").invoke(current);
    }
}
