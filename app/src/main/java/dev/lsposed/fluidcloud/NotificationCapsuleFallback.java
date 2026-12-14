package dev.lsposed.fluidcloud;

import android.os.Handler;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Some apps cancel a group member and post its replacement separately. */
final class NotificationCapsuleFallback {
    // Allow the replacement to arrive before animating back to an older
    // sibling. This wait only applies to the collapsed template.
    static final long REPOST_MS = 1000;
    private final Map<String, Runnable> waiting = new HashMap<>();
    private final Handler handler;
    private final Consumer<String> expire;

    NotificationCapsuleFallback(Handler handler, Consumer<String> expire) {
        this.handler = handler;
        this.expire = expire;
    }

    boolean hold(String key, NotificationCloudGrouping.RenderVersion previous,
                 NotificationCloudGrouping.RenderVersion next, boolean eligible) {
        boolean older = previous != null && next.count() < previous.count() && next.latest() < previous.latest();
        if (!eligible || !older) {
            Runnable callback = waiting.remove(key);
            if (callback != null) handler.removeCallbacks(callback);
            return false;
        }
        if (waiting.containsKey(key)) return true;
        Runnable callback = () -> {
            waiting.remove(key);
            expire.accept(key);
        };
        if (!handler.postDelayed(callback, REPOST_MS)) return false;
        waiting.put(key, callback);
        return true;
    }

    void retain(Set<String> live) {
        waiting.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) return false;
            handler.removeCallbacks(entry.getValue());
            return true;
        });
    }
}
