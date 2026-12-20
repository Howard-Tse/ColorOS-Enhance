package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class MediaPanelInflationTest {
    @Test public void onlyUpgradeStockTransportActionsUsingMatchingOemClasses() {
        String lottie = "com.oplus.systemui.qs.media.OplusLottieButton";
        String play = "com.oplus.systemui.qs.media.OplusQsPlayPauseButton";
        assertTrue(MediaPanelInflation.action("oplus_media_panel_action_pre", lottie));
        assertTrue(MediaPanelInflation.action("oplus_media_panel_action_next", lottie));
        assertTrue(MediaPanelInflation.action("oplus_media_panel_action_play_or_pause", play));
        assertTrue(MediaPanelInflation.action("oplus_media_panel_action_play_or_pause", lottie));
        assertFalse(MediaPanelInflation.action("oplus_media_panel_action_next", play));
        assertFalse(MediaPanelInflation.action("oplus_media_output_switch_btn", lottie));
        assertFalse(MediaPanelInflation.action("oplus_media_panel_action_pre", "ImageButton"));
    }

    @Test public void replaceBeforeBindingPreservesLookupOrderIconAccessibilityAndBounds() {
        Context ctx = RuntimeEnvironment.getApplication();
        FrameLayout content = new FrameLayout(ctx);
        ImageButton old = new ImageButton(ctx);
        old.setId(View.generateViewId());
        old.setVisibility(View.INVISIBLE);
        old.setImageDrawable(new ColorDrawable(0xffabcdef));
        old.setContentDescription("Previous");
        content.addView(new ImageButton(ctx));
        content.addView(old, 24, 24);
        content.addView(new View(ctx));
        var original = old.getLayoutParams();
        FrameLayout nativeAction = new FrameLayout(ctx);
        ImageView icon = new ImageView(ctx);
        nativeAction.addView(icon);
        MediaPanelInflation.replace(content, old, nativeAction, icon);
        assertSame(nativeAction, content.requireViewById(old.getId()));
        assertSame(nativeAction, content.getChildAt(1));
        assertSame(original, nativeAction.getLayoutParams());
        assertSame(old.getDrawable(), icon.getDrawable());
        assertEquals("Previous", nativeAction.getContentDescription());
        assertEquals(View.INVISIBLE, nativeAction.getVisibility());
        assertNull(old.getParent());
        assertEquals(3, content.getChildCount());
    }
}
