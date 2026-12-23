package dev.howard.colorosenhance.navigation;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;
import java.lang.ref.WeakReference;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE, qualifiers = "w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BackGesturePreviewTest {
    private static BackGesturePreview active() {
        WeakReference<BackGesturePreview> ref = ReflectionHelpers.getStaticField(BackGesturePreview.class, "active");
        return ref.get();
    }

    @Test public void showsBothEdgesFollowsUpdatesAndDismissesWithoutTouchTargets() {
        try (var owner = Robolectric.buildActivity(Activity.class).setup()) {
            View anchor = owner.get().getWindow().getDecorView();
            anchor.layout(0, 0, 400, 800);
            BackGesturePreview.show(anchor, 50);
            var bars = active();
            assertNotNull(bars);
            assertFalse(bars.isClickable());
            assertFalse(bars.isFocusable());
            var surface = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888);
            bars.draw(new Canvas(surface));
            for (int x : new int[]{5, 395}) {
                assertEquals(0, surface.getPixel(x, 390));
                assertTrue(Color.alpha(surface.getPixel(x, 410)) > 0);
            }
            assertEquals(0, surface.getPixel(200, 550));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
            BackGesturePreview.show(anchor, 80);
            assertSame(bars, active());
            bars.draw(new Canvas(surface));
            assertTrue(Color.alpha(surface.getPixel(5, 250)) > 0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(650));
            assertSame(bars, active());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            assertNull(active());
            assertFalse(bars.isAttachedToWindow());
            BackGesturePreview.show(anchor, 40);
            BackGesturePreview.dismiss(anchor);
            assertNull(active());
        }
    }
}
