package dev.howard.colorosenhance;

import android.os.Looper;
import org.junit.rules.ExternalResource;
import org.robolectric.Shadows;

/** For Robolectric tests that close a Compose host before returning. */
public final class ComposeTeardownRule extends ExternalResource {
    @Override protected void after() {
        // Disposing a composition posts cancellation work to AndroidUiDispatcher.
        // The dispatcher outlives Robolectric's per-test queue. Let its pending
        // callback run before reset, or future dispatches can stay queued forever.
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
