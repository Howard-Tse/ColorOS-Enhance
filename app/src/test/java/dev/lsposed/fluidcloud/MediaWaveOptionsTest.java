package dev.lsposed.fluidcloud;
import java.util.Map;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
public class MediaWaveOptionsTest {
    @Test public void rhythmIsIndependentOfSpringAndGainWithZeroForOff() {
        assertEquals(100, MediaWaveOptions.DEFAULTS.reactivityPercent());
        assertEquals(100, MediaWaveOptions.from(Map.of("wave_reactivity", false)).reactivityPercent());
        assertEquals(0, MediaWaveOptions.from(Map.of("wave_reactivity", -3)).reactivityPercent());
        assertEquals(200, MediaWaveOptions.from(Map.of("wave_reactivity", 900)).reactivityPercent());
        var options = MediaWaveOptions.from(Map.of("wave_reactivity", 147, "wave_sensitivity", 25,
                "wave_spring", true, "wave_spring_ms", 230, "wave_spring_damping", 75));
        assertEquals(145, options.reactivityPercent());
        assertEquals(25, options.sensitivityPercent());
        assertEquals(230, options.appearance().springMs());
        assertEquals(75, options.appearance().dampingPercent());
    }
    @Test public void upgradesAndMalformedValuesUseSafeDefaults(){
        assertEquals(MediaWaveOptions.DEFAULTS,MediaWaveOptions.from(Map.of()));
        assertEquals(MediaWaveOptions.DEFAULTS,MediaWaveOptions.from(Map.of("wave_interval_ms","40","wave_sensitivity",true,"wave_hold_paused","true")));
    }
    @Test public void boundsAndStepsAreEnforcedEvenForOutOfBandPreferenceWrites(){
        var value = new MediaWaveOptions(-1, Integer.MAX_VALUE, 7, 9999, true);
        assertEquals(20, value.intervalMs());
        assertEquals(500, value.sensitivityPercent());
        assertEquals(5, value.attackMs());
        assertEquals(2000, value.releaseMs());
        assertTrue(value.holdPaused());
        var opposite = new MediaWaveOptions(997, 1, 999, 12, false);
        assertEquals(1000, opposite.intervalMs());
        assertEquals(5, opposite.sensitivityPercent());
        assertEquals(1000, opposite.attackMs());
        assertEquals(10, opposite.releaseMs());
    }
    @Test public void captureFailureKeepsTheWaveByDefaultAndCanRestoreOemAnimation() {
        assertTrue(MediaWaveOptions.DEFAULTS.restOnFailure());
        assertTrue(MediaWaveOptions.from(Map.of()).restOnFailure());
        assertTrue(MediaWaveOptions.from(Map.of(MediaWaveOptions.REST_ON_FAILURE_KEY, "false")).restOnFailure());
        assertFalse(MediaWaveOptions.from(Map.of(MediaWaveOptions.REST_ON_FAILURE_KEY, false)).restOnFailure());
    }
    @Test public void explicitLegacyModeSuspendsMixedCaptureWithoutChangingTheDefault(){
        assertFalse(MediaWaveOptions.DEFAULTS.legacyPrivate());
        assertTrue(MediaWaveOptions.from(Map.of(MediaWaveOptions.MIX_COMPATIBILITY_KEY,true)).mixCompatibility());
        var legacy=MediaWaveOptions.from(Map.of(MediaWaveOptions.MIX_COMPATIBILITY_KEY,true,
                MediaWaveOptions.LEGACY_PRIVATE_KEY,true));
        assertTrue(legacy.legacyPrivate());
        assertFalse(legacy.mixCompatibility());
    }

