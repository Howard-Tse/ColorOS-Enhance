package dev.lsposed.fluidcloud;

import org.junit.Test;

import static org.junit.Assert.*;

public class MediaWavePcmWindowTest {
    @Test public void native192KhzPlaybackCanAnalyzeTheOriginalBassBandFromItsContinuousCopy() {
        var window = new MediaWavePcmWindow();
        short[] first = tone(670, 0, 93.75);
        short[] second = tone(600, 670, 93.75);
        window.append(first, first.length);
        assertFalse(window.ready());
        window.append(second, second.length);
        assertTrue(window.ready());
        MediaWaveLevels levels = window.levels(MediaWaveOptions.DEFAULTS);
        assertTrue(levels.a() > .5f);
        for (int i = 1; i < MediaWaveLevels.COUNT; i++) assertEquals(0, levels.at(i), 0);
    }

    @Test public void aFullNewWindowReplacesThePreviousSound() {
        var window = new MediaWavePcmWindow();
        short[] bass = tone(1024, 0, 93.75);
        short[] treble = tone(1024, 0, 7500);
        window.append(bass, bass.length);
        window.append(treble, treble.length);
        MediaWaveLevels levels = window.levels(MediaWaveOptions.DEFAULTS);
        assertEquals(0, levels.a(), 0);
        assertTrue(levels.f() > .5f);
        window.append(new short[2048], 2048);
        assertEquals(MediaWaveLevels.SILENT, window.levels(MediaWaveOptions.DEFAULTS));
    }

    @Test public void copyRequiresSupportedA2dpSessionAndInsufficientNativeResolution() {
        var a2dp = new MediaWaveCapture.Request(10352, 19, 1, 0, false, false,
                MediaWaveOutput.BLUETOOTH, true, true);
        assertTrue(AndroidMediaWaveLoopback.eligible(a2dp, 192000));
        assertTrue(AndroidMediaWaveLoopback.eligible(a2dp, 176400));
        assertFalse(AndroidMediaWaveLoopback.eligible(a2dp, 96000));
        assertFalse(AndroidMediaWaveLoopback.eligible(a2dp, 0));
        for (var rejected : new MediaWaveCapture.Request[] {
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, false,
                        MediaWaveOutput.BLUETOOTH, true, false),
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, true,
                        MediaWaveOutput.BLUETOOTH, true, true),
                new MediaWaveCapture.Request(10352, 19, 1, 0, false, false,
                        MediaWaveOutput.WIRED, false, true)}) {
            assertFalse(AndroidMediaWaveLoopback.eligible(rejected, 192000));
        }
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
