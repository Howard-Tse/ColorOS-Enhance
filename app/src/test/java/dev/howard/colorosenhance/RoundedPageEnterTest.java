package dev.howard.colorosenhance;

import android.app.Activity;
import android.app.Application;
import android.graphics.Outline;
import android.provider.Settings;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class RoundedPageEnterTest {
    @Test public void theEnteringWindowClipsTheWholePageUntilTheTransitionCompletes() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var activity = controller.get();
            activity.setContentView(new FrameLayout(activity));
            Settings.Global.putFloat(activity.getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, 1f);
            var decor = activity.getWindow().getDecorView();
            decor.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            decor.setClipToOutline(false);
            decor.layout(0, 0, 800, 1200);
            var entering = RoundedPageEnter.begin(activity);
            assertNotNull(entering);
            assertTrue(decor.getClipToOutline());
            var outline = new Outline();
            decor.getOutlineProvider().getOutline(decor, outline);
            assertTrue(outline.getRadius() > 0f);
            entering.finish();
            entering.finish();
            assertSame(ViewOutlineProvider.BACKGROUND, decor.getOutlineProvider());
            assertFalse(decor.getClipToOutline());
        }
    }

    @Test public void turningOffSystemTransitionsDoesNotRoundThePage() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var activity = controller.get();
            var decor = activity.getWindow().getDecorView();
            var outline = decor.getOutlineProvider();
            Settings.Global.putFloat(activity.getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, 0f);
            assertNull(RoundedPageEnter.begin(activity));
            assertSame(outline, decor.getOutlineProvider());
        }
    }
}
