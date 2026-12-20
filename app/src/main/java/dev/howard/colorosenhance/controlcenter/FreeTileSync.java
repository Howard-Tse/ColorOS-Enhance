package dev.howard.colorosenhance.controlcenter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.UserManager;
import dev.howard.colorosenhance.BuildConfig;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;

import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;

/** Main-thread local projection with a single asynchronous publisher. The SystemUI process
 * can only read framework preferences. The module validates and commits writes on its behalf. */
final class FreeTileSync {
    private static final Uri URI = Uri.parse("content://" + BuildConfig.PUBLIC_APPLICATION_ID + ".free_tiles");
    private static final String BASE = "@pending_base";
    private final SharedPreferences remote;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor worker;
    private final BiFunction<String,String,String> publisher;
    private SharedPreferences local;
    private Context context;
    private String base, desired, sending, acknowledged;
    private int attempts;
    private boolean unlocked;
    private BroadcastReceiver unlock;
    private final Runnable retry = this::publish;

    FreeTileSync(SharedPreferences remote) { this(remote, Executors.newSingleThreadExecutor(), null); }

    FreeTileSync(SharedPreferences remote, Executor worker, BiFunction<String,String,String> publisher) {
        this.remote = remote;
        this.worker = worker;
        this.publisher = publisher != null ? publisher : this::submit;
    }

    SharedPreferences bind(Context host, int user) {
        Context device = host.createDeviceProtectedStorageContext();
        var storage = device.getSharedPreferences("colorosenhance_qs_positions_v1_" + user, Context.MODE_PRIVATE);
        // A system process may display a different foreground user. Never forward that user's cache.
        if (user != Process.myUid() / 100000) return storage;
        if (local == null) {
            base = remote.getString(KEY, null);
            local = storage;
            context = host.getApplicationContext();
            var positions = new java.util.HashMap<String,Object>(storage.getAll());
            Object pending = positions.remove(BASE);
            String old = encode(positions);
            if (old != null && (pending instanceof String marker && marker.equals(marker(base))
                    || base == null && !positions.isEmpty())) {
                desired = old;
                if (old.equals(base)) local.edit().remove(BASE).apply();
                else {
                    local.edit().putString(BASE, marker(base)).apply();
                    publish();
                }
            } else if (base != null) applyRemote(base);
        }
        return storage;
    }

    private static String marker(String base) { return base == null ? "" : base; }

    void save(SharedPreferences storage, Map<String,Integer> positions) {
        String encoded = encode(positions);
        if (encoded == null) throw new IllegalArgumentException("Invalid tile layout");
        var editor = storage.edit().clear();
        positions.forEach(editor::putInt);
        if (storage == local) {
            desired = encoded;
            if (sending != null || acknowledged != null || !encoded.equals(base)) editor.putString(BASE, marker(base));
            attempts = 0;
        }
        editor.apply();
        if (storage == local) publish();
    }

    void changed() {
        if (local == null) return;
        String current;
        try { current = remote.getString(KEY, null); }
        catch (RuntimeException | LinkageError unavailable) { return; }
        if (Objects.equals(current, base)) {
            if (attempts >= 4) { attempts = 0; publish(); }
            return;
        }
        if (current != null && !valid(current)) return;
        base = current;
        if (current != null && (current.equals(sending) || current.equals(acknowledged))) {
            // A newer drag can already be visible locally while the previous write is acknowledged.
            acknowledged = null;
            attempts = 0;
            if (Objects.equals(desired, current)) local.edit().remove(BASE).apply();
            else {
                local.edit().putString(BASE, marker(current)).apply();
                publish();
            }
        } else {
            acknowledged = null;
            applyRemote(current);
        }
    }

    private void applyRemote(String current) {
        var positions = decode(current == null ? EMPTY : current);
        if (positions == null) return;
        desired = current;
        var editor = local.edit().clear();
        positions.forEach(editor::putInt);
        editor.apply();
    }

    private String submit(String expected, String next) {
        var extras = new Bundle();
        extras.putString("base", expected);
        Bundle result = context.getContentResolver().call(URI, "publish", next, extras);
        return result == null ? null : result.getString("status");
    }

    // SystemUI may first bind before the module's provider is available after boot.
    private boolean waitForUnlock() {
        if (unlocked) return false;
        if (unlock != null) return true;
        try {
            var users = context.getSystemService(UserManager.class);
            if (users != null && !users.isUserUnlocked()) {
                var receiver = new BroadcastReceiver() {
                    @Override public void onReceive(Context source, Intent intent) {
                        if (unlock != this) return;
                        unlock = null;
                        context.unregisterReceiver(this);
                        changed();
                        publish();
                    }
                };
                context.registerReceiver(receiver, new IntentFilter(Intent.ACTION_USER_UNLOCKED),
                        Context.RECEIVER_NOT_EXPORTED);
                unlock = receiver;
                if (!users.isUserUnlocked()) return true;
                unlock = null;
                context.unregisterReceiver(receiver);
            }
            unlocked = true;
        } catch (RuntimeException unavailable) {
            // Fall back to the bounded provider retry path.
        }
        return false;
    }

    private void publish() {
        main.removeCallbacks(retry);
        if (sending != null || desired == null || desired.equals(base) || context == null || waitForUnlock()) return;
        String next = desired, expected = base;
        sending = next;
        worker.execute(() -> {
            String status = null;
            try {
                status = publisher.apply(expected, next);
            } catch (RuntimeException | LinkageError unavailable) {
                // Keep the local layout and its pending base for a later connection.
            }
            String answer = status;
            main.post(() -> {
                changed();
                sending = null;
                if ("ok".equals(answer) && next.equals(base)) {
                    attempts = 0;
                    publish();
                } else {
                    if ("ok".equals(answer) && Objects.equals(expected, base)) acknowledged = next;
                    if (++attempts < 4) main.postDelayed(retry, 500L * attempts);
                }
            });
        });
    }
}
