package dev.lsposed.fluidcloud;

import android.os.Handler;
import android.os.Looper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class CapsuleUnlockEventTest {
    @Test public void selectsRestoredCandidateBeforeDispatchingNativeEntry() {
        var main = shadowOf(Looper.getMainLooper());
        var dispatch = new CapsuleUnlockEvent(new Handler(Looper.getMainLooper()));
        var calls = new ArrayList<String>();
        var ready = new AtomicBoolean(false);
        dispatch.defer(() -> {
            if (!ready.get()) return false;
            calls.add("select");
            return true;
        }, () -> {
            assertTrue(dispatch.replaying());
            calls.add("animate");
        });
        main.idleFor(Duration.ofMillis(38));
        assertTrue(dispatch.pending());
        assertTrue(calls.isEmpty());
        ready.set(true);
        main.idleFor(Duration.ofMillis(255));
        assertEquals(List.of("select", "animate"), calls);
        assertFalse(dispatch.pending());
        assertFalse(dispatch.replaying());
    }

    @Test public void unavailableCandidateUsesNativeEntryOnceAndRelockCancelsTheOldEvent() {
        var main = shadowOf(Looper.getMainLooper());
        var dispatch = new CapsuleUnlockEvent(new Handler(Looper.getMainLooper()));
        var calls = new ArrayList<String>();
        dispatch.defer(() -> false, () -> calls.add("old unlock"));
        main.idleFor(Duration.ofMillis(32));
        dispatch.cancel();
        dispatch.defer(() -> false, () -> calls.add("new unlock"));
        main.idleFor(Duration.ofMillis(150));
        assertTrue(calls.isEmpty());
        main.idleFor(Duration.ofMillis(300));
        assertEquals(List.of("new unlock"), calls);
        assertFalse(dispatch.pending());
    }
}
