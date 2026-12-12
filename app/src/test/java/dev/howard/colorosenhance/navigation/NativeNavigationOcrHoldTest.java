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
    @Test public void onlyExplicitLocalConsentInIndependentModeEnablesGoogle() {
        var action = NavigationLongPress.ACTION;
        var screen = NavigationLongPress.GOOGLE_SCREEN;
        assertFalse(NavigationLongPress.googleAuthorized(Map.of(action, 3)));
        assertFalse(NavigationLongPress.googleAuthorized(Map.of(action, 3, screen, "true")));
        for (int other : new int[]{0, 1, 2, 4})
            assertFalse(NavigationLongPress.googleAuthorized(Map.of(action, other, screen, true)));
        assertTrue(NavigationLongPress.googleAuthorized(Map.of(action, 3, screen, true)));
    }
    @Test public void actionWorksIndependentlyOfBothTimerAndAppTransitions() {
        String group = NavigationFollowModule.GROUP;
        var item = SettingsCatalog.GROUPS.stream().filter(entry -> group.equals(entry.key()))
                .flatMap(entry -> entry.items().stream())
                .filter(entry -> NavigationLongPress.ACTION.equals(entry.key())).findFirst().orElseThrow();
        assertEquals(SettingsPresentation.NAVIGATION_APPEARANCE_TAB, SettingsPresentation.itemTab(group, item));
        assertEquals(NavigationLongPress.LABELS, item.options());
        assertEquals(NavigationLongPress.STOCK, item.selectedOption(Map.of()));
        assertTrue(item.visible(Map.of()));
        assertTrue(SettingsCatalog.controlEnabled(group, item.key(), Map.of("enabled", false)));
        assertEquals("Google 即圈即搜（独立）", item.options().get(NavigationLongPress.GOOGLE_SEARCH));
        for (Object value : new Object[]{0, 1, 2, 3, -1, 4, "1", true}) {
            var prefs = Map.of(item.key(), value);
            assertEquals(item.selectedOption(prefs), NavigationLongPress.action(prefs));
            assertEquals(0, NativeNavigationOcrHold.duration(prefs));
        }
        var both = Map.of(item.key(), NavigationLongPress.ASSIST, ENABLED, true, DURATION, 600);
        assertEquals(NavigationLongPress.ASSIST, NavigationLongPress.action(both));
        assertEquals(600, NativeNavigationOcrHold.duration(both));
    }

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