    @Test public void extraDelayDefaultsToBluetoothOnlyAndCanBeConfiguredIndependently(){
        assertEquals(60, MediaWaveOptions.DEFAULTS.displayDelayMs(MediaWaveOutput.BLUETOOTH));
        assertEquals(0, MediaWaveOptions.DEFAULTS.displayDelayMs(MediaWaveOutput.WIRED));
        assertEquals(0, MediaWaveOptions.DEFAULTS.displayDelayMs(MediaWaveOutput.SPEAKER));
        var custom = MediaWaveOptions.from(Map.of(MediaWaveOptions.BLUETOOTH_DELAY_KEY, 0,
                MediaWaveOptions.WIRED_DELAY_KEY, 183, MediaWaveOptions.SPEAKER_DELAY_KEY, 1800));
        assertEquals(0, custom.displayDelayMs(MediaWaveOutput.BLUETOOTH));
        assertEquals(185, custom.displayDelayMs(MediaWaveOutput.WIRED));
        assertEquals(1000, custom.displayDelayMs(MediaWaveOutput.SPEAKER));
        assertEquals(0, custom.displayDelayMs(MediaWaveOutput.UNKNOWN));
    }
    @Test public void waveChoicesRemainSharedAcrossOrientationAndIndependentOfSceneUnbind(){
        var config = CloudConfig.from(Map.of("enabled", true, "realtime_media_wave", true, "wave_interval_ms", 120,
                "wave_sensitivity", 150, "wave_hold_paused", true, MediaWaveBands.KEY, "40,200,315,800,2000,5000,16000"));
        assertEquals(120,config.extras().waveOptions().intervalMs());assertTrue(config.extras().waveOptions().holdPaused());
        assertEquals(200, config.extras().waveOptions().bands().edgeHz(1));
        assertEquals(config.extras().waveOptions(),config.forOrientation(true).extras().waveOptions());assertFalse(config.scenesEnabled());
    }

    @Test public void missingOrMalformedBandsUseTheCalibratedDefaultsButSavedPresetsSurvive() {
        assertEquals("20,81,170,527,1500,4500,10000", MediaWaveOptions.DEFAULTS.bands().encode());
        String previous = "40,125,315,800,2000,5000,16000";
        assertEquals(previous, MediaWaveOptions.from(Map.of(MediaWaveBands.KEY, previous)).bands().encode());
        for (String invalid : List.of("", "40,125,315,800,2000,5000", "40,125,315,800,2000,5000,16000,",
                "40,125,125,800,2000,5000,16000", "40,315,125,800,2000,5000,16000",
                "19,125,315,800,2000,5000,16000", "40,125,315,800,2000,5000,24001",
                "40,125,315,800,2000,5000,16k", "40,125,315,800,2000,5000,16000.0")) {
            assertNull(invalid, MediaWaveBands.parse(invalid));
            var settings = MediaWaveOptions.from(Map.of(MediaWaveBands.KEY, invalid, "wave_interval_ms", 200));
            assertEquals(MediaWaveBands.DEFAULTS, settings.bands());
            assertEquals(200, settings.intervalMs());
        }
        assertEquals(MediaWaveBands.DEFAULTS, MediaWaveOptions.from(Map.of(MediaWaveBands.KEY, true)).bands());
        var custom = MediaWaveBands.parse(" 20, 200, 315, 800, 2000, 5000, 24000 ");
        assertEquals("20,200,315,800,2000,5000,24000", custom.encode());
        assertEquals(custom, MediaWaveBands.parse(custom.encode()));
    }

    @Test public void everyColumnCountCanStartFromTheStoredSixBandBoundaries() {
        var six = MediaWaveBands.parse("20,93,94,96,105,8000,24000");
        for (int count = 6; count <= 36; count++) {
            var options = MediaWaveOptions.from(Map.of(MediaWaveBands.KEY, six.encode(), "wave_bar_count", count));
            assertEquals(count, options.bands().count());
            assertTrue(options.bands().edges().containsAll(six.edges()));
            assertEquals(options.bands(), MediaWaveBands.parse(options.bands().encode()));
        }
        var veryNarrow = MediaWaveBands.parse("20,21,22,23,24,25,26");
        assertEquals(36, veryNarrow.expandedTo(36).count());
    }
}
