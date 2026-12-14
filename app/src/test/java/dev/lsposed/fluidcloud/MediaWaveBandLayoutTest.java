package dev.lsposed.fluidcloud;

import java.util.Arrays;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.*;

public class MediaWaveBandLayoutTest {
    private static MediaWaveBands automatic(int count) {
        return MediaWaveOptions.from(Map.of("wave_bar_count", count)).bands();
    }

    @Test public void changingTheCountReallocatesAllSixGroups() {
        assertEquals("40,81,140,170,527,1500,4500,10000", automatic(7).encode());
        assertEquals("41,81,170,304,527,1500,2601,4500,10000", automatic(8).encode());
        assertEquals("52,81,140,170,257,375,527,890,1500,2601,4500,6726,10000", automatic(12).encode());
        assertEquals(60, automatic(18).edgeHz(0));
        assertEquals(60, automatic(36).edgeHz(0));
        assertArrayEquals(new int[]{1,4,8,8,8,6}, groupSizes(automatic(35)));
        assertArrayEquals(new int[]{1,4,9,8,8,6}, groupSizes(automatic(36)));
    }

    private static int[] groupSizes(MediaWaveBands bands) {
        int[] counts = new int[6];
        int start = 0;
        for (int p = 0; p < counts.length; p++) {
            int end = bands.edges().indexOf(MediaWaveBands.DEFAULTS.edgeHz(p + 1));
            counts[p] = end - start;
            start = end;
        }
        return counts;
    }

    @Test public void editorAndDefaultCaptureAssignTheSameBinsAtAllCounts() {
        for (int count = 6; count <= 36; count++) {
            var bands = automatic(count);
            assertEquals(count, bands.count());
            assertEquals(bands, MediaWaveBands.parse(bands.encode()));
            var spectrum = new MediaWaveSpectrum(48_000_000, bands);
            int[] bins = bands.edges().stream().mapToInt(hz -> (int) Math.ceil(hz / 23.4375)).toArray();
            assertEquals(Arrays.toString(bins), spectrum.binSummary());
            for (int i = 0; i < count; i++) {
                byte[] fft = new byte[2048];
                fft[2 * bins[i]] = 8;
                var result = spectrum.read(fft, 100);
                for (int k = 0; k < count; k++) assertEquals(k == i, result.at(k) > 0);
            }
        }
    }

    @Test public void shortWindowsKeepRealBassAndRedistributeOnlyResolvableBins() {
        for (int size : new int[]{1024, 2048}) {
            for (int rate : new int[]{32000, 44100, 48000, 88200, 96000, 176400, 192000}) {
                for (int count = 6; count <= 36; count++) {
                    var layout = MediaWaveBandLayout.forCapture(automatic(count), rate * 1000, size);
                    assertEquals(count + 1, layout.bins.length);
                    for (int i = 0; i < count; i++) {
                        int first = layout.bins[i];
                        int end = layout.bins[i + 1];
                        assertTrue(first > 0 && first <= end && end <= size / 2);
                        if (first == end) assertTrue(first == 1 && rate / (double) size >= 81);
                        assertTrue(Double.isFinite(layout.amplitudeScale[i]));
                    }
                }
            }
        }
        var shortWindow = new MediaWaveSpectrum(48_000_000, automatic(35), 1024);
        var fft = new byte[1024];
        fft[2] = 35;
        assertTrue(shortWindow.read(fft, 100).a() > 0);
        assertThrows(IllegalArgumentException.class, () -> shortWindow.read(new byte[2048], 100));
    }

    @Test public void equalPowerDensityBalancesUnequalSubBandsWithoutLiftingSilence() {
        var spectrum = new MediaWaveSpectrum(48_000_000, automatic(12));
        byte[] fft = new byte[2048];
        Arrays.fill(fft, (byte) 1);
        assertTrue(spectrum.read(fft, 500).isSilent());
        // 170–527 Hz has 15 bins, split into groups of 3, 5 and 7.
        for (int k = 8; k < 23; k++) fft[2 * k] = 6;
        var levels = spectrum.read(fft, 100);
        float expected = MediaWaveLevels.display(.85 * Math.sqrt(15 * 37) / 128, 100);
        for (int i = 0; i < levels.size(); i++)
            assertEquals(i >= 3 && i <= 5 ? expected : 0, levels.at(i), 1e-6);
    }

    @Test public void customLayoutsKeepTheirAbsoluteEdgesAndGainWhenHardwareChanges() {
        var saved = MediaWaveBands.parse("60,81,170,300,527,1500,2601,4500,10000");
        var selected = MediaWaveOptions.from(Map.of("wave_bar_count", 8, "wave_band_edges_8", saved.encode()));
        assertEquals(saved, selected.bands());
        for (int size : new int[]{1024, 2048}) {
            var spectrum = new MediaWaveSpectrum(48_000_000, selected.bands(), size);
            var fft = new byte[size];
            fft[2] = 45;
            assertTrue(spectrum.read(fft, 100).isSilent());
            fft[2 * (size / 128)] = 45; // 375 Hz
            assertEquals(MediaWaveLevels.display(45 / 128d, 100), spectrum.read(fft, 100).d(), 0);
        }
    }
}
