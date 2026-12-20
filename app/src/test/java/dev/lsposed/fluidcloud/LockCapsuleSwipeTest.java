package dev.lsposed.fluidcloud;

import android.app.Application;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static android.view.MotionEvent.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class LockCapsuleSwipeTest {
    private final LockCapsuleSwipe gesture = new LockCapsuleSwipe();

    private int event(int action, long elapsed, int x, int y, boolean allowed, boolean inside) {
        MotionEvent event = MotionEvent.obtain(100,100+elapsed,action,x,y,0);
        try { return gesture.observe(event,allowed,inside,8,24); }
        finally { event.recycle(); }
    }
    private int send(int action, long elapsed, int x, int y) {
        return event(action,elapsed,x,y,true,true);
    }

    @Test public void directionalSwipeCommitsOnceOnUpEvenWhenFingerLeavesBounds() {
        for (int direction : new int[]{-1,1}) {
            assertEquals(-1,send(ACTION_DOWN,0,80,12));
            assertEquals(-1,send(ACTION_MOVE,45,80+direction*40,16));
            assertEquals(direction < 0 ? 0 : 1,event(ACTION_UP,120,80+direction*75,22,true,false));
            assertEquals(-1,send(ACTION_UP,125,80+direction*80,22));
        }
    }
    @Test public void tapsLongPressSmallMovesAndStartsOutsideNeverSwitch() {
        send(ACTION_DOWN,0,80,10);
        assertEquals(-1,send(ACTION_UP,20,80,10));
        send(ACTION_DOWN,0,80,10);
        assertEquals(-1,send(ACTION_UP,ViewConfiguration.getLongPressTimeout()+1,145,10));
        send(ACTION_DOWN,0,80,10);
        assertEquals(-1,send(ACTION_UP,90,98,10));
        event(ACTION_DOWN,0,80,10,true,false);
        assertEquals(-1,send(ACTION_UP,90,145,10));
    }
    @Test public void verticalOrDiagonalStartIsNeverReclaimedFromTheShade() {
        for (int x : new int[]{81,100}) {
            send(ACTION_DOWN,0,80,10);
            assertEquals(-1,send(ACTION_MOVE,25,x,30));
            assertFalse(gesture.tracking());
            assertEquals(-1,send(ACTION_UP,125,180,34));
        }
    }
    @Test public void cancellationMultitouchPermissionLossAndDozeInvalidateGesture() {
        for (int action : new int[]{ACTION_POINTER_DOWN,ACTION_CANCEL,ACTION_MOVE}) {
            send(ACTION_DOWN,0,80,10);
            event(action,20,56,10,action != ACTION_MOVE,true);
            assertEquals(-1,send(ACTION_UP,80,16,10));
        }
        event(ACTION_DOWN,0,80,10,false,true);
        assertEquals(-1,event(ACTION_UP,100,16,10,false,true));
        assertFalse(gesture.tracking());
    }
    @Test public void skipPrivateEntriesInBothDirectionsAndForbidEmptyOrStaleSource() {
        var tasks = List.of(new NativeCapsuleTasks.Task("clock","timer"),
                new NativeCapsuleTasks.Task("private","hidden"),
                new NativeCapsuleTasks.Task("music","268452006"),
                new NativeCapsuleTasks.Task("nav","map"));
        java.util.function.Predicate<NativeCapsuleTasks.Task> visible = task -> !task.key().equals("private");
        assertEquals(2,NativeCapsuleTasks.target(tasks,0,0,visible));
        assertEquals(0,NativeCapsuleTasks.target(tasks,2,1,visible));
        assertEquals(3,NativeCapsuleTasks.target(tasks,0,1,visible));
        assertEquals(0,NativeCapsuleTasks.target(tasks,3,0,visible));
        assertEquals(-1,NativeCapsuleTasks.target(tasks,1,0,visible));
        assertEquals(-1,NativeCapsuleTasks.target(tasks,0,0,t -> t.key().equals("clock")));
        assertEquals(-1,NativeCapsuleTasks.target(tasks,0,2,visible));
        assertEquals(-1,NativeCapsuleTasks.target(List.of(),0,0,visible));
    }
}
