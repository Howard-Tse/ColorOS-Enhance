package dev.howard.colorosenhance.navigation;

import dev.howard.aodenhance.AodUiState;
import org.junit.Test;

import static dev.howard.colorosenhance.navigation.NavigationHandleVisibility.hideAtRest;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class NavigationHandleVisibilityTest {
    @Test public void switchPreviewFollowsEitherHorizontalDirectionAndDisappearsOnReversal() {
        float halfDrag = NavigationQuickSwitchPreview.previewAlpha(60f, 0f, 2f, 0f);
        assertTrue(halfDrag > 0f && halfDrag < 1f);
        assertEquals(halfDrag, NavigationQuickSwitchPreview.previewAlpha(-60f, 0f, 2f, 0f), 0f);
        assertEquals(1f, NavigationQuickSwitchPreview.previewAlpha(120f, 0f, 2f, 0f), 0f);
        assertEquals(0f, NavigationQuickSwitchPreview.previewAlpha(10f, 0f, 2f, 0f), 0f);
        assertEquals(0f, NavigationQuickSwitchPreview.previewAlpha(40f, -80f, 2f, 0f), 0f);
    }

    @Test public void continuingSwitchKeepsThePreviousOpacityAcrossDownAndEitherDirection() {
        float first = NavigationQuickSwitchPreview.previewAlpha(120f, 0f, 2f, 0f);
        assertEquals(1f, NavigationQuickSwitchPreview.previewAlpha(0f, 0f, 2f, first), 0f);
        assertEquals(1f, NavigationQuickSwitchPreview.previewAlpha(14f, 3f, 2f, first), 0f);
        assertEquals(1f, NavigationQuickSwitchPreview.previewAlpha(-14f, 3f, 2f, first), 0f);
        assertEquals(1f, NavigationQuickSwitchPreview.previewAlpha(0f, -5f, 2f, first), 0f);
        assertEquals(0f, NavigationQuickSwitchPreview.previewAlpha(4f, -80f, 2f, first), 0f);
    }

    @Test public void launcherAnimationLeashesResolveTheUnderlyingLayerAcrossParcelWrappers() {
        String task = "Task=18018#134";
        String outer = "Surface(name=" + task + ")/@0x1820862_transition-leash";
        String nested = "Surface(name=" + outer + ")/@0x383b5a_animation-leash";
        assertEquals(task, NavigationCardCrop.wrappedLayerName(outer));
        assertEquals(outer, NavigationCardCrop.wrappedLayerName(nested));
        assertNull(NavigationCardCrop.wrappedLayerName("Task=18018#134"));
    }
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
    public void overviewHideDoesNotRequireDesktopFocusAfterRestore() {
        assertTrue(hideAtRest(false, false, true, true, false, false));
        assertFalse(hideAtRest(false, false, true, false, false, false));
        assertFalse(hideAtRest(false, false, true, true, true, false));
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

    @Test
    public void unlockingToHiddenDesktopDoesNotShowTheBarBeforeFocusSettles() {
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(true, true, false, false, true, 0f), 0f);
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(false, false, true, true, false, 0f), 0f);
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(false, false, false, false, true, 0f), 0f);
        assertEquals(1f, NavigationHandleVisibility.restingAlpha(false, false, false, false, false, 0f), 0f);
    }

    @Test
    public void desktopSleepHidesTheHandleUntilTheLockscreenCanBeSeen() {
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(false, true, false, false, true, 0f), 0f);
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(true, true, false, false, false, 0f), 0f);
        assertEquals(1f, NavigationHandleVisibility.restingAlpha(true, false, false, false, false, 0f), 0f);
    }

    @Test
    public void directUnlockFromPanoramicAodDoesNotRevealTheLockscreenHandle() {
        var aod = new AodUiState();
        aod.update("PANORAMIC_AOD");
        // The display-on callback can arrive while keyguard still reports showing.
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(true, aod.hideElements(), false, false, true, 0f), 0f);
        aod.update("UNLOCK");
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(true, aod.hideElements(), false, false, true, 0f), 0f);
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(false, aod.hideElements(), true, false, true, 0f), 0f);
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(false, aod.hideElements(), false, false, true, 0f), 0f);
        assertEquals(1f, NavigationHandleVisibility.restingAlpha(false, aod.hideElements(), false, false, false, 0f), 0f);
    }

    @Test
    public void wakingPanoramicAodToTheVisibleLockscreenRestoresTheHandle() {
        var aod = new AodUiState();
        aod.update("PANORAMIC_AOD");
        assertTrue(aod.hideElements());
        aod.update("KEYGUARD");
        assertFalse(aod.hideElements());
        assertEquals(1f, NavigationHandleVisibility.restingAlpha(true, aod.hideElements(), false, false, true, 0f), 0f);
    }

    @Test
    public void aMissedWakeCallbackCannotHideAnUnlockedAppOrPanel() {
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(false, true, true, false, true, 0f), 0f);
        assertEquals(0f, NavigationHandleVisibility.restingAlpha(false, true, false, false, true, 0f), 0f);
        assertEquals(.6f, NavigationHandleVisibility.restingAlpha(false, true, false, false, true, .6f), 0f);
        assertEquals(1f, NavigationHandleVisibility.restingAlpha(false, true, false, false, false, 0f), 0f);
    }

    @Test
    public void panelsFadeFromTheHiddenDesktopAndReverseWithTheSameProgress() {
        float partly = NavigationHandleVisibility.panelAlpha(.24f, .12f, false, false);
        assertTrue(partly > 0f && partly < 1f);
        assertEquals(partly, NavigationHandleVisibility.panelAlpha(.12f, .24f, false, false), 0f);
        assertEquals(1f, NavigationHandleVisibility.panelAlpha(1f, .4f, false, false), 0f);
        assertEquals(0f, NavigationHandleVisibility.panelAlpha(0f, 0f, true, true), 0f);
        assertEquals(1f, NavigationHandleVisibility.panelAlpha(0f, Float.NaN, false, true), 0f);
        assertTrue(NavigationHandleVisibility.panelAlpha(.48f, 0f, false, false) < 1f);
    }

    @Test
    public void panelsStillAnimateWhenOnlyAnEndpointArrives() {
        long show = NavigationHandleVisibility.panelFadeDuration(0f, 1f);
        assertTrue(show >= 100);
        assertEquals(show, NavigationHandleVisibility.panelFadeDuration(1f, 0f));
        assertTrue(NavigationHandleVisibility.panelFadeDuration(.3f, .1f) < show);
    }

    @Test
    public void applicationHandleFadesInBeforeTheMiddleOfTheLaunch() {
        assertEquals(0f, NativeNavigationLaunch.movingAlpha(0f, 0f), 0f);
        assertTrue(NativeNavigationLaunch.movingAlpha(.1f, 0f) > 0f);
        float midway = NativeNavigationLaunch.movingAlpha(.25f, 0f);
        assertTrue(midway > 0f && midway < 1f);
        assertTrue(NativeNavigationLaunch.movingAlpha(.5f, 0f) > midway);
        assertEquals(1f, NativeNavigationLaunch.movingAlpha(.7f, 0f), 0f);
    }

    @Test
    public void aMergedLaunchKeepsTheHandleAtItsCurrentOpacity() {
        float current = NativeNavigationLaunch.movingAlpha(.44f, 0f);
        assertEquals(current, NativeNavigationLaunch.movingAlpha(0f, current), 0f);
        assertEquals(current, NativeNavigationLaunch.movingAlpha(.04f, current), 0f);
        assertTrue(NativeNavigationLaunch.movingAlpha(.2f, current) > current);
        assertEquals(1f, NativeNavigationLaunch.movingAlpha(1f, current), 0f);
    }

    @Test
    public void appExitContinuesFromTheCurrentOpacityAndFadesNearTheEnd() {
        assertEquals(.7f, NativeNavigationLaunch.closingAlpha(0f, .7f), 0f);
        assertEquals(.7f, NativeNavigationLaunch.closingAlpha(.5f, .7f), 0f);
        float closing = NativeNavigationLaunch.closingAlpha(.76f, .7f);
        assertTrue(closing > 0f && closing < .7f);
        assertEquals(closing, NativeNavigationLaunch.movingAlpha(0f, closing), 0f);
        assertEquals(0f, NativeNavigationLaunch.closingAlpha(1f, .7f), 0f);
    }

    @Test
    public void applicationCloseReversesTheOpeningFade() {
        for (float progress : new float[]{0f, .25f, .55f, .75f, .92f, 1f}) {
            assertEquals(NativeNavigationLaunch.movingAlpha(1f - progress, 0f),
                    NativeNavigationLaunch.closingAlpha(progress, 1f), 0f);
        }
    }

    @Test
    public void recentsFadeFollowsVisibleCardWidthInBothDirections() {
        var motion = NavigationTransitionMotion.DEFAULT;
        var entering = motion.curve(NavigationTransitionMotion.Kind.ENTER_RECENTS, .72f);
        assertEquals(0f, entering.alpha(.72f), 0f);
        assertEquals(1f, entering.alpha(.846f), .00001f);
        assertEquals(.5f, entering.alpha(.783f), .00001f);
        var undershoot = new NavigationTransitionMotion.Frame(.62f, .45f);
        assertEquals(.45f, undershoot.continueIntoOverview(entering, .62f), 0f);
        assertEquals(.225f, undershoot.continueIntoOverview(entering, .67f), .00001f);
        assertEquals(0f, undershoot.continueIntoOverview(entering, .72f), 0f);
        assertEquals(0f, undershoot.continueIntoOverview(entering, .74f), 0f);
        var opening = motion.curve(NavigationTransitionMotion.Kind.OPEN_RECENTS, .72f);
        assertEquals(0f, opening.alpha(.748f), .00001f);
        assertEquals(1f, opening.alpha(.902f), .00001f);
    }

    @Test
    public void quickSwitchFromHomeCanBeginBeforeLauncherRegainsWindowFocus() {
        assertFalse(NavigationQuickSwitchPreview.isHomeGestureSource(false, false, true, true));
        assertFalse(NavigationQuickSwitchPreview.isHomeGestureSource(true, true, false, false));
        assertTrue(NavigationQuickSwitchPreview.isHomeGestureSource(false, true, false, true));
        assertTrue(NavigationQuickSwitchPreview.isHomeGestureSource(true, false, false, true));
        assertTrue(NavigationQuickSwitchPreview.isHomeGestureSource(true, false, true, false));
    }

    @Test
    public void aNewQuickSwitchLeashDoesNotInheritThePreviousCloseFrame() {
        var closing = NavigationTransitionMotion.Kind.CLOSE_HOME;
        var quickSwitch = NavigationTransitionMotion.Kind.QUICK_SWITCH;
        var opening = NavigationTransitionMotion.Kind.OPEN_HOME;
        var almostHidden = new NavigationTransitionMotion.Frame(.38f, .01f);
        assertFalse(NavigationCardCrop.retainsMotion(quickSwitch, closing, almostHidden, 80));
        assertTrue(NavigationCardCrop.retainsMotion(opening, closing, almostHidden, 80));
        assertFalse(NavigationCardCrop.retainsMotion(opening, closing, almostHidden, 350));
    }

    @Test public void previousOpeningCannotResetTheNewCardToFullscreen() {
        var home = NavigationTransitionMotion.Kind.OPEN_HOME;
        var recents = NavigationTransitionMotion.Kind.OPEN_RECENTS;
        assertFalse(NavigationCardCrop.followsReplacementCrop(home, false, home, false));
        assertFalse(NavigationCardCrop.followsReplacementCrop(home, false, recents, false));
        assertFalse(NavigationCardCrop.followsReplacementCrop(recents, false, home, false));
    }

    @Test
    public void anOldClosingLeashCannotHideTheHandleOnTheNextOpening() {
        var opening = NavigationTransitionMotion.Kind.OPEN_HOME;
        var closing = NavigationTransitionMotion.Kind.CLOSE_HOME;
        var quickSwitch = NavigationTransitionMotion.Kind.QUICK_SWITCH;
        assertFalse(NavigationCardCrop.followsReplacementCrop(opening, false, closing, false));
        assertFalse(NavigationCardCrop.followsReplacementCrop(opening, false, quickSwitch, true));
        assertFalse(NavigationCardCrop.followsReplacementCrop(quickSwitch, false, closing, false));
        assertTrue(NavigationCardCrop.followsReplacementCrop(quickSwitch, true, opening, false));
        assertTrue(NavigationCardCrop.followsReplacementCrop(closing, false, opening, false));
    }

    @Test public void onlyGrowingPartialFramesConfirmThatTheCloseLeashWasReused() {
        var icon = new NavigationTransitionMotion.Frame(.154f, 0);
        assertFalse(NavigationCardCrop.reversedClose(icon, icon));
        assertFalse(NavigationCardCrop.reversedClose(icon, new NavigationTransitionMotion.Frame(.14f, 0)));
        assertFalse(NavigationCardCrop.reversedClose(icon, new NavigationTransitionMotion.Frame(.156f, 0)));
        assertFalse(NavigationCardCrop.reversedClose(icon, new NavigationTransitionMotion.Frame(1f, 1)));
        assertFalse(NavigationCardCrop.reversedClose(null, icon));
        assertTrue(NavigationCardCrop.reversedClose(icon, new NavigationTransitionMotion.Frame(.167f, 0)));
    }

    @Test
    public void widthCurvesResumeWithoutAnOpacityJumpAndExcludeParentScaleFromLocalLength() {
        var motion = NavigationTransitionMotion.DEFAULT;
        var opening = motion.curve(NavigationTransitionMotion.Kind.OPEN_HOME, 0f);
        var closing = motion.curve(NavigationTransitionMotion.Kind.CLOSE_HOME, 0f);
        assertEquals(0f, opening.alpha(.45f), 0f);
        assertEquals(1f, opening.alpha(.9f), 0f);
        assertEquals(0f, closing.alpha(.35f), 0f);
        var reversal = new NavigationTransitionMotion.Frame(.62f, opening.alpha(.62f));
        assertEquals(reversal.alpha(), reversal.continueWith(closing, .62f), 0f);
        assertTrue(reversal.continueWith(closing, .58f) < reversal.alpha());
        assertTrue(reversal.continueWith(closing, .64f) > reversal.alpha());
        assertEquals(0f, reversal.continueWith(closing, .35f), 0f);
        assertEquals(1f, reversal.continueWith(closing, 1f), 0f);
        assertEquals(.6f, NavigationTransitionMotion.visibleWidth(.8f, .75f), .00001f);
        assertEquals(.8f, NavigationTransitionMotion.localHandleScale(.8f, .75f), .00001f);
        assertEquals(1f, NavigationTransitionMotion.visibleWidth(1f, 1.2f), 0f);
        assertEquals(1f / 1.2f, NavigationTransitionMotion.localHandleScale(1f, 1.2f), 0f);
    }

    @Test
    public void movingHandleUsesTheCurrentCropBottomAndHorizontalCenter() {
        var inset = NavigationCardCrop.offset(100f, 140f, 860f, 1510f, 1080, 2400);
        assertEquals(-60f, inset.x(), 0f);
        assertEquals(-890f, inset.y(), 0f);
        var next = NavigationCardCrop.offset(0f, 0f, 1080f, 2080f, 1080, 2400);
        assertEquals(-320f, next.y(), 0f);
        assertEquals(new NavigationCardCrop.Offset(0f, 0f),
                NavigationCardCrop.offset(0f, 0f, -1f, -1f, 1080, 2400));
    }

    @Test
    public void predictiveBackSourceIsTheAppChangeMarkedByWindowManager() {
        assertTrue(NativeNavigationLaunch.isBackPreviewSource(6, 1 << 17));
        assertFalse(NativeNavigationLaunch.isBackPreviewSource(6, 0));
        assertFalse(NativeNavigationLaunch.isBackPreviewSource(1, 1 << 17));
    }

    @Test
    public void anInterruptedExitCanReopenThroughAMoveToTop() {
        assertTrue(NativeNavigationLaunch.isAppResuming(6, 1 << 20));
        assertFalse(NativeNavigationLaunch.isAppResuming(6, 0));
        assertFalse(NativeNavigationLaunch.isAppResuming(6, 1 << 17));
    }
}
