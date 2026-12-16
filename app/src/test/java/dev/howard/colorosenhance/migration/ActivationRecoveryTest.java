package dev.howard.colorosenhance.migration;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayDeque;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36)
@LooperMode(LooperMode.Mode.PAUSED)
public class ActivationRecoveryTest {
    private final ArrayDeque<Runnable> work = new ArrayDeque<>();
    private final SharedPreferences local = prefs("package_migration_v1");
    private final SharedPreferences gate = prefs(PackageActivation.GROUP);
    private Object service;
    private int finishes;
    private final ActivationRecovery<Object> recovery = new ActivationRecovery<>(
            new Handler(Looper.getMainLooper()), work::add, () -> service, bound -> {
                PackageActivation.reconcile(local, 0, group -> {
                    if (service != bound) throw new IllegalStateException();
                    return prefs(group);
                }, () -> false);
            });

    private static SharedPreferences prefs(String group) {
        return RuntimeEnvironment.getApplication().getSharedPreferences(group, Context.MODE_PRIVATE);
    }
    private void replace() { recovery.afterReplacement(() -> finishes++); }
    private void runNext() {
        work.remove().run();
        shadowOf(Looper.getMainLooper()).idle();
    }
    private void timeout() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ActivationRecovery.WAIT_MS + 1));
    }

    @Test public void alreadyConnectedReplacementAndBindShareOneWrite() {
        local.edit().putBoolean("complete", true).commit();
        service = new Object();
        recovery.request();
        replace();
        recovery.request();
        assertEquals(1, work.size());
        assertEquals(0, finishes);
        runNext();
        assertTrue(gate.getBoolean(PackageActivation.READY, false));
        timeout();
        assertEquals(1, finishes);
    }

    @Test public void delayedBindRecoversDuringTheBroadcast() {
        local.edit().putBoolean("complete", true).commit();
        replace();
        assertTrue(work.isEmpty());
        assertEquals(0, finishes);
        service = new Object();
        recovery.request();
        runNext();
        assertTrue(gate.getBoolean(PackageActivation.READY, false));
        assertEquals(1, finishes);
    }

    @Test public void timeoutReleasesTheBroadcastAndAllowsForegroundRetry() {
        local.edit().putBoolean("complete", true).commit();
        replace();
        timeout();
        assertEquals(1, finishes);
        assertFalse(gate.contains(PackageActivation.READY));
        service = new Object();
        recovery.request();
        runNext();
        assertTrue(gate.getBoolean(PackageActivation.READY, false));
        assertEquals(1, finishes);
    }

    @Test public void timeoutAlsoBoundsASlowWorkerAndNeverFinishesTwice() {
        service = new Object();
        replace();
        timeout();
        assertEquals(1, finishes);
        runNext();
        assertEquals(1, finishes);
        assertFalse(gate.contains(PackageActivation.READY));
        assertFalse(local.contains("complete"));
    }

    @Test public void serviceReplacementDuringRecoveryRetriesAgainstTheNewBinding() {
        local.edit().putBoolean("complete", true).commit();
        service = new Object();
        replace();
        service = new Object();
        recovery.request();
        runNext();
        assertFalse(gate.contains(PackageActivation.READY));
        assertEquals(0, finishes);
        runNext();
        assertTrue(gate.getBoolean(PackageActivation.READY, false));
        assertEquals(1, finishes);
    }
}
