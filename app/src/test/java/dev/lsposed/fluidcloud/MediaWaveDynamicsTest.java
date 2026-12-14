package dev.lsposed.fluidcloud;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaWaveDynamicsTest {
    private static MediaWaveOptions options(int strength) {
        return MediaWaveOptions.from(Map.of("wave_reactivity", strength));
    }

    private static MediaWaveDynamics chain() {
        return new MediaWaveDynamics(MediaWaveBandLayout.forCapture(MediaWaveBands.DEFAULTS,48_000_000,2048));
    }

    // Invert the first band's map to give the onset stage a known input.
    private static double[] signal(double value) {
        return new double[]{Math.pow(value, 1/1.15)/.706,0,0,0,0,0};
    }

    @Test public void onlyRisesAreBoostedAndHistoryHoldsThreeUnboostedMeasurements() {
        var dynamics = chain();
        double dt = .020, value = .08, slow = 0;
        for (double reference : new double[]{0, .04, .064, .08}) {
            slow += (value - slow) * (1 - Math.exp(-dt/.80));
            double rise = value-reference;
            double boost = (3.45*(1-slow/.35)+1.05)*rise*Math.clamp((rise-.01)/.05,0,1);
            assertEquals(value+boost, dynamics.step(signal(value),dt,options(100)).a(), 1e-6);
        }
        assertEquals(.02, dynamics.step(signal(.02),dt,options(200)).a(), 1e-6);
        assertEquals(0,dynamics.enhancedBands());
    }

    @Test public void softDeadbandAndStrengthAffectOnlyTheExtraHeight() {
        assertEquals(.009,chain().step(signal(.009),.02,options(200)).a(),1e-6);
        double quiet = chain().step(signal(.08),.02,options(0)).a();
        double normal = chain().step(signal(.08),.02,options(100)).a();
        double forceful = chain().step(signal(.08),.02,options(200)).a();
        assertEquals(.08, quiet, 1e-6);
        assertTrue(normal > quiet);
        assertEquals(normal-quiet,forceful-normal,1e-6);
        assertEquals(1,chain().step(signal(.99),.02,options(200)).a(),0);
        assertTrue(chain().step(signal(0),.02,options(100)).isSilent());
    }

    @Test public void sustainedLoudInputRemovesOnlyTheQuietSectionBonus() {
        var dynamics = chain();
        for(int i=0;i<100;i++)dynamics.step(signal(.5),.02,options(0));
        assertEquals(.6+1.05*.1,dynamics.step(signal(.6),.02,options(100)).a(),1e-6);
    }

    @Test public void allSixAnchorsUseTheOriginalNonlinearCalibration() {
        double[] gains={.706,.706,.433,.433,.339,.3};
        double[] exponents={1.15,.85,.75,.85,.70,.75};
        var levels = chain().step(new double[]{.2,.2,.2,.2,.2,.2},.020,options(0));
        for(int i=0;i<6;i++)assertEquals(Math.pow(.2*gains[i], exponents[i]),levels.at(i),1e-6);
    }

    @Test public void noPeakNormalizationOrSpectralSmearingAtOneKhz() {
        var opts = MediaWaveOptions.from(Map.of("wave_bar_count",9,"wave_reactivity",0));
        var window = new MediaWavePcmWindow();
        float before = 0;
        for(int peak:new int[]{1000,10000}){
            short[] stereo = new short[4096];
            for(int i=0;i<2048;i++)stereo[2*i]=stereo[2*i+1]=(short)Math.round(peak*Math.sin(2*Math.PI*i/48));
            window.append(stereo,stereo.length);
            var levels=window.levels(opts);
            assertTrue(levels.f()>before*4 && levels.f()<1);
            for(int i=0;i<9;i++)if(i!=5)assertTrue(levels.at(i)<.02);
            before=levels.f();
            assertSame(levels,window.levels(opts));
        }
    }

    @Test public void manualBoundaryRemainsAbsoluteWithHannAndCanBeEditedLive() {
        var window = new MediaWavePcmWindow();
        short[] stereo=new short[4096];
        for(int i=0;i<2048;i++)stereo[2*i]=stereo[2*i+1]=(short)Math.round(3000*Math.cos(2*Math.PI*12*i/2048));
        window.append(stereo,stereo.length);
        var original=window.levels(options(0));
        assertTrue(original.c()>.1);
        var custom=MediaWaveOptions.from(Map.of(MediaWaveBands.KEY,"20,81,360,527,1500,4500,10000","wave_reactivity",0));
        var moved=window.levels(custom);
        assertTrue(moved.b()>.1);
        assertEquals(0,moved.c(),.002);
    }
}
