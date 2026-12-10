package dev.howard.colorosenhance.navigation;

import static dev.howard.colorosenhance.navigation.NativeNavigationOcrHold.DURATION;
import static dev.howard.colorosenhance.navigation.NativeNavigationOcrHold.ENABLED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.SettingsPresentation;
import java.util.Map;
import org.junit.Test;

public class NativeNavigationOcrHoldTest {
    @Test public void storedDurationIsIgnoredUntilEnabled() {
        assertEquals(0, NativeNavigationOcrHold.duration(Map.of()));
        assertEquals(0, NativeNavigationOcrHold.duration(Map.of(ENABLED, false, DURATION, 1200)));
        assertEquals(1200, NativeNavigationOcrHold.duration(Map.of(ENABLED, true, DURATION, 1200)));
    }

    @Test public void durationHandlesOlderAndInvalidBackups() {
        assertEquals(800, NativeNavigationOcrHold.duration(Map.of(ENABLED, true)));
        for (Object invalid : new Object[]{"950", 350, 401, 2050}) {
            assertEquals(800, NativeNavigationOcrHold.duration(Map.of(ENABLED, true, DURATION, invalid)));
        }
        assertEquals(400, NativeNavigationOcrHold.duration(Map.of(ENABLED, true, DURATION, 400)));
        assertEquals(2000, NativeNavigationOcrHold.duration(Map.of(ENABLED, true, DURATION, 2000)));
    }

    @Test public void durationIsEditableWithoutEnablingAppTransitions() {
        String group = NavigationFollowModule.GROUP;
        var item = SettingsCatalog.GROUPS.stream()
                .filter(entry -> group.equals(entry.key()))
                .flatMap(entry -> entry.items().stream())
                .filter(entry -> DURATION.equals(entry.key()))
                .findFirst().orElseThrow();
        assertEquals(SettingsPresentation.NAVIGATION_APPEARANCE_TAB, SettingsPresentation.itemTab(group, item));
        assertFalse(item.visible(Map.of()));
        var enabled = Map.of(ENABLED, true, "enabled", false);
        assertTrue(item.visible(enabled));
        assertTrue(SettingsCatalog.controlEnabled(group, item.key(), enabled));
    }
}
