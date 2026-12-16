package dev.howard.colorosenhance.icons;

import android.content.Intent;
import android.graphics.Color;
import android.os.PowerManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static android.os.BatteryManager.*;
import static dev.howard.colorosenhance.icons.BatteryState.Charge.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class BatteryStateTest {
    private static Intent broadcast(int value, int status) {
        return new Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(EXTRA_LEVEL, value).putExtra(EXTRA_SCALE, 1000)
                .putExtra(EXTRA_PLUGGED, BATTERY_PLUGGED_WIRELESS).putExtra(EXTRA_STATUS, status);
    }

    private static BatteryState read(Intent intent) {
        return BatteryState.read(intent, BatteryState.UNKNOWN, false);
    }

    @Test public void statusAndPhysicalPowerAreIndependent() {
        var near = read(broadcast(994, BATTERY_STATUS_CHARGING));
        assertEquals(99, near.level());
        assertTrue(near.bolt(true));
        for (int status : new int[]{BATTERY_STATUS_CHARGING, BATTERY_STATUS_FULL, BATTERY_STATUS_NOT_CHARGING}) {
            var intent = broadcast(995, status);
            var full = read(intent);
            assertEquals(100, full.level());
            assertEquals("full", full.artwork());
            assertFalse(full.bolt(true));
            assertTrue(full.bolt(false));
            assertEquals(UNPLUGGED, read(intent.putExtra(EXTRA_PLUGGED, 0)).charge());
        }
        var capped = read(broadcast(800, BATTERY_STATUS_FULL));
        assertEquals(FULL, capped.charge());
        assertTrue(capped.bolt(true));
        assertEquals("charging", capped.artwork());
        var pause = broadcast(800, BATTERY_STATUS_NOT_CHARGING);
        var paused = read(pause);
        assertEquals(PAUSED, paused.charge());
        assertTrue(paused.bolt(true));
        assertEquals("paused", paused.palette());
        var saver = BatteryState.read(new Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), paused, true);
        assertEquals(new BatteryState(80, PAUSED, true), saver);
        assertEquals("lowpower", saver.palette());
        pause.removeExtra(EXTRA_PLUGGED);
        assertEquals(UNPLUGGED, read(pause).charge());
        assertEquals(CHARGING, read(pause.putExtra(EXTRA_STATUS, BATTERY_STATUS_CHARGING)).charge());
        assertEquals(UNPLUGGED, read(broadcast(800, BATTERY_STATUS_DISCHARGING)).charge());
        assertEquals(BatteryState.UNKNOWN, read(broadcast(800, BATTERY_STATUS_FULL).putExtra(EXTRA_PRESENT, false)));
        assertEquals(BatteryState.UNKNOWN, read(broadcast(800, BATTERY_STATUS_FULL).putExtra(EXTRA_SCALE, 0)));
    }

    @Test public void paletteDoesNotDecideThePresenceOfABolt() {
        for (var charge : BatteryState.Charge.values()) {
            var low = BatteryColors.resolve(new BatteryState(20,charge,false), true, Color.BLACK, 1);
            var saver = BatteryColors.resolve(new BatteryState(20,charge,true), true, Color.BLACK, 1);
            assertEquals(0xffff453a, low.fill());
            assertEquals(Color.WHITE, low.digits());
            assertEquals(0xffffcc00, saver.fill());
            assertEquals(Color.BLACK, saver.digits());
            assertEquals(charge != UNPLUGGED, low.bolt() == 1);
            assertEquals(low.bolt(), saver.bolt(), 0);
        }
        var charge = BatteryColors.resolve(BatteryState.of(21,true,false), true, Color.WHITE, 0);
        assertEquals(0xff30d158, charge.fill());
        var paused = BatteryColors.resolve(new BatteryState(80, PAUSED, false), true, Color.WHITE, 0);
        assertEquals(Color.TRANSPARENT, paused.digits());
        assertEquals(0xffaeaeb2, paused.fill());
        assertEquals(Color.WHITE, paused.boltInk());
        var idle = new BatteryState(100,FULL,false);
        assertEquals(0x4d000000,BatteryColors.resolve(idle,false,Color.BLACK,1).boltInk());
        assertEquals(0x80ffffff,BatteryColors.resolve(idle,false,Color.WHITE,0).boltInk());
        assertEquals(0x99ffffff,BatteryColors.resolve(new BatteryState(80,FULL,false),true,Color.BLACK,1).boltInk());
    }

    @Test public void fillBoltAndTextMoveIndependentlyAndRetargetFromTheVisibleFrame() {
        var m = new BatteryColors.Motion();
        var initial = BatteryState.of(40,false,false);
        var wired = BatteryState.of(60,true,false);
        m.update(initial,true,Color.BLACK,1,0,1);
        m.update(wired,true,Color.BLACK,1,100,1);
        m.update(wired,true,Color.BLACK,1,225,1);
        assertEquals(.5f,m.position(),.001);
        assertEquals(.5f,m.colors().bolt(),.001);
        assertTrue(m.level() > 40 && m.level() < 50);
        var ink = m.colors();
        float level = m.level();
        m.update(initial,true,Color.BLACK,1,225,1);
        assertEquals(level,m.level(),0);
        assertEquals(ink,m.colors());
        m.update(initial,true,Color.BLACK,1,475,1);
        assertEquals(.25f,m.colors().bolt(),.001);
        assertEquals(0,m.position(),0);
        m.update(initial,true,Color.BLACK,1,725,1);
        assertFalse(m.moving());
        assertEquals(40,m.level(),0);
        assertFalse(m.update(initial,true,Color.BLACK,1,726,1));
        m.update(wired,true,Color.BLACK,1,750,0);
        assertFalse(m.moving());
        assertEquals(60,m.level(),0);
        assertEquals(1,m.position(),0);
    }

    @Test public void idleOnExternalPowerDimsOnlyThePlainBoltWithoutReplayingItsEntrance() {
        var m = new BatteryColors.Motion();
        var active = BatteryState.of(100,true,false);
        var idle = BatteryState.sample("full",100,false);
        m.update(active,false,Color.WHITE,0,0,1);
        assertEquals(Color.WHITE, m.colors().boltInk());
        m.update(idle,false,Color.WHITE,0,10,1);
        m.update(idle,false,Color.WHITE,0,260,1);
        assertEquals(1,m.colors().bolt(),0);
        assertEquals(0xc0ffffff,m.colors().boltInk());
        m.update(idle,false,Color.WHITE,0,510,1);
        assertFalse(m.moving());
        assertEquals(0x80ffffff,m.colors().boltInk());
        assertEquals(0xff30d158,m.colors().fill());
    }

    @Test public void crossingFullNeverDrawsThreeDigitsTogetherWithLightning() {
        var full = BatteryState.sample("full",100,false);
        var near = BatteryState.of(99,true,false);
        var m = new BatteryColors.Motion();
        m.update(near,true,Color.WHITE,0,0,1);
        m.update(full,true,Color.WHITE,0,10,1);
        assertEquals(0,m.colors().bolt(),0);
        assertEquals(0,m.position(),0);
        m.update(near,true,Color.WHITE,0,20,1);
        assertEquals(1,m.colors().bolt(),0);
        assertEquals(1,m.position(),0);
        m.update(full,false,Color.WHITE,0,30,1);
        assertEquals(1,m.colors().bolt(),0);
        assertFalse(m.moving());
    }
}
