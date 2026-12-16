package dev.lsposed.fluidcloud;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CapsuleMarqueeRedrawTest {
    private final CapsuleMarqueeRedraw redraw = new CapsuleMarqueeRedraw();
    private ActivityController<Activity> activity;
    private FrameLayout root, host;
    private View output;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().visible();
        root = new FrameLayout(activity.get());
        activity.get().setContentView(root);
        host = new FrameLayout(activity.get());
        output = new View(activity.get());
        root.addView(host);
        root.addView(output);
        int spec = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
        root.measure(spec, spec);
        root.layout(0, 0, 100, 100);
        root.draw(new Canvas(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)));
        assertTrue(host.isAttachedToWindow());
        assertTrue(output.isShown());
        redraw.drawn(host, output);
        shadowOf(output).clearWasInvalidated();
    }

    @After public void cleanup() {
        redraw.clear();
        activity.pause().stop().destroy();
    }

    private boolean redrawsOutput() {
        host.invalidate();
        assertTrue(host.isDirty());
        root.getViewTreeObserver().dispatchOnPreDraw();
        boolean result = shadowOf(output).wasInvalidated();
        shadowOf(output).clearWasInvalidated();
        return result;
    }

    @Test public void dirtyHostUpdatesProjectionOncePerRecording() {
        root.getViewTreeObserver().dispatchOnPreDraw();
        assertFalse(shadowOf(output).wasInvalidated());
        assertTrue(redrawsOutput());
        assertFalse(redrawsOutput());
        redraw.drawn(host, output);
        assertTrue(redrawsOutput());
        redraw.drawn(host, null);
        assertFalse(redrawsOutput());
    }

    @Test public void recycledHostStopsListeningUntilItRendersAgain() {
        root.removeView(host);
        root.addView(host);
        assertFalse(redrawsOutput());
        redraw.drawn(host, output);
        assertTrue(redrawsOutput());
        redraw.drawn(host, output);
        redraw.clear();
        assertFalse(redrawsOutput());
    }
}
