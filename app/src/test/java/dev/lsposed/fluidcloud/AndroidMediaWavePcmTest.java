package dev.lsposed.fluidcloud;

import android.app.Application;
import android.media.audiofx.AudioEffect;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,shadows={AndroidMediaWavePcmTest.Effect.class,
        AndroidMediaWavePcmTest.Capabilities.class})
public class AndroidMediaWavePcmTest {
    @Implements(android.media.audiofx.Visualizer.class)
    public static class Capabilities {
        @Implementation protected static int[] getCaptureSizeRange() { return new int[]{128, 2048}; }
    }
    @Test public void copyFallbackPrefersShortPrivateEffectEvenWhenLongIsAvailable() throws Exception {
        Effect.reset();
        try (var source = AndroidMediaWavePcm.open(12, 48000, () -> MediaWaveOptions.DEFAULTS, null, false, true)) {
            assertEquals(1024, source.fftSize());
        }
        assertTrue(Effect.released);
    }
    @Test public void shortPrivateEffectRetainsItsLatencyAndFrequencyMapping() throws Exception {
        Effect.reset();
        Effect.shortOnly = true;
        try (var source = AndroidMediaWavePcm.open(12, 48000, () -> MediaWaveOptions.DEFAULTS, null, false)) {
            assertEquals(1024, source.fftSize());
            assertTrue(source.read().b() > .6);
            assertEquals(0, Effect.latency);
        }
        assertEquals(400, Effect.latency);
        assertTrue(Effect.released);
    }
    @Test public void aPrivateEngineAdvertisedBeforeItIsReadyUsesTheBoundedRetryPath() throws Exception {
        Effect.reset(); Effect.notReady=true;
        try { AndroidMediaWavePcm.open(12,48000,()->MediaWaveOptions.DEFAULTS,null,false); fail(); }
        catch(MediaWaveCapture.NotReady expected){assertEquals(0,Effect.sets);assertEquals(0,Effect.enables);}
    }
    @Test public void solePrivateEffectUsesThePlatformNullUuidAndReleasesAfterSuccessfulCapture() throws Exception {
        Effect.reset();
        var source = AndroidMediaWavePcm.open(12,48000,()->MediaWaveOptions.DEFAULTS,null,false);
        assertNotNull(source); assertFalse(Effect.released); assertTrue(Effect.enabled); assertEquals(0,Effect.latency);
        assertEquals(2048, source.fftSize());
        assertTrue(source.read().b() > .6); assertEquals(2,Effect.captures);
        source.close(); assertTrue(Effect.released); assertFalse(Effect.enabled); assertEquals(400,Effect.latency);
    }
    @Test public void unsupportedLatencyReleasesWithoutChangingTheOldEnginesSettings() throws Exception {
        Effect.reset(); Effect.supported=false;
        assertNull(AndroidMediaWavePcm.open(12,48000,()->MediaWaveOptions.DEFAULTS,null,false));
        assertTrue(Effect.released); assertEquals(0,Effect.sets); assertEquals(0,Effect.enables);
    }
    @Test public void failedConfigurationDoesNotLeakThePrivateEffect() throws Exception {
        Effect.reset(); Effect.refuseSize=true;
        try { AndroidMediaWavePcm.open(12,48000,()->MediaWaveOptions.DEFAULTS,null,false); fail(); }
        catch(IllegalStateException expected){assertTrue(Effect.released);assertFalse(Effect.enabled);}
    }
    @Test public void sessionZeroAndUnknownMixerRateNeverCreateAnEffect() throws Exception {
        Effect.reset();
        for(int[] pair:new int[][]{{0,48000},{12,0}}){
            try{AndroidMediaWavePcm.open(pair[0],pair[1],()->MediaWaveOptions.DEFAULTS,null,false);fail();}
            catch(IllegalArgumentException expected){assertEquals(0,Effect.creations);}
        }
    }
    @Test public void reattachTheRetainedEnabledVisualizerAtLowestPriority() throws Exception {
        Effect.reset();
        Effect.expectRecovery = true;
        Effect.enabled = true;
        var source = AndroidMediaWavePcm.open(12, 48000, () -> MediaWaveOptions.DEFAULTS, null, true);
        assertNotNull(source);
        assertTrue(Effect.enabled);
        assertEquals(2, Effect.enables);
        source.read();
        assertTrue(Effect.captures > 1);
        source.close();
        assertTrue(Effect.released);
        assertFalse(Effect.enabled);
    }
    @Test public void recoveryReleasesWithoutChangesIfAnotherClientHasControl() throws Exception {
        Effect.reset();
        Effect.expectRecovery = true;
        Effect.enabled = true;
        Effect.control = false;
        assertThrows(MediaWaveCapture.NotReady.class,
                () -> AndroidMediaWavePcm.open(12, 48000, () -> MediaWaveOptions.DEFAULTS, null, true));
        assertTrue(Effect.released);
        assertTrue(Effect.enabled);
        assertEquals(0, Effect.sets);
        assertEquals(0, Effect.enables);
    }
    @Implements(AudioEffect.class)
    public static class Effect {
        static boolean enabled,released,supported,refuseSize,notReady,expectRecovery,control,shortOnly;
        static int latency,captures,sets,enables,creations,captureSize;
        static void reset(){enabled=released=refuseSize=notReady=expectRecovery=shortOnly=false;supported=control=true;latency=400;captures=sets=enables=creations=captureSize=0;}
        @Implementation protected void __constructor__(UUID type,UUID implementation,int priority,int session){
            assertEquals(UUID.fromString("e46b26a0-dddd-11db-8afd-0002a5d5c51b"),type);
            assertEquals(UUID.fromString(expectRecovery
                    ? "d069d9e0-8329-11df-9168-0002a5d5c51b" : "ec7178ec-e5e1-4432-a3f4-4657e6795210"),implementation);
            assertEquals(expectRecovery ? Integer.MIN_VALUE : 0,priority);assertTrue(session>0);creations++;
            if(notReady)throw new RuntimeException("Cannot initialize effect engine for type: "+type+" Error: -3");
        }
        @Implementation protected boolean hasControl(){return control;}
        @Implementation protected boolean getEnabled(){return enabled;}
        @Implementation protected int setEnabled(boolean value){enables++;enabled=value;return AudioEffect.SUCCESS;}
        @Implementation protected int getParameter(int parameter,int[] value){assertEquals(2,parameter);value[0]=latency;return supported?1:AudioEffect.ERROR_BAD_VALUE;}
        @Implementation protected int setParameter(int parameter,int value){
            sets++;
            if(parameter==2)latency=value;
            if(parameter==0){
                if(refuseSize || shortOnly && value>1024)return AudioEffect.ERROR_BAD_VALUE;
                captureSize=value;
            }
            return AudioEffect.SUCCESS;
        }
        @Implementation protected int command(int command,byte[] input,byte[] pcm){
            assertEquals(0x10000,command);assertEquals(0,input.length);captures++;
            assertEquals(captureSize, pcm.length);
            System.arraycopy(MediaWavePcmFftTest.tone(6,20),0,pcm,0,pcm.length);return pcm.length;
        }
        @Implementation protected void release(){released=true;}
    }
}
