package dev.lsposed.fluidcloud;

import android.os.Handler;
import android.os.SystemClock;
import java.util.function.BooleanSupplier;

/** Gives the desktop candidate list a short window before the native entry animation. */
final class CapsuleUnlockEvent {
    private static final long WAIT_MS = 180;
    private static final long CHECK_MS = 16;
    private final Handler main;
    private final Runnable check = this::check;
    private BooleanSupplier ready;
    private Runnable event;
    private long deadline;
    private boolean replaying;

    CapsuleUnlockEvent(Handler main) { this.main = main; }

    boolean pending() { return event != null; }
    boolean replaying() { return replaying; }

    void defer(BooleanSupplier ready, Runnable event) {
        this.ready = ready;
        this.event = event;
        deadline = SystemClock.uptimeMillis() + WAIT_MS;
        main.post(check);
    }

    private void check() {
        Runnable original = event;
        if (original == null) return;
        long remaining = deadline - SystemClock.uptimeMillis();
        boolean canStart = ready.getAsBoolean();
        if (event != original) return;
        if (!canStart && remaining > 0) {
            main.postDelayed(check, Math.min(CHECK_MS, remaining));
            return;
        }
        cancel();
        replaying = true;
        try { original.run(); }
        finally { replaying = false; }
    }

    void cancel() {
        main.removeCallbacks(check);
        event = null;
        ready = null;
    }
}
