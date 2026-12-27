package dev.lsposed.fluidcloud;

import android.app.Application;
import android.media.audiofx.Visualizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,shadows=AndroidMediaWaveBackendTest.Engine.class)
public class AndroidMediaWaveBackendTest {
    @org.junit.Before public void resetCapabilities() { Engine.maximum = 1024; }

    @Test public void androidMixRulesRemainScopedToMediaUidAndExactAudioSessions() throws Exception {
        checkRule(MediaWaveTracksTest.group(77,77), 77, List.of(77));
        checkRule(MediaWaveTracksTest.group(88,77,77), 77, List.of(77,88));
        checkRule(new MediaWaveCapture.Request(10352,77,39), 77, List.of(77));
        checkRule(new MediaWaveCapture.Request(10352,77,39,4,true,false,
                MediaWaveOutput.BLUETOOTH,true,true,0,null,true), 77, List.of(77));
        checkRule(new MediaWaveCapture.Request(10352,0,39,4,false,false,
                MediaWaveOutput.SPEAKER,false,true), 99, List.of(99));
    }

    private static void checkRule(MediaWaveCapture.Request request, int session, List<Integer> expected) throws Exception {
        Object rule = AndroidMediaWaveLoopback.mixingRule(request, session);
        Class<?> type = rule.getClass();
        int matchMedia = type.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null);
        int matchUid = type.getField("RULE_MATCH_UID").getInt(null);
        int matchSession = type.getField("RULE_MATCH_AUDIO_SESSION_ID").getInt(null);
        var criteria = (List<?>) type.getMethod("getCriteria").invoke(rule);
        assertEquals(expected.size() + 2, criteria.size());
        var sessions = new ArrayList<Integer>();
        int media = 0, uid = 0;
        for (Object entry : criteria) {
            Class<?> item = entry.getClass();
            int kind = (int) item.getMethod("getRule").invoke(entry);
            if (kind == matchMedia) {
                var attributes = (android.media.AudioAttributes) item.getMethod("getAudioAttributes").invoke(entry);
                assertEquals(android.media.AudioAttributes.USAGE_MEDIA, attributes.getUsage());
                media++;
            } else {
                int value = (int) item.getMethod("getIntProp").invoke(entry);
                if (kind == matchSession) sessions.add(value);
                else {
                    assertEquals(matchUid, kind);
                    assertEquals(request.uid(), value);
                    uid++;
                }
            }
        }
        assertEquals(1, media);
        assertEquals(1, uid);
        assertEquals(expected, sessions.stream().sorted().toList());
    }

    @Test public void shortPlatformWaveformUsesHannAndLiveReactivity() throws Exception {
        var visualizer = new Visualizer(12);
        Engine engine = Shadow.extract(visualizer);
        engine.waveform = true;
        engine.rate = 48_000_000;
        engine.signalBin = 16;
        var selection = new AtomicReference<>(MediaWaveOptions.DEFAULTS);
        try (var source = AndroidMediaWaveBackend.configure(visualizer, selection::get)) {
            var boosted = source.read();
            selection.set(MediaWaveOptions.from(Map.of("wave_reactivity",0)));
            var base = source.read();
            assertTrue(boosted.d() > base.d());
            assertTrue(base.d() > 0);
            assertEquals(0, base.a(), .01);
            assertEquals(1024, source.fftSize());
            assertEquals(2, engine.reads);
        }
    }

    @Test public void copyFallbackSelects1024EvenWhenThePlatformOffers2048() throws Exception {
        Engine.maximum = 2048;
        var visualizer = new Visualizer(12);
        Engine engine = Shadow.extract(visualizer);
        try (var source = AndroidMediaWaveBackend.configure(visualizer, () -> MediaWaveOptions.DEFAULTS, null, true)) {
            assertEquals(1024, source.fftSize());
            assertEquals(List.of(1024), engine.sizes);
        }
    }

    @Test public void platformNegotiatesTheLongestSupportedTransformAndKeepsTheSamePitch() throws Exception {
        for (int max : new int[]{1024, 2048}) {
            Engine.maximum = max;
            var visualizer = new Visualizer(12);
            Engine engine = Shadow.extract(visualizer);
            engine.rate = 48_000_000;
            engine.signalBin = max / 256; // 187.5 Hz
            try (var source = AndroidMediaWaveBackend.configure(visualizer, () -> MediaWaveOptions.DEFAULTS)) {
                assertEquals(max, source.fftSize());
                assertTrue(source.read().c() > 0);
                assertEquals(List.of(max), engine.sizes);
            }
        }
    }

    @Test public void onlyAnUnsupportedLongWindowFallsBackOnTheSameDisabledHandle() throws Exception {
        Engine.maximum = 2048;
        var visualizer = new Visualizer(12);
        Engine engine = Shadow.extract(visualizer);
        engine.rejectLong = true;
        try (var source = AndroidMediaWaveBackend.configure(visualizer, () -> MediaWaveOptions.DEFAULTS)) {
            assertEquals(List.of(2048, 1024), engine.sizes);
            assertEquals(1024, source.fftSize());
            assertTrue(source.read().isSilent());
        }
        var busy = new Visualizer(12);
        Engine state = Shadow.extract(busy);
        state.sizeStatus = Visualizer.ERROR_INVALID_OPERATION;
        assertThrows(MediaWaveCapture.NotReady.class,
                () -> AndroidMediaWaveBackend.configure(busy, () -> MediaWaveOptions.DEFAULTS));
        assertEquals(List.of(2048), state.sizes);
        assertTrue(state.released);
    }
    @Test public void inheritedEnabledEngineIsReleasedWithoutChangingItsState()throws Exception{
        var visualizer=new Visualizer(12);Engine engine=Shadow.extract(visualizer);engine.enabled=true;
        assertThrows(MediaWaveCapture.NotReady.class,
                ()->AndroidMediaWaveBackend.configure(visualizer,()->MediaWaveOptions.DEFAULTS));
        assertTrue(engine.events.isEmpty());assertTrue(engine.enabled);assertTrue(engine.released);
    }
    @Test public void actualSamplingRateCanSettleAfterActivationWithoutDiscardingTheSource()throws Exception{
        var visualizer=new Visualizer(12);Engine engine=Shadow.extract(visualizer);
        var source=AndroidMediaWaveBackend.configure(visualizer,()->MediaWaveOptions.DEFAULTS);
        assertNotNull(source.read());engine.rate=48000000;assertNotNull(source.read());
        assertEquals(2,engine.reads);assertFalse(engine.released);source.close();
    }
    @Test public void changingAndRestoringTheBoundariesMovesBinsWithoutReopeningTheEffect() throws Exception {
        var visualizer = new Visualizer(12);
        Engine engine = Shadow.extract(visualizer);
        engine.rate = 32_000_000;
        engine.signalBin = 4; // 125 Hz moves from the second band to the first.
        var settings = new AtomicReference<>(MediaWaveOptions.DEFAULTS);
        try (var source = AndroidMediaWaveBackend.configure(visualizer, settings::get)) {
            var original = source.read();
            assertTrue(original.b() > 0);
            settings.set(MediaWaveOptions.from(Map.of(MediaWaveBands.KEY, "40,200,315,800,2000,5000,16000")));
            var custom = source.read();
            assertEquals(original.b(), custom.a(), 0);
            assertEquals(0, custom.b(), 0);
            settings.set(MediaWaveOptions.DEFAULTS);
            assertEquals(original, source.read());
            assertEquals(3, engine.reads);
            assertEquals(List.of("size", "scaling", "enable"), engine.events);
            assertTrue(engine.enabled);
            assertFalse(engine.released);
        }
    }
    @Test public void failedConfigurationReleasesThePrivateHandle()throws Exception{
        var visualizer=new Visualizer(12);Engine engine=Shadow.extract(visualizer);engine.refuseSize=true;
        try{AndroidMediaWaveBackend.configure(visualizer,()->MediaWaveOptions.DEFAULTS);fail();}
        catch(IllegalStateException expected){assertTrue(engine.released);assertFalse(engine.enabled);}
    }
    @Test public void invalidRateAndFailedReadsAreNotReportedAsValidSpectrum()throws Exception{
        var visualizer=new Visualizer(12);Engine engine=Shadow.extract(visualizer);
        var source=AndroidMediaWaveBackend.configure(visualizer,()->MediaWaveOptions.DEFAULTS);
        engine.rate=0;try{source.read();fail();}catch(MediaWaveCapture.NotReady expected){ }
        engine.rate=44100000;engine.readable=false;
        try{source.read();fail();}catch(MediaWaveCapture.NotReady expected){ }finally{source.close();}
        assertTrue(engine.released);
    }
    @Test public void disabledVisualizerIsNotMisreportedAsMeasuredSilentAudio()throws Exception{
        var visualizer=new Visualizer(12);Engine engine=Shadow.extract(visualizer);
        var source=AndroidMediaWaveBackend.configure(visualizer,()->MediaWaveOptions.DEFAULTS);engine.enabled=false;
        try{source.read();fail();}catch(MediaWaveCapture.NotReady expected){assertEquals(0,engine.reads);}finally{source.close();}
    }
    @Test public void temporaryEngineConfigurationStatusIsRetryableAndReleasesTheHandle()throws Exception{
        var visualizer=new Visualizer(12);Engine engine=Shadow.extract(visualizer);engine.sizeStatus=Visualizer.ERROR_INVALID_OPERATION;
        try{AndroidMediaWaveBackend.configure(visualizer,()->MediaWaveOptions.DEFAULTS);fail();}
        catch(MediaWaveCapture.NotReady expected){assertTrue(engine.released);assertFalse(engine.enabled);}
    }
    @Implements(Visualizer.class)
    public static class Engine {
        static int maximum = 1024;
        boolean waveform;
        @Implementation protected int getWaveForm(byte[] buffer) {
            if (!waveform) return Visualizer.ERROR;
            reads++;
            for(int i=0;i<buffer.length;i++)
                buffer[i]=(byte)Math.round(128+20*Math.cos(2*Math.PI*signalBin*i/buffer.length));
            return Visualizer.SUCCESS;
        }
        boolean rejectLong;
        final List<Integer> sizes = new ArrayList<>();
        boolean enabled,released,refuseSize,readable=true;int rate=44100000,reads,sizeStatus=Visualizer.SUCCESS,signalBin;
        final List<String> events=new ArrayList<>();
        @Implementation protected void __constructor__(int session){assertTrue(session>0);}
        @Implementation protected static int[] getCaptureSizeRange(){return new int[]{128,maximum};}
        @Implementation protected int setEnabled(boolean value){enabled=value;events.add(value?"enable":"disable");return Visualizer.SUCCESS;}
        @Implementation protected int setCaptureSize(int value){
            if(enabled)throw new IllegalStateException("Native API requires a disabled engine");
            sizes.add(value);
            if (rejectLong && value == 2048) return Visualizer.ERROR_BAD_VALUE;
            events.add("size");return refuseSize?Visualizer.ERROR:sizeStatus;
        }
        @Implementation protected int setScalingMode(int mode){events.add("scaling");return Visualizer.SUCCESS;}
        @Implementation protected int getSamplingRate(){return rate;}
        @Implementation protected boolean getEnabled(){return enabled;}
        @Implementation protected int getFft(byte[] buffer) {
            assertEquals((int) sizes.getLast(), buffer.length);
            reads++;
            if (signalBin > 0) buffer[2 * signalBin] = 50;
            return readable ? Visualizer.SUCCESS : Visualizer.ERROR;
        }
        @Implementation protected void release(){released=true;}
    }
}
