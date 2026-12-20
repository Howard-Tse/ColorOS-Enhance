package dev.lsposed.fluidcloud;

import org.junit.Test;
import static org.junit.Assert.*;

public class MediaWaveEnvelopeTest {
    @Test public void springUsesSettlingDurationAndPauseUsesIndependentCriticalDamping() {
        var envelope = new MediaWaveEnvelope();
        envelope.configure(MediaWaveOptions.from(java.util.Map.of("wave_spring", true)));
        envelope.sample(new MediaWaveLevels(.8f,0,0,0,0,0));
        envelope.step(50);
        double omega = 8.95 / .325, decay = .83 * omega, w = Math.sqrt(omega * omega - decay * decay);
        double expected = .8 * (1 - Math.exp(-decay*.05)*(Math.cos(w*.05) + decay/w*Math.sin(w*.05)));
        assertEquals(expected, envelope.at(0), 1e-6);
        for (int i=0; i<80; i++) envelope.step(16);
        envelope.pause();
        envelope.step(50);
        double x = 8.95 / .6 * .05;
        assertEquals(.8 * (1+x) * Math.exp(-x), envelope.at(0), 1e-6);
        for (int i=0; i<80; i++) {
            float before = envelope.at(0);
            envelope.step(16);
            assertTrue(envelope.at(0) <= before);
        }
        assertFalse(envelope.moving());
    }
    @Test public void aVisibleCaptureHandoffFallsAndTheNextTrackRisesFromTheCurrentHeight() {
        for (boolean spring : new boolean[]{false, true}) {
            var envelope = new MediaWaveEnvelope();
            envelope.configure(MediaWaveOptions.from(java.util.Map.of("wave_spring", spring)));
            var signal = new MediaWaveLevels(.9f, 0, 0, 0, 0, 0);
            envelope.sample(signal);
            for (int i = 0; i < 24; i++) envelope.step(16);
            float before = envelope.at(0);
            envelope.awaitCapture();
            assertEquals(before, envelope.at(0), 0);
            envelope.step(34);
            float falling = envelope.at(0);
            assertTrue(falling > 0 && falling < before);
            envelope.awaitCapture();
            assertFalse(envelope.sample(MediaWaveLevels.SILENT));
            envelope.step(16);
            float current = envelope.at(0);
            assertTrue(current < falling);
            envelope.sample(signal);
            assertEquals(current, envelope.at(0), 0);
            for (int i = 0; i < 24; i++) envelope.step(16);
            assertTrue(envelope.at(0) > current);
        }
    }
    @Test public void springCanOvershootThenSettlesAndRejectsQueuedOldColumnCounts() {
        var envelope = new MediaWaveEnvelope();
        envelope.configure(MediaWaveOptions.from(java.util.Map.of("wave_bar_count", 9,
                "wave_spring", true, "wave_spring_damping", 50)));
        assertFalse(envelope.sample(new MediaWaveLevels(.5f, 0, 0, 0, 0, 0)));
        assertTrue(envelope.sample(new MediaWaveLevels(.5f, 0, 0, 0, 0, 0, 0, 0, 0)));
        float peak = 0;
        for (int i = 0; i < 90; i++) {
            envelope.step(16);
            peak = Math.max(peak, envelope.at(0));
        }
        assertTrue(peak > .53f);
        assertEquals(.5f, envelope.at(0), .002f);
        assertFalse(envelope.moving());
        assertEquals(9, envelope.snapshot().size());
    }
    private static final MediaWaveLevels SOUND=new MediaWaveLevels(.2f,.4f,.6f,.3f,.5f,.1f);
    @Test public void groupWarmupHoldsWithoutFramesThenResumesOrSettlesOnTimeout() {
        for (boolean spring : new boolean[]{false, true}) {
            var options = MediaWaveOptions.from(java.util.Map.of("wave_spring",spring));
            var envelope = new MediaWaveEnvelope();
            envelope.configure(options);
            envelope.sample(SOUND);
            envelope.step(34);
            var held = envelope.snapshot();
            assertFalse(held.isSilent());
            envelope.captureStarting();
            assertFalse(envelope.moving());
            assertFalse(envelope.sample(MediaWaveLevels.SILENT));
            assertEquals(held, envelope.snapshot());
            envelope.sample(SOUND);
            assertTrue(envelope.moving());
            assertEquals(held, envelope.snapshot());
            envelope.captureStarting();
            envelope.awaitCapture();
            for (int i = 0; i < 80; i++) envelope.step(16);
            assertFalse(envelope.moving());
            assertTrue(envelope.snapshot().isSilent());
        }
    }
    @Test public void suspendedCaptureKeepsLastHeightsAndNewDataContinuesFromThem(){
        var envelope=new MediaWaveEnvelope();envelope.sample(SOUND);
        for(int i=0;i<40;i++)envelope.step(34);
        assertFalse(envelope.moving());
        for(int i=0;i<6;i++)assertEquals(SOUND.at(i),envelope.at(i),0);
        // No sample and no display frames while the card covers the capsule.
        assertFalse(envelope.sample(SOUND));assertFalse(envelope.moving());
        var next=new MediaWaveLevels(.4f,.2f,.3f,.6f,.1f,.5f);envelope.sample(next);
        for(int i=0;i<6;i++)assertEquals(SOUND.at(i),envelope.at(i),0);
        envelope.step(34);assertTrue(envelope.at(0)>.2f);assertTrue(envelope.at(0)<.4f);
    }
    @Test public void actualPauseFallsSmoothlyToIdleAndThenStopsScheduling(){
        var envelope=new MediaWaveEnvelope();envelope.sample(SOUND);for(int i=0;i<40;i++)envelope.step(34);
        envelope.pause();assertTrue(envelope.moving());envelope.step(34);
        assertTrue(envelope.at(2)>0);assertTrue(envelope.at(2)<.6f);
        for(int i=0;i<40;i++)envelope.step(34);
        assertFalse(envelope.moving());for(int i=0;i<6;i++)assertEquals(0,envelope.at(i),0);
    }
    @Test public void staleFrameTimeCannotJumpAndSessionResetClearsOldLevels(){
        var envelope=new MediaWaveEnvelope();envelope.sample(SOUND);envelope.step(10000);
        assertTrue(envelope.at(2)>0);assertTrue(envelope.at(2)<.6f);
        envelope.reset();assertFalse(envelope.moving());assertEquals(0,envelope.at(2),0);
    }
    @Test public void pauseHoldFreezesTheDisplayedFrameAndSwitchingItOffFallsToZero(){
        var envelope=new MediaWaveEnvelope();envelope.sample(SOUND);envelope.step(34);float height=envelope.at(2);
        envelope.pause(true);assertFalse(envelope.moving());
        for(int i=0;i<40;i++){envelope.pause(true);envelope.step(34);}
        assertEquals(height,envelope.at(2),0);
        envelope.pause(false);assertTrue(envelope.moving());for(int i=0;i<40;i++)envelope.step(34);assertEquals(0,envelope.at(2),0);
        envelope.sample(SOUND);envelope.step(34);assertTrue(envelope.at(2)>0);
    }
    @Test public void responseTimesCanChangeWithoutResettingTheCurrentHeights(){
        var fast=new MediaWaveEnvelope();var slow=new MediaWaveEnvelope();
        fast.configure(new MediaWaveOptions(80,100,20,40,false));slow.configure(new MediaWaveOptions(80,100,200,500,false));
        fast.sample(SOUND);slow.sample(SOUND);fast.step(34);slow.step(34);assertTrue(fast.at(2)>slow.at(2));
        float previous=fast.at(2);fast.configure(MediaWaveOptions.DEFAULTS);assertEquals(previous,fast.at(2),0);
    }
    @Test public void identicalTargetsStillNeedFramesWhenVisibilityInterruptedTheInterpolation(){
        var envelope=new MediaWaveEnvelope();envelope.sample(SOUND);envelope.step(34);
        float interrupted=envelope.at(2);assertFalse(envelope.sample(SOUND));assertTrue(envelope.moving());
        envelope.step(34);assertTrue(envelope.at(2)>interrupted);
    }

