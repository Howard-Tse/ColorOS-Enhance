package dev.lsposed.fluidcloud;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class LockCapsuleOptionsTest {
    @Test public void switchesAreIndependentAndDisabledUntilUnbound() {
        assertFalse(LockCapsuleOptions.from(Map.of()).enabled());
        assertFalse(LockCapsuleOptions.from(Map.of("enabled", true, LockCapsuleOptions.LOCK, true)).enabled());
        assertFalse(LockCapsuleOptions.from(Map.of("unbind_status_bar", true, LockCapsuleOptions.AOD, true)).enabled());
        var aod = LockCapsuleOptions.from(Map.of("enabled", true, "unbind_status_bar", true, LockCapsuleOptions.AOD, true));
        assertFalse(aod.lock());
        assertTrue(aod.aod());
        assertEquals(10, aod.intervalSeconds());
        assertEquals(70, aod.opacity());
        assertEquals(LockCapsuleOptions.SMART, aod.mode());
        var lock = LockCapsuleOptions.from(Map.of("enabled", true, "unbind_status_bar", true, LockCapsuleOptions.LOCK, true));
        assertTrue(lock.lock());
        assertFalse(lock.aod());
    }

    @Test public void intervalIsAMinimumAndUnchangedFramesNeverSchedule() {
        var settings = new LockCapsuleOptions(true,true,LockCapsuleOptions.SMART,10,70);
        assertEquals(0, settings.delay(false,true,true,false,2));
        assertEquals(0, settings.delay(true,true,true,true,2));
        assertEquals(9998, settings.delay(true,true,true,false,2));
        assertEquals(0, settings.delay(true,true,true,false,11000));
        assertEquals(-1, settings.delay(true,true,false,false,12000));
    }

    @Test public void freezeRetainsOnlySameLiveIdentityAndTimersCoalesceEvenTrackChanges() {
        var freeze = new LockCapsuleOptions(true,true,LockCapsuleOptions.FREEZE,10,70);
        assertEquals(-1, freeze.delay(true,true,true,true,50000));
        assertEquals(0, freeze.delay(true,false,true,true,0));
        assertEquals(0, freeze.delay(false,true,true,false,0));
        var timer = new LockCapsuleOptions(true,true,LockCapsuleOptions.TIMED,15,70);
        assertEquals(13000, timer.delay(true,true,true,true,2000));
        assertEquals(0, timer.delay(true,true,true,false,15000));
    }

    @Test public void progressAndMetadataAreClassifiedSeparately() {
        var first = new LockCapsuleContent("id","song",null,-1,1,null,true);
        var next = new LockCapsuleContent("id","new",null,-1,1,null,true);
        assertTrue(next.sameSource(first));
        assertTrue(next.important(first));
        assertFalse(next.changed(next));
        var progress = new LockCapsuleContent("download","50%",null,50,1,null,false);
        var update = new LockCapsuleContent("download","75%",null,75,2,null,false);
        assertTrue(update.changed(progress));
        assertFalse(update.important(progress));
        assertFalse(update.sameSource(next));
        assertTrue(new LockCapsuleContent("download","100%",null,100,3,null,false).important(update));
    }

    @Test public void selectionBeatsBackgroundTasksAndUsesOnlyAllowedCandidates() {
        var player = new LockCapsuleContent("music:active","",null,-1,3,null,true);
        var row = new LockCapsuleContent("row:background","",null,-1,1,null,false);
        var converted = new LockCapsuleContent("notification:news","",null,-1,1,null,false);
        assertSame(player, LockCapsuleSources.choose("media-row",converted,row,player,false));
        assertSame(row, LockCapsuleSources.choose("background",converted,row,player,false));
        assertSame(converted, LockCapsuleSources.choose("news",converted,row,player,true));
        assertSame(player, LockCapsuleSources.choose("background",null,null,player,false));
        assertNull(LockCapsuleSources.choose("hidden",null,null,null,true));
    }

    @Test public void dozeReleaseHasFlatEndpointsAndNoInfiniteTail() {
        assertEquals(1f,MediaWaveBars.settleGain(0),0f);
        assertEquals(.5f,MediaWaveBars.settleGain(150),.001f);
        float last = 1f;
        for (int time=1;time<=300;time++) {
            float next = MediaWaveBars.settleGain(time);
            assertTrue(next <= last && next >= 0f);
            last = next;
        }
        assertEquals(0f,last,0f);
        assertEquals(0f,MediaWaveBars.settleGain(120000),0f);
    }
}
