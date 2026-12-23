package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class FreeTileUpdatesTest {
    private final Object holder=new Object(),view=new Object();
    private Object current=new Object();
    private final FreeTileCards.Source source=new FreeTileCards.Source(holder,current,21);
    private final List<Object> events=new ArrayList<>();
    private final FreeTileUpdates updates=new FreeTileUpdates(h->current,(target,state)->{
        assertSame(view,target);
        events.add(state);
    });

    @Test public void onlyOwnedHolderReceivesExactlyOneEventPerChange() {
        updates.bind(source,view,()->events.add("initial"));
        assertFalse(updates.deliver(new Object(),true));
        assertFalse(updates.deliver(holder,null));
        assertTrue(updates.deliver(holder,true));
        assertTrue(updates.deliver(holder,false));
        assertTrue(updates.release(source,view));
        assertFalse(updates.deliver(holder,true));
        assertEquals(List.of("initial",true,false),events);
    }

    @Test public void rebindingTheSameHolderRejectsItsStaleLeaseEvenForTheSameSpec() {
        updates.bind(source,view,()->{});
        current=new Object();
        assertFalse(updates.deliver(holder,"changed"));
        assertTrue(updates.release(source,view));
        var replacement=new FreeTileCards.Source(holder,current,21);
        updates.bind(replacement,view,()->{});
        assertFalse(updates.release(source,view));
        assertTrue(updates.deliver(holder,"new"));
        assertEquals(List.of("new"),events);
    }

    @Test public void rejectedSeedOrSecondBindingCannotCaptureOtherCallbacks() {
        assertThrows(IllegalArgumentException.class,()->updates.bind(source,view,()->{throw new IllegalArgumentException();}));
        assertFalse(updates.deliver(holder,"ignored"));
        updates.bind(source,view,()->{});
        assertThrows(IllegalStateException.class,()->updates.bind(source,new Object(),()->events.add("duplicate")));
        assertTrue(updates.deliver(holder,"live"));
        assertEquals(List.of("live"),events);
    }

    @Test public void releaseCannotRaceTheNativeEnqueueOnAWorkerThread() throws Exception {
        var started=new CountDownLatch(1);
        var proceed=new CountDownLatch(1);
        var route=new FreeTileUpdates(h->current,(child,state)->{
            started.countDown();
            try { assertTrue(proceed.await(5,TimeUnit.SECONDS)); }
            catch (InterruptedException e) { throw new AssertionError(e); }
            events.add("enqueued");
        });
        var workers=Executors.newFixedThreadPool(2);
        try {
            route.bind(source,view,()->{});
            var delivery=workers.submit(()->route.deliver(holder,true));
            assertTrue(started.await(5,TimeUnit.SECONDS));
            var release=workers.submit(()->{
                assertTrue(route.release(source,view));
                events.add("released");
            });
            proceed.countDown();
            assertTrue(delivery.get(5,TimeUnit.SECONDS));
            release.get(5,TimeUnit.SECONDS);
            assertFalse(route.deliver(holder,false));
            assertEquals(List.of("enqueued","released"),events);
        } finally {
            proceed.countDown();
            workers.shutdownNow();
        }
    }
}
