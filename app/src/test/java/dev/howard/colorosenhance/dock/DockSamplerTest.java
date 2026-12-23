package dev.howard.colorosenhance.dock;

import static android.view.WindowManager.LayoutParams.*;
import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Looper;
import android.view.Choreographer;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSystemClock;
import java.time.Duration;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class DockSamplerTest {
    private final Rect screen=new Rect(0,0,1080,2400);

    private boolean matches(int type,int flags,String owner,int uid,Rect frame) {
        return DockWallpaperLayer.matches(type,flags,owner,uid,"live.wall",10999,screen,frame,screen);
    }

    @Test public void acceptsOnlyTheCurrentWallpaperOwnerAndKnownDisplayCoordinates() {
        assertTrue(matches(TYPE_WALLPAPER,0,"live.wall",10999,screen));
        assertFalse(matches(TYPE_WALLPAPER,FLAG_SECURE,"live.wall",10999,screen));
        assertFalse(matches(TYPE_APPLICATION,0,"live.wall",10999,screen));
        assertFalse(matches(TYPE_WALLPAPER,0,"other",10999,screen));
        assertFalse(matches(TYPE_WALLPAPER,0,"live.wall",0,screen));
        assertFalse(matches(TYPE_WALLPAPER,0,"live.wall",10999,new Rect(-4,0,1076,2400)));
        assertFalse(matches(TYPE_WALLPAPER,0,null,10999,screen));
    }

    @Test public void cropIncludesOnlyDockAndMarginAndNeverExpandsToFullScreen() {
        Rect tile=new Rect(47,1963,1033,2350);
        Rect result=DockSampler.region(tile,1080,2400,70,DockDevice.PHONE);
        assertEquals(new Rect(0,1892,1080,2400),result);
        assertEquals(1963,tile.top);
        assertNull(DockSampler.region(screen,1080,2400,0,DockDevice.PHONE));
        assertNull(DockSampler.region(tile,2400,1080,70,DockDevice.PHONE));
        assertNull(DockSampler.region(new Rect(25,2500,1000,2580),1080,2400,70,DockDevice.PHONE));
        assertTrue(screen.contains(DockSampler.region(new Rect(-3,-5,105,20),1080,2400,20,DockDevice.PHONE)));
    }

    @Test public void landscapeSamplingStillRequiresATabletAndABoundedCrop() {
        Rect dock=new Rect(260,790,1020,880);
        assertNull(DockSampler.region(dock,1280,905,36,DockDevice.PHONE));
        assertEquals(new Rect(224,752,1056,905),DockSampler.region(dock,1280,905,36,DockDevice.TABLET));
        assertNull(DockSampler.region(new Rect(0,0,1280,905),1280,905,36,DockDevice.TABLET));
    }

    @Test public void fixedCapsKeepFractionalPhaseWithoutDuplicateRequests() {
        for (int hz:new int[]{60,90,120,144}) for (int rate=1;rate<=4;rate++) {
            var c=new DockSampler.Cadence(rate);
            int count=0;
            for (int frame=0;frame<hz*5;frame++)
                if (c.due(1_000_000_000L+frame*1_000_000_000L/hz)) count++;
            assertEquals(hz+" vs "+rate*30,Math.min(hz,rate*30)*5,count);
            assertTrue(c.due(12_000_000_000L));
            assertFalse(c.due(12_000_000_001L));
        }
    }

    @Test public void idleBackoffAndSlowReadsReduceAdaptiveRate() {
        var c=new DockSampler.Cadence(0);
        assertEquals(60,c.fps());
        for (int i=0;i<12;i++) c.feedback(4_000_000,false);
        assertEquals(120,c.fps());
        c.feedback(10_000_000,false);
        assertEquals(60,c.fps());
        c.feedback(20_000_000,false);
        assertEquals(30,c.fps());
        c.feedback(1_000_000,true);
        assertEquals(15,c.fps());
        c.feedback(2_000_000,false);
        assertEquals(60,c.fps());
        var fixed=new DockSampler.Cadence(3);
        fixed.feedback(1_000_000,true);
        assertEquals(15,fixed.fps());
        fixed.feedback(1_000_000,false);
        assertEquals(90,fixed.fps());
    }

    @Test public void wakingAfterFallbackRespectsTheSelectedCap() {
        for (int rate=0;rate<=4;rate++) {
            var c=new DockSampler.Cadence(rate);
            c.feedback(4_000_000,true);
            assertTrue(c.due(1_000_000_000L));
            c.wake();
            assertEquals(rate==0?60:rate*30,c.fps());
            assertTrue(c.due(1_008_333_333L));
        }
    }

    private static final class Session implements DockSampler.Listener,DockSampler.Source,Executor {
        final ArrayDeque<Runnable> queue=new ArrayDeque<>();
        final DockSampler sampler=new DockSampler(()->this,this,4,this);
        boolean visible=true,empty,denied;
        boolean mirror,backup;
        int fallbacks;
        int color=0xff102030;
        String failed;
        int delivered,closed;
        Bitmap bitmap;
        Rect captured;
        @Override public void execute(Runnable work) { queue.addLast(work); }
        @Override public boolean visible() {return visible;}
        @Override public String kind() {return mirror?"mirror":"window";}
        @Override public boolean useWindow() {
            if (!mirror || !backup) return false;
            fallbacks++;
            mirror=false;
            return true;
        }
        @Override public void ready(Bitmap image,Rect area,long time) {delivered++;}
        @Override public void failed(String reason) {failed=reason;}
        @Override public Bitmap read(Rect area) {
            if (denied) throw new SecurityException();
            captured=area;
            if (empty) return null;
            bitmap=Bitmap.createBitmap(16,12,Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(color);
            return bitmap;
        }
        @Override public void close() {closed++;}
        void main() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
        // Deliver exactly one vsync manually. Robolectric's automatic vsync would otherwise
        // keep pumping the main queue while the fake background executor is paused.
        void tick(int index) {
            Choreographer.getInstance().removeFrameCallback(sampler);
            sampler.doFrame(1_000_000_000L+index*20_000_000L);
            Choreographer.getInstance().removeFrameCallback(sampler);
        }
        void read() {queue.removeFirst().run();}
        Session() {sampler.start(new Rect(0,700,400,800));}
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void anInflightReadCannotSpawnAnotherReadWithoutANewVsync() {
        var s=new Session();
        s.mirror=true;
        s.tick(0);
        s.tick(1);
        s.tick(2);
        assertEquals(1,s.queue.size());
        Rect moved=new Rect(5,690,405,795);
        s.sampler.move(moved);
        s.read();
        assertTrue(s.queue.isEmpty());
        s.main();
        assertEquals(1,s.delivered);
        assertTrue(s.queue.isEmpty());
        s.tick(3);
        assertEquals(1,s.queue.size());
        s.read();
        s.main();
        assertEquals(moved,s.captured);
        assertTrue(s.queue.isEmpty());
        assertEquals(2,s.delivered);
        s.sampler.stop();
        s.read();
        assertEquals(1,s.closed);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void lossOfVisibilityDropsAnAlreadyCapturedFrameBeforeDelivery() {
        var s=new Session();
        s.mirror=true;
        s.tick(0);
        s.tick(1);
        s.read();
        s.visible=false;
        s.main();
        assertTrue(s.bitmap.isRecycled());
        assertEquals(0,s.delivered);
        assertEquals("hidden",s.failed);
        s.read();
        assertEquals(1,s.closed);
        assertTrue(s.queue.isEmpty());
    }

    @Test public void onlyOneReadInFlightAndNoDeliveryAfterExit() {
        var s=new Session();
        s.tick(0);
        s.tick(1);
        assertEquals(1,s.queue.size());
        s.read();
        s.sampler.stop();
        s.sampler.stop();
        s.main();
        assertTrue(s.bitmap.isRecycled());
        assertEquals(0,s.delivered);
        s.read();
        assertEquals(1,s.closed);
        assertTrue(s.queue.isEmpty());
    }

    @Test public void timedOutReadCannotReappearOrPublishAfterFallback() {
        var s=new Session();
        s.tick(0);
        s.read();
        ShadowSystemClock.advanceBy(Duration.ofMillis(401));
        s.tick(21);
        assertEquals("timeout",s.failed);
        s.main();
        assertTrue(s.bitmap.isRecycled());
        assertEquals(0,s.delivered);
        s.read();
        assertEquals(1,s.closed);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theNextVisibleSessionStartsFreshEvenAfterIdleThrottling() {
        var old=new Session();
        for (int i=0;i<4;i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(265));
            old.tick(i*15);
            old.read();
            old.main();
        }
        assertTrue(old.sampler.details().contains("target=15 "));
        old.sampler.stop();
        old.read();
        var s=new Session();
        s.tick(0);
        s.read();
        s.main();
        assertTrue(s.sampler.details().contains("target=120 "));
        assertEquals(1,s.delivered);
        s.sampler.stop();
        s.read();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void onlyDeliveredFramesSelectContainerAndTwoEmptyReadsReturnToWindow() {
        var s=new Session();
        s.mirror=s.backup=true;
        s.tick(0);
        s.read();
        assertTrue(s.sampler.details().contains("layer=pending "));
        s.main();
        assertTrue(s.sampler.details().contains("layer=mirror "));
        s.color=0;
        for (int i=1;i<=2;i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(275));
            s.tick(i*15);
            s.read();
            s.main();
            assertTrue(s.bitmap.isRecycled());
            assertTrue(s.sampler.details().contains("layer=mirror "));
            assertEquals(1,s.delivered);
        }
        assertEquals(1,s.fallbacks);
        s.color=0xff102030;
        s.tick(31);
        s.read();
        s.main();
        assertEquals(2,s.delivered);
        assertTrue(s.sampler.details().contains("layer=window "));
        assertTrue(s.sampler.takeSummary());
        assertTrue(s.sampler.details().contains("mirrorFallback=emptyMirror"));
        s.sampler.stop();
        s.read();
        assertEquals(1,s.closed);
    }

    @Test public void securityRejectionNeverRetriesWithTheOtherHandle() {
        var s=new Session();
        s.mirror=s.backup=s.denied=true;
        s.tick(0);
        s.read();
        s.main();
        assertEquals("denied",s.failed);
        assertEquals(0,s.fallbacks);
        assertEquals(0,s.delivered);
        s.read();
        assertEquals(1,s.closed);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void initialEmptyMirrorCanBecomeReadyAndTrackCropChanges() {
        var s=new Session();
        s.mirror=s.backup=true;
        for (int i=0;i<5;i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(270));
            s.color=i==0?0:i<2?0xff112233:i<4?0xff801234:0xff436212;
            if (i==4) s.sampler.move(new Rect(0,670,400,770));
            s.tick(i*15);
            s.read();
            s.main();
        }
        assertEquals(0,s.fallbacks);
        assertEquals(4,s.delivered);
        assertTrue(s.sampler.details().contains("layer=mirror "));
        assertEquals(new Rect(0,670,400,770),s.captured);
        s.sampler.stop();
        s.read();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void transparentMirrorsDoNotMasqueradeAsValidBlackWallpaper() {
        var s=new Session();
        s.mirror=true;
        s.color=0;
        for (int i=0;i<3;i++) {
            s.tick(i);
            s.read();
            s.main();
            assertTrue(s.bitmap.isRecycled());
        }
        assertEquals("emptyMirror",s.failed);
        assertEquals(0,s.delivered);
        s.read();
        assertEquals(1,s.closed);
        var dark=new Session();
        dark.mirror=true;
        dark.color=0xff000000;
        dark.tick(0);
        dark.read();
        dark.main();
        assertEquals(1,dark.delivered);
        dark.sampler.stop();
        dark.read();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void staticContentSlowsUntilTheThumbnailChangesAndReportsDeliveriesOnce() {
        var s=new Session();
        for (int i=0;i<=8;i++) {
            if (i>0) ShadowSystemClock.advanceBy(Duration.ofMillis(250));
            s.tick(15*i);
            s.read();
            s.main();
        }
        assertTrue(s.sampler.details(),s.sampler.details().contains("target=15 "));
        assertTrue(s.sampler.takeSummary());
        assertFalse(s.sampler.takeSummary());
        assertTrue(s.sampler.details().contains("initialCallbacksPerSec=4"));
        s.color=0xff804080;
        ShadowSystemClock.advanceBy(Duration.ofMillis(100));
        s.tick(130);
        s.read();
        s.main();
        assertTrue(s.sampler.details().contains("target=120 "));
        s.sampler.stop();
        s.read();
        assertEquals(1,s.closed);
    }

    @Test public void cropIsSnapshotAndNextReadFollowsGesture() {
        var s=new Session();
        s.tick(0);
        Rect moved=new Rect(0,602,400,702);
        s.sampler.move(moved);
        s.read();
        assertEquals(700,s.captured.top);
        s.main();
        assertEquals(1,s.delivered);
        s.tick(1);
        s.read();
        assertEquals(moved,s.captured);
        s.visible=false;
        s.main();
        assertEquals(1,s.delivered);
        assertEquals("hidden",s.failed);
        s.read();
        assertEquals(1,s.closed);
    }

    @Test public void deniedOrRepeatedlyEmptyFramesStopOnlyThePrivateSession() {
        for (boolean denied:new boolean[]{true,false}) {
            var s=new Session();
            s.denied=denied;
            s.empty=true;
            for (int i=0;i<(denied?1:3);i++) {
                assertNull(s.failed);
                s.tick(i);
                s.read();
                s.main();
            }
            assertEquals(denied?"denied":"empty",s.failed);
            s.read();
            s.tick(9);
            assertTrue(s.queue.isEmpty());
            assertEquals(1,s.closed);
            assertEquals(0,s.delivered);
        }
    }
}
