package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class NotificationFolderSurfaceTest {
    public static final class Stack {
        boolean enabled = true;
        int writes;
        public boolean getBlurEnabled() { return enabled; }
        public void setBlurEnabled(boolean value) { enabled = value; writes++; }
    }

    public static final class Proxy {
        final Stack stack = new Stack();
        View owner;
        Drawable normal;
        public View getView() { return owner; }
        public Stack getMultiPlatformBlurHelper() { return stack; }
        public Drawable getBlurDrawable(Drawable fallback) { return normal != null ? normal : fallback; }
    }

    public static final class Overlay extends View {
        final Proxy proxy = new Proxy();
        int window = VISIBLE;
        int lookups;
        boolean broken;
        Overlay() { super(RuntimeEnvironment.getApplication()); proxy.owner = this; }
        @Override public int getWindowVisibility() { return window; }
        public Proxy getCurrentBlurProxy() {
            lookups++;
            if (broken) throw new IllegalStateException();
            return proxy;
        }
    }

    private final Overlay overlay = new Overlay();
    private final NotificationFolderSurface.CardMaterial material = new NotificationFolderSurface.CardMaterial(overlay);

    private void register() { overlay.getViewTreeObserver().addOnPreDrawListener(material); }
    private void draw() { assertFalse(overlay.getViewTreeObserver().dispatchOnPreDraw()); }

    @Test public void switchesOnlyTheStackLayerAtFirstVisibleDraw() {
        overlay.window = View.GONE;
        register();
        draw();
        assertEquals(0, overlay.lookups);
        overlay.window = View.VISIBLE;
        overlay.proxy.normal = new ColorDrawable();
        draw();
        draw();
        assertFalse(overlay.proxy.stack.enabled);
        assertEquals(1, overlay.proxy.stack.writes);
        assertEquals(1, overlay.lookups);
    }

    @Test public void detachCancelsPendingWorkAndReattachCanTryAgain() {
        overlay.proxy.normal = new ColorDrawable();
        register();
        material.cancel();
        draw();
        assertEquals(0, overlay.lookups);
        register();
        draw();
        assertEquals(1, overlay.proxy.stack.writes);
    }

    @Test public void missingNormalDrawableKeepsNativeFallback() {
        register();
        draw();
        assertTrue(overlay.proxy.stack.enabled);
        assertEquals(0, overlay.proxy.stack.writes);
    }

    @Test public void neverChangesAnotherViewsProxyOrAnInactiveStack() {
        overlay.proxy.owner = new View(overlay.getContext());
        overlay.proxy.normal = new ColorDrawable();
        register();
        draw();
        assertTrue(overlay.proxy.stack.enabled);
        overlay.proxy.owner = overlay;
        overlay.proxy.stack.enabled = false;
        register();
        draw();
        assertEquals(0, overlay.proxy.stack.writes);
    }

    @Test public void firmwareFailureDoesNotCancelDrawingOrRetryEveryFrame() {
        overlay.broken = true;
        register();
        draw();
        draw();
        assertTrue(overlay.proxy.stack.enabled);
        assertEquals(1, overlay.lookups);
    }
}
