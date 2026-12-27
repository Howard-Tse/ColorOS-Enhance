package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class NotificationFolderDrawPauseTest {
    private final Handler main = new Handler(Looper.getMainLooper());
    private ActivityController<Activity> host;
    private FrameLayout parent, stack;
    private boolean accelerated = true;

    @Before public void attach() {
        host = Robolectric.buildActivity(Activity.class).setup();
        parent = new FrameLayout(host.get());
        stack = new FrameLayout(host.get()) {
            @Override public boolean isHardwareAccelerated() { return accelerated; }
        };
        parent.addView(stack);
        host.get().setContentView(parent);
        stack.setTransitionAlpha(0f);
    }

    @After public void close() { host.close(); }

    @Test public void liveDragKeepsStackShownUntilRelease() {
        assertNull(NotificationFolderDrawPause.begin(stack, main, true));
        assertTrue(stack.isShown());
        var pause = NotificationFolderDrawPause.begin(stack, main, false);
        assertFalse(stack.isShown());
        pause.restore();
        assertTrue(stack.isShown());
    }

    @Test public void queueRestoresVisibilityWithoutWaitingForAnotherAnimatorTick() {
        stack.setAlpha(.6f);
        stack.setTranslationY(12f);
        stack.scrollTo(0, 35);
        var pause = NotificationFolderDrawPause.begin(stack, main, false);
        assertNotNull(pause);
        assertEquals(View.INVISIBLE, stack.getVisibility());
        assertNull(NotificationFolderDrawPause.begin(stack, main, false));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(View.VISIBLE, stack.getVisibility());
        assertEquals(0f, stack.getTransitionAlpha(), 0f);
        assertEquals(.6f, stack.getAlpha(), .001f);
        assertEquals(12f, stack.getTranslationY(), 0f);
        assertEquals(35, stack.getScrollY());
    }

    @Test public void interruptedSwapCannotRevealTheNextSwap() {
        var first = NotificationFolderDrawPause.begin(stack, main, false);
        first.restore();
        assertEquals(View.VISIBLE, stack.getVisibility());
        assertFalse(main.hasCallbacks(first));
        var next = NotificationFolderDrawPause.begin(stack, main, false);
        first.run();
        first.restore();
        assertEquals(View.INVISIBLE, stack.getVisibility());
        next.restore();
        assertEquals(View.VISIBLE, stack.getVisibility());
    }

    @Test public void nativeGoneTakesPriorityAndDetachCannotLeaveHiddenStack() {
        var pause = NotificationFolderDrawPause.begin(stack, main, false);
        stack.setVisibility(View.GONE);
        pause.restore();
        assertEquals(View.GONE, stack.getVisibility());
        stack.setVisibility(View.VISIBLE);
        var second = NotificationFolderDrawPause.begin(stack, main, false);
        parent.removeView(stack);
        second.restore();
        assertEquals(View.VISIBLE, stack.getVisibility());
        assertNull(NotificationFolderDrawPause.begin(stack, main, false));
    }

    @Test public void neverSkipsVisiblePixelsOrChangesNativeHiddenState() {
        stack.setTransitionAlpha(.001f);
        assertNull(NotificationFolderDrawPause.begin(stack, main, false));
        stack.setTransitionAlpha(0f);
        for (int state : new int[]{View.INVISIBLE, View.GONE}) {
            stack.setVisibility(state);
            assertNull(NotificationFolderDrawPause.begin(stack, main, false));
            assertEquals(state, stack.getVisibility());
        }
        stack.setVisibility(View.VISIBLE);
        accelerated = false;
        assertNull(NotificationFolderDrawPause.begin(stack, main, false));
        assertEquals(View.VISIBLE, stack.getVisibility());
    }
}
