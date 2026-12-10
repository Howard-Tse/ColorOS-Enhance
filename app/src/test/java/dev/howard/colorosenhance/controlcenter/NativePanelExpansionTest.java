package dev.howard.colorosenhance.controlcenter;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class NativePanelExpansionTest {
    @Test public void oldAndNewCallbacksUseTheFirstFloatAsExpansion() throws Exception {
        assertEquals(4, NativePanelExpansion.controls(Previous.class).getParameterCount());
        assertEquals(3, NativePanelExpansion.controls(Updated.class).getParameterCount());
        assertThrows(NoSuchMethodException.class, () -> NativePanelExpansion.controls(Unrelated.class));
    }

    @Test public void nativeShadeExpansionDistinguishesNotificationsFromQuickSettings() throws Exception {
        var shade = NativePanelExpansion.shade(ShadeManager.class, Panel.class);
        assertEquals(Panel.NOTIFICATION_PANEL, shade.notificationPanel());
        assertEquals(Panel.QS_PANEL, shade.quickSettingsPanel());
        var manager = new ShadeManager();
        shade.callback().invoke(manager, 1f, true, false, "onOpen", shade.notificationPanel());
        assertEquals(1f, manager.notificationExpansion, 0f);
        assertThrows(NoSuchMethodException.class, () -> NativePanelExpansion.shade(Updated.class, Panel.class));
    }

    public enum Panel { NOTIFICATION_PANEL, QS_PANEL }

    private static final class ShadeManager {
        float notificationExpansion;

        void onPanelExpansionChanged(float fraction, boolean expanded, boolean tracking, String source, Panel panel) {
            if (panel == Panel.NOTIFICATION_PANEL) notificationExpansion = fraction;
        }
    }

    private static final class Previous {
        void updateQSExpandFraction(float expansion, float translation, float velocity, boolean expanded) { }
    }

    private static final class Updated {
        void updateQSExpandFraction(float expansion, float translation, boolean expanded) { }
    }

    private static final class Unrelated {
        static void updateQSExpandFraction(float expansion, float translation, boolean expanded) { }
    }
}
