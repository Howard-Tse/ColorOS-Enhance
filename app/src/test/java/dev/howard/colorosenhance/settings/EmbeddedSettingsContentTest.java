package dev.howard.colorosenhance.settings;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.compose.runtime.snapshots.Snapshot;
import dev.howard.colorosenhance.ComposeTeardownRule;
import dev.howard.colorosenhance.SettingsPresentation;
import java.time.Duration;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class EmbeddedSettingsContentTest {
    @Rule public final ComposeTeardownRule composeTeardown = new ComposeTeardownRule();

    @Test public void miuixPinEditorInheritsSecureWindowAndReleasesItOnDismissal() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
            var activity = controller.get();
            var parent = new FrameLayout(activity);
            var nativeList = new FrameLayout(activity);
            parent.addView(nativeList, new FrameLayout.LayoutParams(-1, -1));
            activity.setContentView(parent);
            var page = EmbeddedSettingsContent.mount(nativeList, "sim", tab -> {});
            assertNotNull(page);
            int secure = WindowManager.LayoutParams.FLAG_SECURE;
            try {
                page.render(SettingsPresentation.MIUIX, 0, List.of());
                layoutFrames(activity.getWindow().getDecorView());
                page.editSimPin(0, "修改 PIN", (pin, confirmation) -> fail("Nothing was submitted"));
                layoutFrames(activity.getWindow().getDecorView());
                var dialog = ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                assertTrue(dialog.isShowing());
                assertNotEquals(0, dialog.getWindow().getAttributes().flags & secure);
                assertNotEquals(0, activity.getWindow().getAttributes().flags & secure);
                page.clearDialog();
                layoutFrames(activity.getWindow().getDecorView());
                assertFalse(dialog.isShowing());
                assertEquals(0, activity.getWindow().getAttributes().flags & secure);
            } finally {
                page.close();
            }
        }
    }

    private static void layoutFrames(View root) {
        var main = Shadows.shadowOf(Looper.getMainLooper());
        for (int frame = 0; frame < 8; frame++) {
            Snapshot.Companion.sendApplyNotifications();
            main.idleFor(Duration.ofMillis(16));
            root.measure(View.MeasureSpec.makeMeasureSpec(432, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 432, 768);
        }
    }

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