    @Test public void playbackResumeDoesNotSpendThePausedTimeOnItsFirstStep() {
        var envelope = new MediaWaveEnvelope();
        envelope.configure(new MediaWaveOptions(80, 100, 5, 105, false));
        envelope.sample(SOUND);
        envelope.step(34);
        envelope.pause(false);
        for (int i = 0; i < 40; i++) envelope.step(34);
        envelope.captureStarting();

        envelope.sample(SOUND);
        assertEquals(MediaWaveLevels.SILENT, envelope.snapshot());
        envelope.step(10_000);
        float first = envelope.at(2);
        assertTrue(first > 0 && first < SOUND.at(2) * .25f);
        envelope.step(34);
        assertTrue(envelope.at(2) > first && envelope.at(2) < SOUND.at(2));
    }

    @Test public void captureSuspensionHoldsTheDisplayedFrameUntilFreshData() {
        var envelope = new MediaWaveEnvelope();
        envelope.sample(SOUND);
        envelope.step(34);
        MediaWaveLevels shown = envelope.snapshot();

        envelope.suspend();
        assertFalse(envelope.step(10_000));
        envelope.captureStarting();
        envelope.sample(MediaWaveLevels.SILENT);
        assertFalse(envelope.moving());
        assertEquals(shown, envelope.snapshot());

        // A second card opening cancels this capture before it reads again.
        envelope.suspend();
        envelope.captureStarting();
        envelope.sample(MediaWaveLevels.SILENT);
        assertFalse(envelope.moving());
        assertEquals(shown, envelope.snapshot());

        var next = new MediaWaveLevels(.4f, .1f, .7f, .1f, .7f, .3f);
        envelope.sample(next);
        assertEquals(shown, envelope.snapshot());
        envelope.step(34);
        for (int i = 0; i < MediaWaveLevels.COUNT; i++) {
            assertTrue(envelope.at(i) > Math.min(shown.at(i), next.at(i)));
            assertTrue(envelope.at(i) < Math.max(shown.at(i), next.at(i)));
        }
    }

    @Test public void quietPlaybackAndARealPauseCanStillSettleAfterSuspension() {
        var envelope = new MediaWaveEnvelope();
        envelope.sample(SOUND);
        envelope.step(34);
        envelope.captureStarting();
        envelope.sample(MediaWaveLevels.SILENT);
        envelope.suspend();
        envelope.sample(MediaWaveLevels.SILENT);
        assertTrue(envelope.moving());
        envelope.step(34);

        envelope.pause(false);
        envelope.suspend();
        envelope.pause(false);
        for (int i = 0; i < 40; i++) envelope.step(34);
        assertEquals(MediaWaveLevels.SILENT, envelope.snapshot());
    }
}
