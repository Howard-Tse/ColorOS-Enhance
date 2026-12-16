package dev.howard.colorosenhance.icons;

import android.app.Activity;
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
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class ShadeBackdropHandoffTest {
    private final ShadeBackdropHandoff handoff = new ShadeBackdropHandoff();
    private ActivityController<Activity> home, shade;
    private View bar, mirror, behind;

    @Before public void attachWindows() {
        home = Robolectric.buildActivity(Activity.class).setup().visible();
        shade = Robolectric.buildActivity(Activity.class).setup().visible();
        bar = new View(home.get());
        home.get().setContentView(bar);
        var panel = new FrameLayout(shade.get());
        behind = new View(shade.get());
        mirror = new View(shade.get());
        mirror.setVisibility(View.INVISIBLE);
        panel.addView(behind);
        panel.addView(mirror);
        shade.get().setContentView(panel);
    }

    @After public void detachWindows() {
        shade.close();
        home.close();
    }

    @Test public void onlyTheOutgoingBackdropCanConsumeOneDraw() {
        handoff.arm(behind, bar, mirror);
        assertFalse(handoff.consume(bar));
        assertFalse(handoff.consume(mirror));
        assertTrue(handoff.consume(behind));
        assertFalse(handoff.consume(behind));
        assertEquals(1f, behind.getAlpha(), 0f);
        assertEquals(View.INVISIBLE, mirror.getVisibility());
    }

    @Test public void reopeningOrLosingTheHomeWindowCancelsThePendingDraw() {
        handoff.arm(behind, bar, mirror);
        mirror.setVisibility(View.VISIBLE);
        assertFalse(handoff.consume(behind));
        mirror.setVisibility(View.INVISIBLE);
        assertFalse(handoff.consume(behind));
        handoff.arm(behind, bar, mirror);
        handoff.clear();
        assertFalse(handoff.consume(behind));
        handoff.arm(behind, bar, mirror);
        home.get().setContentView(new View(home.get()));
        assertFalse(handoff.consume(behind));
    }

    @Test public void preserveNativeDrawingWhileTheBarFadesOrTheMirrorIsInAnotherWindow() {
        bar.setAlpha(.5f);
        handoff.arm(behind, bar, mirror);
        bar.setAlpha(1f);
        assertFalse(handoff.consume(behind));
        handoff.arm(behind, bar, mirror);
        bar.setTransitionAlpha(.8f);
        assertFalse(handoff.consume(behind));
        bar.setTransitionAlpha(1f);
        View unrelated = new View(shade.get());
        unrelated.setVisibility(View.INVISIBLE);
        handoff.arm(behind, bar, unrelated);
        assertFalse(handoff.consume(behind));
    }
}
