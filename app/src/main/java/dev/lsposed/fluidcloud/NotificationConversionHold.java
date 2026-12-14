package dev.lsposed.fluidcloud;

import android.os.Handler;
import java.util.HashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** One deadline per live notification. Repeated filters and progress updates cannot extend it. */
final class NotificationConversionHold {
    // Allow the 60 ms collection coalescing interval and all 24 native 50 ms preparation checks.
    static final long TIMEOUT_MS = 1350;
    private final Handler handler;
    private final Consumer<String> timeout;
    private final HashMap<String, Runnable> waiting = new HashMap<>();

    NotificationConversionHold(Handler handler, Consumer<String> timeout) {
        this.handler = handler;
        this.timeout = timeout;
    }
    boolean start(String key) {
        if (waiting.containsKey(key)) return false;
        Runnable deadline = new Runnable() {
            @Override public void run() {
                if (waiting.remove(key, this)) timeout.accept(key);
            }
        };
        if (!handler.postDelayed(deadline, TIMEOUT_MS)) return false;
        waiting.put(key, deadline);
        return true;
    }
    boolean pending(String key) { return waiting.containsKey(key); }
    boolean finish(String key) {
        Runnable deadline = waiting.remove(key);
        if (deadline == null) return false;
        handler.removeCallbacks(deadline);
        return true;
    }
    boolean finishIf(Predicate<String> done) {
        return waiting.entrySet().removeIf(entry -> {
            if (!done.test(entry.getKey())) return false;
            handler.removeCallbacks(entry.getValue());
            return true;
        });
    }
}
