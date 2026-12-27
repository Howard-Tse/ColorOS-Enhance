package dev.howard.colorosenhance.controlcenter;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class TileVisibilityTest {
    private static void window(View view, int visibility) {
        // Robolectric's window manager does not deliver the real QS window visibility event.
        Object attach = org.robolectric.util.ReflectionHelpers.getField(view,"mAttachInfo");
        org.robolectric.util.ReflectionHelpers.setField(attach,"mWindowVisibility",visibility);
        assertEquals(visibility,view.getWindowVisibility());
    }
    @Test public void programmaticExpansionAndGestureUseTheSameAppliedRoot() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var view = new FrameLayout(controller.get());
            view.setVisibility(View.INVISIBLE);
            controller.get().setContentView(view);
            controller.visible();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue("attached",view.isAttachedToWindow());
            window(view,View.VISIBLE);
            var events = new ArrayList<Boolean>();
            var gate = new TileVisibility(() -> events.add(true), () -> events.add(false));
            gate.watch(view);
            for (boolean endsWithTracking : new boolean[]{false,true}) {
                // updateMoveExpandHeight always dispatches false, including at fraction=1.
                for (float fraction : new float[]{0f,.01f,.70f,1f,1f}) {
                    boolean hint = endsWithTracking && fraction == 1f;
                    view.setVisibility((fraction != 0 || hint) ? View.VISIBLE : View.INVISIBLE);
                    assertEquals(fraction > 0,gate.sync());
                }
                view.setVisibility(View.INVISIBLE);
                assertFalse(gate.sync());
            }
            assertEquals(List.of(true,false,true,false),events);
            gate.clear();
        }
    }

    @Test public void delayedParentVisibilityWindowDetachAndRootReplacementStopCleanly() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var parent = new FrameLayout(controller.get());
            var root = new View(controller.get());
            parent.addView(root);
            parent.setVisibility(View.INVISIBLE);
            controller.get().setContentView(parent);
            controller.visible();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue("attached",root.isAttachedToWindow());
            window(root,View.VISIBLE);
            var events = new ArrayList<Boolean>();
            var gate = new TileVisibility(() -> events.add(true), () -> events.add(false));
            gate.watch(root);
            assertFalse(gate.sync());
            parent.setVisibility(View.VISIBLE);
            parent.getViewTreeObserver().dispatchOnGlobalLayout();
            assertEquals(List.of(true),events);
            window(root,View.GONE);
            gate.onWindowVisibilityChanged(View.GONE);
            assertFalse(gate.sync());
            window(root,View.VISIBLE);
            gate.onWindowVisibilityChanged(View.VISIBLE);
            parent.removeView(root);
            assertFalse(gate.sync());
            parent.addView(root);
            assertTrue(gate.sync());
            var other = new View(controller.get());
            parent.addView(other);
            gate.watch(other);
            parent.removeView(root);
            assertTrue(gate.sync());
            gate.clear();
            parent.getViewTreeObserver().dispatchOnGlobalLayout();
            assertEquals(List.of(true,false,true,false,true,false,true,false),events);
        }
    }
}
