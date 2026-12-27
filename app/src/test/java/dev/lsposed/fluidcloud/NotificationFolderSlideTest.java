package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;
import org.junit.Test;

public class NotificationFolderSlideTest {
    private final NotificationFolderSlide slide = new NotificationFolderSlide();
    private void move(int x,long time) { slide.update(x,1272,time,true); }

    @Test public void dragIsProportionalAndReversibleWithoutWaitingForRelease() {
        move(0,0);
        assertTrue(slide.atRest());
        for (int x=53;x<=636;x+=53) {
            move(-x,x);
            assertFalse(slide.atRest());
            assertEquals(-49f*x/636,slide.offset(49),.001f);
            assertEquals(1f-x/636f,slide.opacity(),.001f);
            assertFalse(slide.needsFrame());
        }
        move(-740,750);
        assertEquals(0f,slide.opacity(),0f);
        move(-583,815);
        assertTrue(slide.opacity()>0f);
        move(-636,832);
        assertEquals(0f,slide.opacity(),0f);
    }

    @Test public void firstFrameOfReturningPanelIsHiddenAndReleaseStaysFlush() {
        move(-1224,0);
        assertEquals(0f,slide.opacity(),0f);
        for (int x=-1190;x<-323;x+=48) move(x,1200+x);
        move(-323,900);
        float last=slide.offset(49);
        assertTrue(last<0 && last>-49);
        move(0,908);
        assertEquals(last,slide.offset(49),.001f);
        boolean rebound=false;
        for (int i=1;i<=34;i++) {
            move(0,908+8L*i);
            assertTrue(slide.offset(49)<=0f);
            assertTrue(slide.offset(49)>=last);
            assertTrue(slide.opacity()<=1f);
            assertTrue(slide.scale()<=1.065f);
            rebound|=slide.scale()>1f;
            last=slide.offset(49);
        }
        assertTrue(rebound);
        assertTrue(slide.atRest());
        assertEquals(1f,slide.scale(),0f);
    }

    @Test public void flingBridgesMissingFramesAndSettlesOffscreen() {
        move(0,0);
        for (int i=1;i<=6;i++) move(-66*i,i*16L);
        float last=slide.opacity();
        move(-1272,103);
        assertEquals(last,slide.opacity(),0f);
        for (int i=1;i<=15;i++) {
            move(-1272,103+i*17L);
            assertTrue(slide.opacity()<=last);
            assertTrue(last-slide.opacity()<=.12501f);
            last=slide.opacity();
        }
        assertEquals(0f,last,0f);
        assertFalse(slide.needsFrame());
        assertFalse(slide.atRest());
    }

    @Test public void rapidInterruptionCancelsSettleAndDetachClearsIt() {
        move(-801,0);
        move(0,8);
        move(0,22);
        float previous=slide.opacity();
        move(-127,31);
        assertTrue(slide.opacity()>previous);
        for (int i=1;i<=12;i++) move(-127,31+i*16L);
        assertFalse(slide.needsFrame());
        assertEquals(1f-127/636f,slide.opacity(),.001f);
        move(0,245);
        assertTrue(slide.needsFrame());
        slide.reset();
        move(0,251);
        assertTrue(slide.atRest());
    }

    @Test public void reducedMotionAndMissingMetricsDoNotLeaveHiddenControls() {
        move(-410,0);
        slide.update(0,1272,1,false);
        assertTrue(slide.atRest());
        slide.update(-800,1272,2,false);
        assertEquals(0f,slide.opacity(),0f);
        slide.update(Float.NaN,1272,3,true);
        assertTrue(slide.atRest());
        slide.update(-800,0,4,true);
        assertTrue(slide.atRest());
    }
}
