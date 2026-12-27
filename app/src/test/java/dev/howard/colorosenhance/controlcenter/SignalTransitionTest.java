package dev.howard.colorosenhance.controlcenter;

import org.junit.Test;
import static org.junit.Assert.*;

public class SignalTransitionTest {
    @Test public void everyLevelPairHasExactEndpointsAndStableUnchangedLayers() {
        for (int n : new int[]{3,4}) for(int a=0;a<=n;a++) for(int b=0;b<=n;b++) {
            var motion = new SignalTransition(n,a,b,null,100);
            assertEquals(a!=b,motion.running(100));
            assertFalse(motion.running(378));
            for(int i=0;i<n;i++) {
                float old=SignalTransition.opacity(a,i);
                assertEquals(old,motion.opacityAt(i,100),0f);
                for(long time=101;time<=380;time++) {
                    float next=motion.opacityAt(i,time);
                    assertTrue(next>=.28f && next<=1f);
                    assertTrue(b>a ? next>=old : next<=old);
                    if (i<Math.min(a,b) || i>=Math.max(a,b)) assertEquals(old,next,0f);
                    old=next;
                }
                assertEquals(SignalTransition.opacity(b,i),old,0f);
            }
        }
    }

    @Test public void largeChangesTravelInOppositeDirectionsAndReverseWithoutJumping() {
        var up = new SignalTransition(4,0,4,null,0);
        var down = new SignalTransition(4,4,0,null,0);
        assertTrue(up.opacityAt(0,32)>.28f);
        assertEquals(.28f,up.opacityAt(1,32),0f);
        assertTrue(down.opacityAt(3,32)<1f);
        assertEquals(1f,down.opacityAt(2,32),0f);
        for (int t=0;t<290;t++) {
            var reverse = new SignalTransition(4,4,1,up,t);
            for(int i=0;i<4;i++) {
                assertEquals(up.opacityAt(i,t),reverse.opacityAt(i,t),0f);
                assertEquals(SignalTransition.opacity(1,i),reverse.opacityAt(i,t+280),0f);
            }
        }
    }
}
