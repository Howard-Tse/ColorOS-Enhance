package dev.lsposed.fluidcloud;

import android.media.AudioDeviceInfo;
import java.util.function.IntUnaryOperator;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MediaWaveOutputTest {
    @Test public void playbackUsesRoutedPortsAndIgnoresOtherConnectedDevices() {
        IntUnaryOperator ports = id -> switch (id) {
            case 7 -> AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;
            case 9 -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
            case 12 -> AudioDeviceInfo.TYPE_USB_HEADSET;
            case 13 -> AudioDeviceInfo.TYPE_BLE_HEADSET;
            case 14 -> AudioDeviceInfo.TYPE_HDMI;
            default -> AudioDeviceInfo.TYPE_UNKNOWN;
        };
        assertEquals(MediaWaveOutput.SPEAKER, MediaWaveOutput.resolve(new int[]{9}, ports));
        assertEquals(MediaWaveOutput.WIRED, MediaWaveOutput.resolve(new int[]{12}, ports));
        assertEquals(MediaWaveOutput.BLUETOOTH, MediaWaveOutput.resolve(new int[]{7}, ports));
        assertEquals(MediaWaveOutput.BLUETOOTH, MediaWaveOutput.resolve(new int[]{9, 13}, ports));
        assertEquals(MediaWaveOutput.OTHER, MediaWaveOutput.resolve(new int[]{14}, ports));
        assertEquals(MediaWaveOutput.UNKNOWN, MediaWaveOutput.resolve(new int[]{0}, ports));
        assertEquals(MediaWaveOutput.UNKNOWN, MediaWaveOutput.resolve(null, ports));
    }

    @Test public void a2dpRequiresTheTracksOnlyOutputToBeA2dp() {
        IntUnaryOperator ports = id -> switch (id) {
            case 7 -> AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;
            case 9 -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
            case 13 -> AudioDeviceInfo.TYPE_BLE_HEADSET;
            default -> AudioDeviceInfo.TYPE_UNKNOWN;
        };
        assertTrue(MediaWaveOutput.isSingleA2dp(new int[]{7}, ports));
        assertFalse(MediaWaveOutput.isSingleA2dp(new int[]{7, 9}, ports));
        assertFalse(MediaWaveOutput.isSingleA2dp(new int[]{13}, ports));
        assertFalse(MediaWaveOutput.isSingleA2dp(new int[]{0}, ports));
        assertFalse(MediaWaveOutput.isSingleA2dp(null, ports));
    }
}
