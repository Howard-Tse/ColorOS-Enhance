package dev.howard.colorosenhance.navigation;

import org.junit.Test;

import static dev.howard.colorosenhance.navigation.NavigationHandleVisibility.hideAtRest;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NavigationHandleVisibilityTest {
    @Test
    public void desktopRemainsHiddenAsOverviewStartsWithoutLauncherHint() {
        assertTrue(hideAtRest(true, false, false, true, false, false));
        assertTrue(hideAtRest(true, false, false, true, true, true));
        assertTrue(hideAtRest(true, false, true, true, true, true));
        assertTrue(hideAtRest(true, false, true, true, false, true));
        assertFalse(hideAtRest(true, false, true, false, false, true));
    }

    @Test
    public void visibleAppHandleSurvivesDeepDragIntoOverviewPreview() {
        assertFalse(hideAtRest(false, false, false, true, true, false));
        assertFalse(hideAtRest(true, false, false, true, true, false));
        assertFalse(hideAtRest(true, false, true, true, true, false));
        assertFalse(hideAtRest(false, false, false, true, false, false));
    }

    @Test
    public void desktopReturnStaysHiddenAcrossDetachAndLateHomeFocus() {
        assertFalse(hideAtRest(false, false, false, true, true, false));
        assertFalse(hideAtRest(true, false, false, true, true, false));
        assertTrue(hideAtRest(false, true, false, true, true, false));
        assertTrue(hideAtRest(false, true, false, true, false, true));
        assertTrue(hideAtRest(false, true, true, true, false, true));
        assertTrue(hideAtRest(true, false, false, true, false, true));
    }

    @Test
    public void cancellationAndAppSwitchUseTheAppVisibilityAgain() {
        assertTrue(hideAtRest(false, true, false, true, true, false));
        assertFalse(hideAtRest(false, false, false, true, false, true));
        assertFalse(hideAtRest(false, false, false, true, true, true));
    }
}
