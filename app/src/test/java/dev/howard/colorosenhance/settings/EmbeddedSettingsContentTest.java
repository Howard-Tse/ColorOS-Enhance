package dev.howard.colorosenhance.settings;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class EmbeddedSettingsContentTest {
    @Test public void unsupportedParentKeepsTheNativeSettingsList() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var activity = controller.get();
            var parent = new LinearLayout(activity);
            var nativeList = new FrameLayout(activity);
            parent.addView(nativeList);
            activity.setContentView(parent);
            assertNull(EmbeddedSettingsContent.mount(nativeList, "cloud_media", tab -> {}));
            assertEquals(View.VISIBLE, nativeList.getVisibility());
        }
    }

    @Test public void styledPageKeepsTheHostListAndRestoresItOnDetach() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            var activity = controller.get();
            var parent = new FrameLayout(activity);
            var nativeList = new FrameLayout(activity);
            parent.addView(nativeList, new FrameLayout.LayoutParams(-1, -1));
            activity.setContentView(parent);
            var page = EmbeddedSettingsContent.mount(nativeList, "cloud_media", tab -> {});
            assertNotNull(page);
            var menu = new android.widget.Toolbar(activity).getMenu();
            menu.add(0, 123, 0, "Existing action");
            try {
                page.render("material", 2, List.of());
                assertEquals(View.INVISIBLE, nativeList.getVisibility());
                assertSame(parent, page.getView().getParent());
                assertSame(parent, nativeList.getParent());
                page.renderRestartMenu("cloud_media", menu, action -> {}, true);
                assertEquals(2, menu.size());
                var composeItem = menu.getItem(1);
                assertTrue(composeItem.getActionView() instanceof androidx.compose.ui.platform.ComposeView);
                page.renderRestartMenu("cloud_media", menu, action -> {}, false);
                assertSame(composeItem, menu.getItem(1));
            } finally {
                page.close();
            }
            assertEquals(1, menu.size());
            assertNotNull(menu.findItem(123));
            assertEquals(View.VISIBLE, nativeList.getVisibility());
            assertNull(page.getView().getParent());
        }
    }
}
