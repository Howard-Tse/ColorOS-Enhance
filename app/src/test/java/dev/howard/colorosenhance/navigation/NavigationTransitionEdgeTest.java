package dev.howard.colorosenhance.navigation;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.Surface;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class NavigationTransitionEdgeTest {
    @Test public void projectedHandleUsesTheRotatingCardsCenterAndLocalWindowInset() {
        var landscape = new Rect(40, 80, 2440, 1160);
        assertEquals(new Rect(1060, 1104, 1420, 1152),
                NavigationTransitionEdge.BOTTOM.centeredHandle(landscape, 360, 48, 8));
        var portrait = new Rect(40, 80, 1120, 2480);
        assertEquals(new Rect(48, 1100, 96, 1460),
                NavigationTransitionEdge.LEFT.centeredHandle(portrait, 360, 48, 8));
        assertEquals(new Rect(1064, 1100, 1112, 1460),
                NavigationTransitionEdge.RIGHT.centeredHandle(portrait, 360, 48, 8));
        assertNull(NavigationTransitionEdge.BOTTOM.centeredHandle(landscape, 2401, 48, 8));
    }

    @Test public void stationaryQuickSwitchOnlyUsesTheGestureDisplayRotation() {
        assertTrue(NavigationQuickSwitchHandle.keepBottom(Surface.ROTATION_0, Surface.ROTATION_0));
        assertFalse(NavigationQuickSwitchHandle.keepBottom(Surface.ROTATION_0, Surface.ROTATION_90));
        assertFalse(NavigationQuickSwitchHandle.keepBottom(-1, -1));
    }

    @Test public void aHorizontalDragCanStartBeforeTheTargetAppIsKnown() {
        assertTrue(NavigationQuickSwitchPreview.isHorizontalDrag(60f, 8f, 3f));
        assertTrue(NavigationQuickSwitchPreview.isHorizontalDrag(-60f, -8f, 3f));
        assertFalse(NavigationQuickSwitchPreview.isHorizontalDrag(25f, 4f, 3f));
        assertFalse(NavigationQuickSwitchPreview.isHorizontalDrag(40f, 55f, 3f));
    }

    @Test public void aStationaryHandleIsOnlyRequestedForASwipeFromHome() {
        assertTrue(NavigationQuickSwitchPreview.shouldRequestBottomPanel(true, false, 60f, 8f, 3f));
        assertFalse(NavigationQuickSwitchPreview.shouldRequestBottomPanel(true, true, 60f, 8f, 3f));
        assertFalse(NavigationQuickSwitchPreview.shouldRequestBottomPanel(true, false, -60f, 8f, 3f));
        assertFalse(NavigationQuickSwitchPreview.shouldRequestBottomPanel(true, false, 60f, 90f, 3f));
        assertFalse(NavigationQuickSwitchPreview.shouldRequestBottomPanel(false, false, 60f, 8f, 3f));
        assertFalse(NavigationQuickSwitchPreview.shouldRequestBottomPanel(false, false, -60f, 8f, 3f));
    }

    @Test public void rotatedArrivalRejectsBoundsFromThePreviousDisplayPose() {
        assertTrue(NavigationQuickSwitchHandle.onLogicalBottom(2400, 1080, 900, 1020, 600, 52, 3f));
        assertFalse(NavigationQuickSwitchHandle.onLogicalBottom(2400, 1080, 280, 1020, 600, 52, 3f));
        assertFalse(NavigationQuickSwitchHandle.onLogicalBottom(2400, 1080, 900, 620, 600, 52, 3f));
    }

    @Test public void crossOrientationSwitchesExcludeOnlyKnownMismatches() {
        int portrait = NavigationTransitionEdge.orientation(1080, 2400);
        int landscape = NavigationTransitionEdge.orientation(2400, 1080);
        assertEquals(Configuration.ORIENTATION_PORTRAIT, portrait);
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, landscape);
        assertTrue(NavigationTransitionEdge.differentOrientations(portrait, landscape));
        assertTrue(NavigationTransitionEdge.differentOrientations(landscape, portrait));
        assertFalse(NavigationTransitionEdge.differentOrientations(landscape, landscape));
        assertFalse(NavigationTransitionEdge.differentOrientations(portrait, NavigationTransitionEdge.orientation(0, 0)));
        assertFalse(NavigationTransitionEdge.differentOrientations(landscape, NavigationTransitionEdge.orientation(720, 720)));
    }

    @Test public void landscapeSizedLeashKeepsItsLocalBottomDuringTheFlip() {
        Rect landscape = new Rect(0, 0, 2400, 1080);
        for (int rotation : new int[]{Surface.ROTATION_90, Surface.ROTATION_270}) {
            var edge = NavigationTransitionEdge.forTask(landscape, true, Surface.ROTATION_0, rotation);
            assertEquals(NavigationTransitionEdge.BOTTOM, edge);
            assertEquals(new Rect(1020, 1032, 1380, 1080), edge.place(landscape, 360, 48, 0));
            assertEquals(new NavigationCardCrop.Offset(0, -140),
                    NavigationCardCrop.edgeOffset(edge, 200, 40, 2200, 940, 2400, 1080, 1));
        }
    }

    @Test public void fixedRotationInAPortraitLeashUsesTheCorrespondingSide() {
        Rect portrait = new Rect(0, 0, 1080, 2400);
        var left = NavigationTransitionEdge.forTask(portrait, true, Surface.ROTATION_0, Surface.ROTATION_90);
        var right = NavigationTransitionEdge.forTask(portrait, true, Surface.ROTATION_0, Surface.ROTATION_270);
        assertEquals(NavigationTransitionEdge.LEFT, left);
        assertEquals(NavigationTransitionEdge.RIGHT, right);
        assertEquals(new Rect(0, 1020, 48, 1380), left.place(portrait, 360, 48, 0));
        assertEquals(new Rect(1032, 1020, 1080, 1380), right.place(portrait, 360, 48, 0));
        assertEquals(new NavigationCardCrop.Offset(24, 60),
                NavigationCardCrop.edgeOffset(left, 24, 160, 940, 2120, 1080, 2400, .9f));
        assertEquals(new NavigationCardCrop.Offset(-140, 60),
                NavigationCardCrop.edgeOffset(right, 24, 160, 940, 2120, 1080, 2400, .9f));
    }

    @Test public void unknownRotationAndPortraitContentKeepTheOriginalBottomEdge() {
        Rect portrait = new Rect(0, 0, 1080, 2400);
        assertEquals(NavigationTransitionEdge.BOTTOM,
                NavigationTransitionEdge.forTask(portrait, false, Surface.ROTATION_0, Surface.ROTATION_90));
        assertEquals(NavigationTransitionEdge.BOTTOM,
                NavigationTransitionEdge.forTask(portrait, true, Surface.ROTATION_0, -1));
        assertFalse(NavigationTransitionEdge.quarterTurn(Surface.ROTATION_0, Surface.ROTATION_180));
    }
}
