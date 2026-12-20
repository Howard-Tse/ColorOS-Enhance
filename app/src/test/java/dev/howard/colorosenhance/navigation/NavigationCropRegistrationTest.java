package dev.howard.colorosenhance.navigation;

import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationCropRegistrationTest {
    private static final String KEY = "io.github.howard_tse.colorosenhance.navigation.crop";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Bundle destination = new Bundle();
    private final Bundle remote = new Bundle();
    private final Bundle carrier = new Bundle();

    private NativeNavigationLaunch.CardAttachment attach() {
        destination.putBundle(KEY, carrier);
        remote.putBundle(KEY, carrier);
        var registration = new NavigationCardCrop.Registration(destination, remote, carrier);
        return new NativeNavigationLaunch.CardAttachment(null, registration, null, true);
    }

    @Test public void taskOnlyOpeningCanWithdrawItsCarrierWithoutAChangeBundle() {
        remote.putBundle(KEY, carrier);
        var registration = new NavigationCardCrop.Registration(null, remote, carrier);
        registration.clear();
        assertFalse(remote.containsKey(KEY));
        remote.putBundle(KEY, new Bundle());
        registration.clear();
        assertTrue(remote.containsKey(KEY));
    }

    @Test public void retiringDuringParcelWriteKeepsAllFiveEntriesUntilShellReturns() throws Exception {
        var shell = new HandlerThread("test-shell");
        shell.start();
        var writing = new CompletableFuture<NativeNavigationLaunch.CardAttachment>();
        var released = new CompletableFuture<Thread>();
        var resume = new CountDownLatch(1);
        try {
            var write = new FutureTask<Void>(() -> {
                destination.putInt("a", 1);
                destination.putInt("b", 2);
                destination.putInt("c", 3);
                var attachment = attach();
                // ArrayMap sorts these keys by hash. Pause inside value 4, before keyAt(4).
                destination.putParcelable("gate", new Parcelable() {
                    @Override public int describeContents() { return 0; }
                    @Override public void writeToParcel(Parcel dest, int flags) {
                        writing.complete(attachment);
                        try {
                            assertTrue(resume.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException interrupted) {
                            throw new AssertionError(interrupted);
                        }
                    }
                });
                Parcel parcel = Parcel.obtain();
                try {
                    parcel.writeBundle(destination);
                    assertSame(carrier, destination.getBundle(KEY));
                    assertSame(carrier, remote.getBundle(KEY));
                } finally {
                    parcel.recycle();
                }
                return null;
            });
            assertTrue(new Handler(shell.getLooper()).post(write));
            var attachment = writing.get(5, TimeUnit.SECONDS);
            assertTrue(attachment.beginRetirement());
            attachment.clearRegistration(ui, released::completeExceptionally,
                    () -> released.complete(Thread.currentThread()));
            assertFalse(attachment.beginRetirement());
            shadowOf(ui.getLooper()).idle();
            assertFalse(released.isDone());
            resume.countDown();
            write.get(5, TimeUnit.SECONDS);
        } finally {
            resume.countDown();
            shell.quitSafely();
            shell.join(5000);
        }
        shadowOf(ui.getLooper()).idle();
        assertSame(Thread.currentThread(), released.getNow(null));
        assertEquals(4, destination.size());
        assertFalse(destination.containsKey(KEY));
        assertFalse(remote.containsKey(KEY));
    }

    @Test public void sameLooperClearsImmediatelyAndPreservesReplacementCarrier() {
        var attachment = attach();
        var replacement = new Bundle();
        remote.putBundle(KEY, replacement);
        var released = new CompletableFuture<Thread>();
        attachment.clearRegistration(ui, released::completeExceptionally, () -> {
            assertFalse(destination.containsKey(KEY));
            assertSame(replacement, remote.getBundle(KEY));
            released.complete(Thread.currentThread());
        });
        assertSame(Thread.currentThread(), released.getNow(null));
    }

    @Test public void stoppedShellNeverFallsBackToRemovingKeysFromUi() throws Exception {
        var shell = new HandlerThread("stopped-shell");
        shell.start();
        var attached = new FutureTask<>(this::attach);
        try {
            assertTrue(new Handler(shell.getLooper()).post(attached));
            attached.get(5, TimeUnit.SECONDS);
        } finally {
            shell.quitSafely();
            shell.join(5000);
        }
        assertFalse(shell.isAlive());
        var released = new CompletableFuture<Thread>();
        attached.get().clearRegistration(ui, released::completeExceptionally,
                () -> released.complete(Thread.currentThread()));
        assertSame(Thread.currentThread(), released.getNow(null));
        assertSame(carrier, destination.getBundle(KEY));
        assertSame(carrier, remote.getBundle(KEY));
    }
}
