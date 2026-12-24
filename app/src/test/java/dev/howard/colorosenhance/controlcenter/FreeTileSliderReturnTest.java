package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class FreeTileSliderReturnTest {
    private static class Spring {
        final List<String> calls;
        final String name;
        boolean damped=true;
        Spring(List<String> calls,String name) { this.calls=calls; this.name=name; }
        boolean canSkipToEnd() { return damped; }
        void skipToEnd() { calls.add(name); }
    }

    private static class Transition {
        final Spring springAnimation;
        boolean active=true;
        Transition(List<String> calls,String name) { springAnimation=new Spring(calls,name); }
        boolean isRunning() { return active; }
    }

    private static class Base { boolean isLaunching; }
    private static class Manager extends Base {
        final List<String> calls=new ArrayList<>();
        final Transition boundsTransition=new Transition(calls,"bounds");
        final Transition iconFadeTransition=new Transition(calls,"icon");
        final Transition delayFadeTransition=new Transition(calls,"fade");
    }
    private final Manager manager=new Manager();
    private final FreeTileSliderReturn api=FreeTileSliderReturn.resolve(Manager.class);

    @Test public void onlyTheLastPixelsOfTheReturnAreEligible() {
        assertNull(api.arm(manager,480,1120,480,3));
        assertNull(api.arm(manager,1120,512,480,3));
        var pending=api.arm(manager,1120,480,480,3);
        assertFalse(pending.near(490));
        assertTrue(pending.near(489));
        assertTrue(pending.near(478));
        assertFalse(pending.near(466));
        assertFalse(api.arm(manager,680,480,480,3).near(484));
        assertFalse(api.arm(manager,1520,480,480,1).near(484));
        assertTrue(manager.calls.isEmpty());
    }

    @Test public void requestNativeCompletionForOnlyRunningSprings() {
        api.arm(manager,1120,480,480,3).complete();
        assertEquals(List.of("fade","icon","bounds"),manager.calls);
        manager.calls.clear();
        manager.delayFadeTransition.active=false;
        api.arm(manager,1120,480,480,3).complete();
        assertEquals(List.of("icon","bounds"),manager.calls);
    }

    @Test public void destinationLayoutBeforeTheFirstSpringFrameDoesNotConsumeTheReturn() {
        var pending=api.arm(manager,1120,483,483,3);
        manager.boundsTransition.active=false;
        assertFalse(pending.ready(483));
        manager.boundsTransition.active=true;
        assertFalse(pending.ready(1120));
        assertFalse(pending.ready(508));
        assertTrue(pending.ready(489));
        pending.complete();
        assertEquals(List.of("fade","icon","bounds"),manager.calls);
    }

    @Test public void reversalOrStoppedBoundsLeavesFadesAlone() {
        var returning=api.arm(manager,1120,480,480,3);
        manager.isLaunching=true;
        returning.complete();
        manager.isLaunching=false;
        manager.boundsTransition.active=false;
        api.arm(manager,1120,480,480,3).complete();
        assertTrue(manager.calls.isEmpty());
    }

    @Test public void unsupportedContractOrUndampedFadeKeepsNativeTiming() {
        assertNull(FreeTileSliderReturn.resolve(Base.class));
        manager.delayFadeTransition.springAnimation.damped=false;
        api.arm(manager,1120,480,480,3).complete();
        assertTrue(manager.calls.isEmpty());
    }
}
