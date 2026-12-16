package dev.howard.colorosenhance.migration;

import android.os.Handler;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Main-thread coordinator shared by package replacement, service binding and foreground entry. */
final class ActivationRecovery<T> {
    static final long WAIT_MS = 6_000;
    private final Handler main;
    private final Executor worker;
    private final Supplier<T> current;
    private final Consumer<T> reconcile;
    private final ArrayList<Runnable> pending = new ArrayList<>();
    private final Runnable timeout = this::finish;
    private boolean running;

    ActivationRecovery(Handler main, Executor worker, Supplier<T> current, Consumer<T> reconcile) {
        this.main = main;
        this.worker = worker;
        this.current = current;
        this.reconcile = reconcile;
    }

    void afterReplacement(Runnable finishBroadcast) {
        if (pending.isEmpty()) main.postDelayed(timeout, WAIT_MS);
        pending.add(finishBroadcast);
        request();
    }

    void request() {
        if (running) return;
        T service = current.get();
        if (service == null) return;
        running = true;
        try {
            worker.execute(() -> {
                try { reconcile.accept(service); }
                finally { main.post(() -> completed(service)); }
            });
        } catch (RuntimeException unavailable) {
            running = false;
            finish();
        }
    }

    private void completed(T service) {
        running = false;
        if (current.get() != service) {
            // A new binding may have arrived while the stale one was being read.
            request();
            return;
        }
        finish();
    }

    private void finish() {
        main.removeCallbacks(timeout);
        for (Runnable callback : pending) callback.run();
        pending.clear();
    }
}
