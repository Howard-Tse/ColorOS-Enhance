package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockDevice.*;
import static org.junit.Assert.*;

import android.view.Surface;
import org.junit.Test;

public class DockDeviceTest {
    public static class Features {
        static boolean tablet,fold;
        public static Features getInstance() {return new Features();}
        public boolean hasFeature(String name) {
            return switch (name) {
                case "oplus.hardware.type.tablet" -> tablet;
                case "oplus.hardware.type.fold" -> fold;
                default -> throw new AssertionError(name);
            };
        }
    }
    public static class Missing {
        public static Missing getInstance() {throw new SecurityException();}
        public boolean hasFeature(String name) {return true;}
    }

    @Test public void foldTakesPrecedenceOverTabletAndUnknownStaysPhone() {
        assertSame(PHONE,resolve(Object.class));
        assertSame(PHONE,resolve(Missing.class));
        for (boolean tablet:new boolean[]{false,true}) for (boolean fold:new boolean[]{false,true}) {
            Features.tablet=tablet;
            Features.fold=fold;
            assertSame(fold?FOLD:tablet?TABLET:PHONE,resolve(Features.class));
        }
    }

    @Test public void foldHardwareAloneDoesNotEnableLandscapeUntilTheWindowIsKnown() {
        for (var device:values()) {
            assertTrue(device.supportsWindow(905,1280));
            assertEquals(device==TABLET,device.supportsWindow(1280,905));
            assertFalse(device.supportsWindow(0,1280));
            assertFalse(device.supportsWindow(905,905));
            assertTrue(device.supportsRotation(Surface.ROTATION_0));
            assertEquals(device==TABLET,device.supportsRotation(Surface.ROTATION_90));
            assertEquals(device==TABLET,device.supportsRotation(Surface.ROTATION_180));
            assertEquals(device==TABLET,device.supportsRotation(Surface.ROTATION_270));
            assertFalse(device.supportsRotation(-1));
        }
    }
}
