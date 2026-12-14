package dev.lsposed.fluidcloud;

import android.media.AudioDeviceInfo;
import org.junit.Test;

import static org.junit.Assert.*;

public class MediaWavePcmWindowTest {
    @Test public void separateAdjacentBassBinsRequireAll2048ContiguousSamples() {
        var window = new MediaWavePcmWindow();
        var options = MediaWaveOptions.from(java.util.Map.of("wave_bar_count", 35));
        short[] kick = tone(2048, 0, 70.3125);
        window.append(kick, 4094);
        assertFalse(window.ready());
        assertTrue(window.levels(options).isSilent());
        window.append(new short[]{kick[4094], kick[4095]}, 2);
        assertTrue(window.ready());
        var bass = window.levels(options);
        assertTrue(bass.a() > .5);
        // With one bin per column, Hann places half the amplitude in the neighbouring bin.
        assertTrue(bass.c() < .01);
        short[] higher = tone(2048, 0, 93.75);
        window.append(higher, higher.length);
        var next = window.levels(options);
        assertTrue(next.a() < bass.a() / 4);
        assertTrue(next.b() > .5);
        assertTrue(next.c() > .5);
    }
    @Test public void native192KhzPlaybackCanAnalyzeTheOriginalBassBandFromItsContinuousCopy() {
        var window = new MediaWavePcmWindow();
        short[] first = tone(1400, 0, 70.3125);
        short[] second = tone(800, 1400, 70.3125);
        window.append(first, first.length);
        assertFalse(window.ready());
        window.append(second, second.length);
        assertTrue(window.ready());
        MediaWaveLevels levels = window.levels(MediaWaveOptions.DEFAULTS);
        assertTrue(levels.a() > .5f);
        for (int i = 1; i < MediaWaveLevels.COUNT; i++) assertEquals(0, levels.at(i), .01);
    }

    @Test public void aFullNewWindowReplacesThePreviousSound() {
        var window = new MediaWavePcmWindow();
        short[] bass = tone(2048, 0, 70.3125);
        short[] treble = tone(2048, 0, 7500);
        window.append(bass, bass.length);
        window.append(treble, treble.length);
        MediaWaveLevels levels = window.levels(MediaWaveOptions.DEFAULTS);
        assertEquals(0, levels.a(), .001);
        assertTrue(levels.f() > .5f);
        window.append(new short[4096], 4096);
        assertEquals(MediaWaveLevels.SILENT, window.levels(MediaWaveOptions.DEFAULTS));
    }

    @Test public void startupAndReadStallsTimeOutButSilentFramesStayValid() {
        var window = new MediaWavePcmWindow();
        window.append(new short[2], 2);
        assertFalse(AndroidMediaWaveLoopback.timedOut(699, 100, 680, window.ready()));
        assertTrue(AndroidMediaWaveLoopback.timedOut(700, 100, 680, window.ready()));
        window.append(new short[4096], 4096);
        assertTrue(window.levels(MediaWaveOptions.DEFAULTS).isSilent());
        assertFalse(AndroidMediaWaveLoopback.timedOut(1200, 100, 680, window.ready()));
        assertTrue(AndroidMediaWaveLoopback.timedOut(1280, 100, 680, window.ready()));
    }

    @Test public void ordinarySpeakerA2dpHeadphonesAndUsbPreferTheSessionCopy() {
        for (int type : new int[]{AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY}) {
            int[] ports = {1};
            var request = new MediaWaveCapture.Request(10352, 19, 1, 0, false, false,
                    MediaWaveOutput.resolve(ports, p -> type), MediaWaveOutput.isSingleA2dp(ports, p -> type), true);
            assertTrue("device " + type, AndroidMediaWaveLoopback.eligible(request));
        }
    }

    @Test public void copyRespectsPlayerPolicyLegacyModeAndVerifiedRoute() {
        for (var rejected : new MediaWaveCapture.Request[] {
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, false,
                        MediaWaveOutput.BLUETOOTH, true, false),
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, true,
                        MediaWaveOutput.BLUETOOTH, true, true),
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, false,
                        MediaWaveOutput.BLUETOOTH, false, true),
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, false,
                        MediaWaveOutput.UNKNOWN, false, true),
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, true,
                        MediaWaveOutput.WIRED, false, true),
                new MediaWaveCapture.Request(10352, 19, 1, 0, true, false,
                        MediaWaveOutput.SPEAKER, false, false)}) {
            assertFalse(AndroidMediaWaveLoopback.eligible(rejected));
        }
    }

    @Test public void copyFailureSurvivesRefreshButClearsOnNewSessionOrOutputPort() {
        var attempts = new AndroidMediaWaveBackend.CopyAttempts();
        var wired = new MediaWaveCapture.Request(10352, 19, 1, 0, false, false, MediaWaveOutput.WIRED, false, true);
        var refresh = new MediaWaveCapture.Request(10352, 19, 1, 8, true, false, MediaWaveOutput.WIRED, false, true, 2);
        var usb = new MediaWaveCapture.Request(10352, 19, 2, 0, false, false, MediaWaveOutput.WIRED, false, true);
        assertTrue(attempts.select(wired, 19));
        attempts.failed(wired, 19);
        assertFalse(attempts.select(wired, 19));
        assertFalse(attempts.select(refresh, 19));
        assertTrue(attempts.select(usb, 19));
        assertTrue(attempts.select(wired, 19));
        attempts.failed(wired, 19);
        var next = new MediaWaveCapture.Request(10352, 20, 1, 0, false, false, MediaWaveOutput.WIRED, false, true);
        assertTrue(attempts.select(next, 20));
        var scoped = new MediaWaveCapture.Request(10352, 0, 1, 0, false, false, MediaWaveOutput.WIRED, false, true);
        attempts.failed(scoped, 20);
        assertFalse(attempts.select(scoped, 20));
        assertTrue(attempts.select(scoped, 21));
    }

    private static short[] tone(int samples, int offset, double frequency) {
        var stereo = new short[samples * 2];
        for (int i = 0; i < samples; i++) {
            short value = (short) (Math.sin(2 * Math.PI * frequency * (offset + i) / MediaWavePcmWindow.RATE) * 6000);
            stereo[2 * i] = value;
            stereo[2 * i + 1] = value;
        }
        return stereo;
    }
}
