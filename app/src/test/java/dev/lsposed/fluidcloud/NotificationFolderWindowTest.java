package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;
import org.junit.Test;

public class NotificationFolderWindowTest {
    private final NotificationFolderWindow w=new NotificationFolderWindow();

    @Test public void homeScrollsOutAndIsReachableFromLastPage() {
        w.bind(33,5,32);
        assertEquals(28,w.first());
        assertFalse(w.more(1));
        w.begin();
        w.point(-1);
        for (int i=27;i>=0;i--) {
            assertEquals(i,w.advance());
            assertEquals(i,w.page(0));
        }
        assertFalse(w.more(-1));
        assertEquals(-1,w.advance());
        assertEquals(-1,w.lift(true));
        assertEquals(0,w.first());
    }

    @Test public void releaseDoesNotDoubleStepAndCanReverse() {
        w.bind(12,5,0);
        w.begin();
        assertTrue(w.point(1));
        assertEquals(5,w.advance());
        assertFalse(w.point(1));
        assertEquals(-1,w.lift(true));
        assertEquals(6,w.advance());
        assertTrue(w.point(-1));
        assertEquals(1,w.advance());
        assertEquals(-1,w.lift(true));
        assertEquals(1,w.first());
    }

    @Test public void quickLiftOnPreviewCommitsOneNeighbourOnly() {
        w.bind(9,4,0);
        w.begin(); w.point(1);
        assertEquals(-1,w.lift(false));
        assertEquals(4,w.lift(true));
        assertEquals(-1,w.lift(true));
        w.begin(); w.point(-1);
        assertEquals(0,w.lift(true));
    }

    @Test public void cancelRestoresWindowThenRotationKeepsSelectedPageVisible() {
        w.bind(13,4,11);
        w.begin(); w.point(-1);
        w.advance(); w.advance(); w.advance();
        w.cancel();
        assertEquals(8,w.first());
        assertEquals(11,w.last());
        w.bind(13,10,11);
        assertTrue(w.first()<=11 && w.last()>=11);
        w.bind(13,13,11);
        assertEquals(0,w.first());
        assertFalse(w.more(-1));
        assertFalse(w.more(1));
    }

    @Test public void criticalDampingAtOneXAndRetargetPreservesVelocity() {
        var s=new NotificationFolderSpring(20,.12);
        s.aim(1);
        for (int i=0;i<10;i++) s.step(.01f);
        assertEquals(1-3*Math.exp(-2),s.value(),.00001);
        float p=s.value();
        s.aim(0);
        assertEquals(p,s.value(),0);
        s.step(.008f);
        assertTrue(s.value()>p);
        for (int i=0;i<80;i++) s.step(.01f);
        assertEquals(0,s.value(),0);
        assertFalse(s.moving());
    }
}
