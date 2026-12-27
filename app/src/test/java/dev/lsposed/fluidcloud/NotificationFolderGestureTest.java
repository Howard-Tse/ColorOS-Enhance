package dev.lsposed.fluidcloud;

import static dev.lsposed.fluidcloud.NotificationFolderGesture.Result.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class NotificationFolderGestureTest {
    private final NotificationFolderGesture gesture = new NotificationFolderGesture(6,46);

    @Test public void middleStripOnLastPageCanReachTopAndReverseWithoutLifting() {
        gesture.start(1,4,390,true,13,68);
        gesture.fitStrip(68,14,780);
        assertEquals(PREVIEW,gesture.update(1,6,346,13,false));
        assertEquals(12,gesture.slot());
        assertEquals(PREVIEW,gesture.update(1,6,68,13,false));
        assertEquals(0,gesture.slot());
        assertEquals(-1,gesture.scrollDirection(68,13));
        assertEquals(PREVIEW,gesture.update(1,500,2,13,false));
        assertEquals(-1,gesture.scrollDirection(2,13));
        assertEquals(PREVIEW,gesture.update(1,220,390,13,false));
        assertEquals(13,gesture.slot());
        assertEquals(SELECT,gesture.update(1,220,720,13,true));
        assertEquals(1,gesture.scrollDirection(720,13));
    }

    @Test public void middleStripOnFirstPageCanReachBottomBeforeScreenEnds() {
        gesture.start(1,6,390,true,0,68);
        gesture.fitStrip(68,14,780);
        gesture.update(1,6,712,13,false);
        assertEquals(13,gesture.slot());
        assertEquals(1,gesture.scrollDirection(712,13));
        gesture.update(1,6,390,13,false);
        assertEquals(0,gesture.slot());
        assertEquals(0,gesture.scrollDirection(390,13));
    }

    @Test public void tapOpensOnlyThenTapSelects() {
        gesture.start(0,8,400,true,0,210);
        assertEquals(WAIT,gesture.update(0,10,403,4,false));
        assertEquals(OPEN,gesture.update(0,10,403,4,true));
        gesture.clear();
        gesture.start(3,22,325,false,2,210);
        assertEquals(SELECT,gesture.update(3,22,325,4,true));
        assertEquals(2,gesture.slot());
    }
    @Test public void oneStreamSelectsRelativeToActivePage() {
        gesture.start(0,7,400,true,1,210);
        assertEquals(PREVIEW,gesture.update(0,8,415,4,false));
        assertEquals(1,gesture.slot());
        assertEquals(PREVIEW,gesture.update(0,8,454,4,false));
        assertEquals(2,gesture.slot());
        assertEquals(SELECT,gesture.update(0,14,493,4,true));
        assertEquals(3,gesture.slot());
    }
    @Test public void holdPreviewsCurrentAndReleaseInPlaceKeepsIt() {
        gesture.start(2,6,414,true,4,90);
        assertEquals(PREVIEW,gesture.hold());
        assertEquals(SELECT,gesture.update(2,6,414,6,true));
        assertEquals(4,gesture.slot());
        gesture.clear();
        assertEquals(CANCEL,gesture.hold());
        assertFalse(gesture.active());
    }
    @Test public void returnToStartHeightDoesNotLoseAnEstablishedDrag() {
        gesture.start(2,8,400,true,1,100);
        assertEquals(PREVIEW,gesture.update(2,8,510,6,false));
        assertEquals(PREVIEW,gesture.update(2,10,356,6,false));
        assertEquals(0,gesture.slot());
        assertEquals(PREVIEW,gesture.update(2,390,400,6,false));
        assertEquals(1,gesture.slot());
        assertEquals(SELECT,gesture.update(2,390,366,6,true));
        assertEquals(0,gesture.slot());
        gesture.clear();
        assertEquals(CANCEL,gesture.update(2,8,356,6,true));
    }
    @Test public void heldPointerCanLeaveBothEndsAndStillSelectOnRelease() {
        gesture.start(2,6,400,true,1,100);
        assertEquals(PREVIEW,gesture.hold());
        assertEquals(PREVIEW,gesture.update(2,800,400,6,false));
        assertEquals(1,gesture.slot());
        assertEquals(PREVIEW,gesture.update(2,800,-5,6,false));
        assertEquals(0,gesture.slot());
        assertEquals(PREVIEW,gesture.update(2,250,1600,6,false));
        assertEquals(6,gesture.slot());
        assertEquals(SELECT,gesture.update(2,450,443,6,true));
        assertEquals(2,gesture.slot());
    }
    @Test public void horizontalAndForeignPointersYield() {
        gesture.start(0,4,350,true,0,100);
        assertEquals(CANCEL,gesture.update(0,21,353,3,false));
        assertEquals(CANCEL,gesture.update(4,5,343,3,true));
    }
    @Test public void stationaryFingerNearBoundaryKeepsHighlight() {
        gesture.start(0,8,400,true,0,330);
        gesture.update(0,8,424,4,false);
        assertEquals(0,gesture.slot());
        gesture.update(0,8,430,4,false);
        assertEquals(1,gesture.slot());
        gesture.update(0,8,422,4,false);
        assertEquals(1,gesture.slot());
        gesture.update(0,8,418,4,false);
        assertEquals(0,gesture.slot());
    }
    @Test public void fastVerticalTravelCanCrossSeveralRowsAndDriftOutside() {
        gesture.start(0,7,400,true,1,210);
        assertEquals(PREVIEW,gesture.update(0,89,560,6,false));
        assertEquals(4,gesture.slot());
        assertEquals(SELECT,gesture.update(0,13,350,6,true));
        assertEquals(0,gesture.slot());
    }
    @Test public void bothEdgesScrollEvenBeyondLastVisibleRow() {
        gesture.start(1,15,120,false,0,100);
        gesture.update(1,15,296,3,false);
        assertEquals(3,gesture.slot());
        assertEquals(1,gesture.scrollDirection(296,3));
        gesture.update(1,15,153,3,false);
        assertEquals(1,gesture.slot());
        assertEquals(0,gesture.scrollDirection(153,3));
        gesture.update(1,15,75,3,false);
        assertEquals(0,gesture.slot());
        assertEquals(-1,gesture.scrollDirection(75,3));
        assertEquals(PREVIEW,gesture.update(1,700,-200,3,false));
        assertEquals(-1,gesture.scrollDirection(-200,3));
        assertEquals(SELECT,gesture.update(1,700,500,3,true));
        assertEquals(1,gesture.scrollDirection(500,3));
    }
}
