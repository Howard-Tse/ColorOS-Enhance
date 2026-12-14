package dev.lsposed.fluidcloud;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaWavePcmFftTest {
    static byte[] tone(int bin, double amplitude) {
        byte[] pcm = new byte[MediaWaveSpectrum.SIZE];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) Math.round(128 + amplitude * Math.cos(2 * Math.PI * bin * i / pcm.length));
        return pcm;
    }
    @Test public void sixTonesLandInTheirOwnFrequencyBands() {
        var analyzer = new MediaWavePcmAnalyzer(48_000_000, 2048, MediaWaveBands.DEFAULTS);
        int[] bins = {2, 6, 10, 25, 80, 320};
        for (int band = 0; band < bins.length; band++) {
            var levels = analyzer.read(tone(bins[band], 20), band * 20L, MediaWaveOptions.DEFAULTS);
            for (int other = 0; other < 6; other++) {
                if (other == band) assertTrue("Selected frequency", levels.at(other) > .6);
                else assertEquals("Other frequency", 0, levels.at(other), .025);
            }
        }
    }
    @Test public void silenceAndDcProduceNoMusicEnergyAndReuseDoesNotRetainPreviousBins() {
        var analyzer = new MediaWavePcmAnalyzer(48_000_000, 2048, MediaWaveBands.DEFAULTS);
        byte[] pcm = new byte[2048];
        assertFalse(analyzer.read(tone(25, 20), 10, MediaWaveOptions.DEFAULTS).isSilent());
        for (int dc : new int[]{128, 180, 0}) {
            Arrays.fill(pcm, (byte) dc);
            assertTrue(analyzer.read(pcm, 30, MediaWaveOptions.DEFAULTS).isSilent());
        }
    }
    @Test public void hannWindowHasUnitCentreAndHalfAmplitudeNeighboursEvenAcrossRingWrap() {
        for (int size : new int[]{1024, 2048}) {
            var transform = new MediaWavePcmFft(size);
            var pcm = new float[size];
            for (int i=0; i<size; i++) pcm[i] = (float) Math.cos(2*Math.PI*64*i/size);
            var fft = transform.magnitudes(pcm, 113);
            for (int k=0; k<fft.length; k++)
                assertEquals(k==64 ? 1 : Math.abs(k-64)==1 ? .5 : 0, fft[k], 1e-6);
        }
    }
}
