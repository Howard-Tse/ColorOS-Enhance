package dev.lsposed.fluidcloud;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaWaveCaptureTest {
    private static final MediaWaveCapture.Request A=new MediaWaveCapture.Request(10352,77,1);
    private static final MediaWaveCapture.Request B=new MediaWaveCapture.Request(10352,88,2);
    private static final class Clock implements MediaWaveCapture.Scheduler {
        final ArrayList<Runnable> tasks=new ArrayList<>();final ArrayList<Long> delays=new ArrayList<>();
        long time;
        public long now(){return time;}
        public void post(Runnable action,long delay){tasks.add(action);delays.add(delay);}
        public void remove(Runnable action){int i=tasks.indexOf(action);if(i>=0){tasks.remove(i);delays.remove(i);}}
        void next(){delays.removeFirst();tasks.removeFirst().run();}
        void immediate(){assertEquals(0L,delays.removeLast().longValue());tasks.removeLast().run();}
    }
    private static final class Backend implements MediaWaveCapture.Backend {
        boolean safe=true,readable=true,unsafe,effectConflict,effectBusy,outputMix;int checks,opens,closes,reads,notReady,transientReads,warmupReads;Runnable duringCheck=()->{},duringOpen=()->{};
        final List<String> events=new ArrayList<>();
        boolean failCopy, sessionCopy;
        public boolean safe(MediaWaveCapture.Request request){checks++;duringCheck.run();return safe;}
        public MediaWaveCapture.Route route(MediaWaveCapture.Request request)throws Exception{
            if(effectConflict){checks++;return MediaWaveCapture.Route.EFFECT_CONFLICT;}
            if(effectBusy){checks++;return MediaWaveCapture.Route.EFFECT_BUSY;}
            if(outputMix){checks++;return MediaWaveCapture.Route.SAFE_OUTPUT_MIX;}
            if(unsafe){checks++;duringCheck.run();return MediaWaveCapture.Route.UNSAFE;}
            return MediaWaveCapture.Backend.super.route(request);
        }
        public MediaWaveCapture.Source open(MediaWaveCapture.Request request)throws MediaWaveCapture.NotReady{
            if(notReady-->0)throw new MediaWaveCapture.NotReady(new RuntimeException());
            opens++;events.add("open"+request.session());duringOpen.run();
            return new MediaWaveCapture.Source(){
                private boolean filling;
                public boolean sessionCopy(){return sessionCopy;}
                public MediaWaveLevels read()throws Exception{
                    reads++;
                    if(failCopy){failCopy=false;throw new MediaWaveCapture.CopyFailed("PCM read status=-3");}
                    filling=warmupReads-->0;
                    if(transientReads-->0)throw new MediaWaveCapture.NotReady("temporary");
                    if(!readable)throw new IllegalStateException();
                    return MediaWaveLevels.SILENT;
                }
                public boolean buffering(){return filling;}
                public void close(){closes++;events.add("close");}
            };
        }
    }
    private static final class Fixture {
        final Clock clock=new Clock();final Backend backend=new Backend();int outputs,fallbacks;
        final MediaWaveCapture capture=new MediaWaveCapture(clock,backend,(ticket,levels)->outputs++,(ticket,reason)->fallbacks++);
    }
    private static final MediaWaveCapture.Request SINGLE = new MediaWaveCapture.Request(
            10352,77,39,1,true,false,MediaWaveOutput.SPEAKER,false,true);
    private static final MediaWaveCapture.Request SPATIAL = new MediaWaveCapture.Request(
            10352,77,39,1,true,false,MediaWaveOutput.BLUETOOTH,true,true,0,null,true);

    @Test public void spatialReadFailureStopsWithoutOpeningAnyFallbackAndMixerCanResumeOnSamePort() {
        var f = new Fixture();
        f.backend.sessionCopy = true;
        f.capture.request(SPATIAL);
        f.clock.next();
        f.backend.failCopy = true;
        f.clock.next();
        assertEquals(List.of("open77","close"),f.backend.events);
        assertEquals(1,f.backend.checks);
        assertEquals(1,f.fallbacks);
        assertTrue(f.clock.tasks.isEmpty());
        var mixer = new MediaWaveCapture.Request(10352,77,39,1,false,false,MediaWaveOutput.BLUETOOTH,true,true);
        assertNotEquals(mixer,SPATIAL);
        var copies = new AndroidMediaWaveBackend.CopyAttempts();
        copies.failed(SPATIAL,77);
        assertFalse(copies.select(SPATIAL,77));
        assertTrue(copies.select(mixer,77));
        f.capture.request(mixer);
        f.clock.next();
        assertEquals(2,f.outputs);
        assertEquals(2,f.backend.opens);
    }

    @Test public void spatialCannotPromoteAGroupCopyOrFallBackToTheOutputMix() {
        var group = new MediaWaveCapture.Request(10352,77,39,0,false,false,MediaWaveOutput.BLUETOOTH,true,
                true,0,MediaWaveTracksTest.group(77,77).group());
        assertFalse(group.sameCopyScope(SPATIAL));
        assertFalse(SPATIAL.sameCopyScope(group));
        var f = new Fixture();
        f.backend.outputMix = true;
        f.capture.request(SPATIAL);
        f.clock.next();
        assertEquals(0,f.backend.opens);
        assertEquals(1,f.fallbacks);
        assertTrue(f.clock.tasks.isEmpty());
    }

    @Test public void steadySingleTrackDoesNotPollRoutesOrAddWorkAtAnyInterval() {
        for (int interval : new int[]{20,80,1000}) {
            var f = new Fixture();
            f.backend.sessionCopy = true;
            f.capture.interval(interval);
            f.capture.request(SINGLE);
            for (int i=0; i<1000; i++) {
                f.clock.next();
                assertEquals(List.of((long)interval),f.clock.delays);
                f.clock.time += interval;
            }
            assertEquals(1, f.backend.checks);
            assertEquals(1, f.backend.opens);
            assertEquals(1000, f.backend.reads);
            assertEquals(1000, f.outputs);
            f.capture.request(null);
            f.clock.immediate();
            assertEquals(1, f.backend.closes);
            assertTrue(f.clock.tasks.isEmpty());
        }
    }

    @Test public void trackCountChangesRecheckButReuseTheSameScopedCopy() {
        var f = new Fixture();
        f.backend.sessionCopy = true;
        for (var request : List.of(SINGLE, MediaWaveTracksTest.group(77,77), SINGLE)) {
            f.capture.request(request);
            f.clock.immediate();
            assertEquals(1, f.clock.tasks.size());
        }
        assertEquals(3, f.backend.checks);
        assertEquals(3, f.outputs);
        assertEquals(List.of("open77"), f.backend.events);
        f.capture.request(MediaWaveTracksTest.group(77,88));
        f.clock.immediate();
        f.capture.request(SINGLE);
        f.clock.immediate();
        assertEquals(List.of("open77","close","open77","close","open77"), f.backend.events);
    }

    @Test public void privateEffectsAndUnverifiedCopiesAreNeverCarriedIntoAGroup() {
        var f = new Fixture();
        f.capture.request(SINGLE);
        f.clock.next();
        f.capture.request(MediaWaveTracksTest.group(77,77));
        f.clock.immediate();
        assertEquals(List.of("open77","close","open77"), f.backend.events);
        f.backend.sessionCopy = true;
        f.backend.unsafe = true;
        f.capture.request(SINGLE);
        f.clock.immediate();
        assertEquals(2, f.backend.closes);
        assertEquals(2, f.outputs);
        assertEquals(List.of(180L), f.clock.delays);
        f.capture.request(null);
        f.clock.immediate();
        assertTrue(f.clock.tasks.isEmpty());
    }

    @Test public void cancellationDuringGroupRecheckClosesTheHeldSourceAndDropsOldLevels() {
        var f = new Fixture();
        f.backend.sessionCopy = true;
        f.capture.request(SINGLE);
        f.clock.next();
        f.backend.duringCheck = () -> f.capture.request(null);
        f.capture.request(MediaWaveTracksTest.group(77,77));
        f.clock.immediate();
        f.clock.next();
        assertEquals(1, f.outputs);
        assertEquals(List.of("open77","close"),f.backend.events);
        assertTrue(f.clock.tasks.isEmpty());
    }

    @Test public void aQueuedHideOrAnOutputChangeForcesFreshAcquisitionEvenWithTheSameSession() {
        for (boolean hide : new boolean[]{true, false}) {
            var f = new Fixture();
            f.backend.sessionCopy = true;
            f.capture.request(MediaWaveTracksTest.group(77,77));
            f.clock.next();
            if (hide) f.capture.request(null);
            f.capture.request(hide ? SINGLE : new MediaWaveCapture.Request(
                    10352,77,45,1,false,false,MediaWaveOutput.WIRED,false,true));
            f.clock.immediate();
            if (hide) f.clock.next();
            assertEquals(List.of("open77","close","open77"), f.backend.events);
            assertEquals(2, f.outputs);
            assertEquals(1, f.clock.tasks.size());
        }
    }

    @Test public void groupCopyFailureDoesNotFallThroughToAnEffectOrRetryIndefinitely() {
        var f = new Fixture();
        f.backend.failCopy = true;
        f.capture.request(MediaWaveTracksTest.group(77,88));
        f.clock.next();
        assertTrue(f.clock.tasks.isEmpty());
        assertEquals(1, f.fallbacks);
        assertEquals(0, f.outputs);
        assertEquals(List.of("open77","close"), f.backend.events);
        f.capture.request(SINGLE);
        f.clock.next();
        assertEquals(1, f.outputs);
        assertEquals(2, f.backend.opens);
        f.backend.outputMix = true;
        f.capture.request(MediaWaveTracksTest.group(77,99));
        f.clock.immediate();
        assertEquals(2, f.fallbacks);
        assertEquals(2, f.backend.opens);
        assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void failedCopyClosesThenRechecksEvenAfterTheStartupBudgetWasUsed(){
        var f=new Fixture();
        f.backend.notReady=5;
        f.capture.request(A);
        for(int i=0;i<6;i++)f.clock.next();
        assertEquals(1,f.outputs);
        f.backend.failCopy=true;
        f.clock.next();
        assertEquals(List.of("open77","close"),f.backend.events);
        assertEquals(List.of(0L),f.clock.delays);
        f.backend.duringCheck=()->assertEquals(1,f.backend.closes);
        f.clock.next();
        assertEquals(7,f.backend.checks);
        assertEquals(List.of("open77","close","open77"),f.backend.events);
        assertEquals(2,f.outputs);
        assertEquals(0,f.fallbacks);
    }
    @Test public void copyFailureCannotBypassEffectProtectionOrEnableOutputMix(){
        var f=new Fixture();
        f.backend.failCopy=true;
        f.capture.request(A);f.clock.next();
        f.backend.outputMix=true;
        f.clock.next();
        assertEquals(1,f.fallbacks);
        assertEquals(List.of("open77","close"),f.backend.events);
        assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void switchingSessionCancelsTheQueuedCopyFallback(){
        var f=new Fixture();
        f.backend.failCopy=true;
        f.capture.request(A);f.clock.next();
        f.capture.request(B);f.clock.next();f.clock.next();
        assertEquals(List.of("open77","close","open88"),f.backend.events);
        assertEquals(1,f.outputs);
    }
    @Test public void audibleTimelineWarmupKeepsOneEffectAndDoesNotPublishAnArtificialPause(){
        var f=new Fixture();f.backend.warmupReads=3;f.capture.request(A);f.clock.next();f.clock.next();f.clock.next();
        assertEquals(0,f.outputs);assertEquals(0,f.fallbacks);assertEquals(1,f.backend.opens);assertEquals(0,f.backend.closes);
        f.clock.next();assertEquals(1,f.outputs);
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();assertEquals(1,f.backend.closes);
    }
    @Test public void aNeverSettlingTimelineCannotLeaveAnUnboundedSamplingLoop(){
        var f=new Fixture();f.backend.warmupReads=100;f.capture.request(A);f.clock.next();
        f.clock.time=3501;f.clock.next();assertEquals(1,f.fallbacks);assertEquals(1,f.backend.closes);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void aTransientReadSignalsDecayOnceThenResumesPublishing() {
        var clock = new Clock();
        var backend = new Backend();
        var events = new ArrayList<String>();
        var capture = new MediaWaveCapture(clock, backend, (ticket, levels) -> events.add("sample"),
                (ticket, reason) -> events.add("fallback"), error -> fail(error.toString()),
                request -> 0, ticket -> events.add("rest"));
        capture.request(A);
        clock.next();
        assertEquals(List.of("sample"), events);
        backend.transientReads = 2;
        clock.next();
        clock.next();
        assertEquals(List.of("sample", "rest"), events);
        clock.next();
        assertEquals(List.of("sample", "rest", "sample"), events);
    }
    @Test public void cancellationDuringWarmupReleasesWithoutPublishingAnOldFrame(){
        var f=new Fixture();f.backend.warmupReads=100;f.capture.request(A);f.clock.next();
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();assertEquals(0,f.outputs);assertEquals(1,f.backend.closes);
    }
    @Test public void unknownOrUnsafeRoutesNeverOpenAnyAudioEffectAndDoNotRetryOnEachVisibilityChange(){
        var f=new Fixture();f.backend.safe=false;f.capture.request(A);while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(0,f.backend.opens);assertEquals(1,f.fallbacks);assertTrue(f.clock.tasks.isEmpty());
        f.capture.request(null);f.clock.next();f.capture.request(A);f.clock.next();
        assertEquals(6,f.backend.checks);assertEquals(0,f.backend.opens);
        f.capture.request(B);f.clock.next();assertEquals(7,f.backend.checks);
    }
    @Test public void nativeTrackBecomingReadyAfterPlaybackCallbackIsRetriedOnce(){
        var f=new Fixture();f.backend.safe=false;f.capture.request(A);f.clock.next();
        assertEquals(180,f.clock.delays.getFirst().longValue());assertEquals(0,f.backend.opens);
        f.backend.safe=true;f.clock.next();assertEquals(1,f.backend.opens);assertEquals(1,f.outputs);
    }
    @Test public void pauseDuringDelayedReadinessCheckCancelsWithoutOpeningAnEffect(){
        var f=new Fixture();f.backend.safe=false;f.capture.request(A);f.clock.next();
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(1,f.backend.checks);assertEquals(0,f.backend.opens);
    }

    @Test public void additionalDisplayDelayIsIndependentOfSamplingAndUpdatesWithoutReopening(){
        Clock clock=new Clock();Backend backend=new Backend();
        List<Long> displayed=new ArrayList<>();int[] delay={60};
        var capture=new MediaWaveCapture(clock,backend,(ticket,levels)->displayed.add(clock.now()),
                (ticket,reason)->fail(reason),error->fail(error.toString()),request->delay[0]);
        capture.request(A);clock.next();
        assertTrue(displayed.isEmpty());
        assertEquals(List.of(60L,80L),clock.delays);
        clock.time=60;clock.next();
        clock.time=80;clock.next();
        delay[0]=0;
        clock.time=140;clock.next(); // The old timing must not publish a queued frame.
        clock.time=160;clock.next();
        assertEquals(List.of(60L,160L),displayed);
        assertEquals(1,backend.opens);
    }

    @Test public void speakerPcmDeliversAtItsCompensatedTimeBetweenCaptureReads() {
        for (int extraDelay : new int[]{0, 15}) {
            var clock = new Clock();
            var engine = new MediaWavePcmSourceTest.Engine();
            engine.initialEmpty = true;
            engine.latency = 32;
            var source = new MediaWaveCapture.Backend() {
                @Override public boolean safe(MediaWaveCapture.Request request) { return true; }
                @Override public MediaWaveCapture.Source open(MediaWaveCapture.Request request) throws Exception {
                    return new MediaWavePcmSource(engine, () -> MediaWaveOptions.DEFAULTS, clock::now);
                }
            };
            List<Long> displayed = new ArrayList<>();
            var capture = new MediaWaveCapture(clock, source, (ticket, levels) -> displayed.add(clock.now()),
                    (ticket, reason) -> fail(reason), error -> fail(error.toString()), request -> extraDelay);
            capture.request(new MediaWaveCapture.Request(10352, 77, 1, 0, false, false,
                    MediaWaveOutput.SPEAKER, false, true));
            clock.next();
            assertTrue(displayed.isEmpty());
            long due = 32 + extraDelay;
            assertEquals(List.of(due, 80L), clock.delays);
            clock.time = due;
            clock.next();
            assertEquals(List.of(due), displayed);
            assertEquals(2, engine.captures); // One seed and one capture, no early polling.
            assertEquals(List.of(80L), clock.delays);
        }
    }

    @Test public void pausingOrChangingTracksCancelsDelayedLevelsBeforeTheyCanBeDrawn(){
        for(var next:new MediaWaveCapture.Request[]{null,B}){
            Clock clock=new Clock();Backend backend=new Backend();
            List<Long> displayed=new ArrayList<>();
            var capture=new MediaWaveCapture(clock,backend,(ticket,levels)->displayed.add(ticket),
                    (ticket,reason)->fail(reason),error->fail(error.toString()),request->60);
            capture.request(A);clock.next();
            long newTicket=capture.request(next);
            clock.time=60;clock.next(); // Even an old timer that runs before the worker's stop cannot publish.
            clock.time=80;clock.next(); // Old sample exits against the new generation.
            clock.next();
            if(next==null){
                assertTrue(displayed.isEmpty());
                assertTrue(clock.tasks.isEmpty());
            }else{
                clock.time=140;clock.next();
                assertEquals(List.of(newTicket),displayed);
            }
            assertEquals(1,backend.closes);
        }
    }
    @Test public void initialNoInitRecoversWithoutRequiringPauseOrAnotherCapsuleAppearance(){
        var f=new Fixture();f.backend.notReady=2;f.capture.request(A);
        f.clock.next();assertEquals(180,f.clock.delays.getFirst().longValue());
        f.clock.next();assertEquals(360,f.clock.delays.getFirst().longValue());
        f.clock.next();assertEquals(3,f.backend.checks);assertEquals(1,f.backend.opens);
        assertEquals(1,f.outputs);assertEquals(0,f.fallbacks);
    }
    @Test public void noInitHasABoundedBudgetAndDoesNotRetryAfterFailureOrDisable(){
        var f=new Fixture();f.backend.notReady=100;f.capture.request(A);
        while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(6,f.backend.checks);assertEquals(1,f.fallbacks);assertEquals(0,f.backend.opens);
        f.capture.request(null);f.clock.next();f.capture.request(A);f.clock.next();assertEquals(6,f.backend.checks);
    }
    @Test public void retryRechecksRouteSoAnOffloadHandoffNeverOpensAnEffect(){
        var f=new Fixture();f.backend.notReady=1;f.capture.request(A);f.clock.next();f.backend.safe=false;
        while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(0,f.backend.opens);assertEquals(1,f.fallbacks);
    }
    @Test public void samplingIsTwelveAndAHalfHzAndHiddenOrPausedStateReleasesWithoutAResidualTimer(){
        var f=new Fixture();f.capture.request(A);f.clock.next();
        assertEquals(1,f.outputs);assertEquals(80,f.clock.delays.getFirst().longValue());
        f.capture.request(null);f.clock.next(); // stale pending sample cannot publish
        while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(1,f.outputs);assertEquals(1,f.backend.closes);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void cancellationDuringTheNativeRouteCheckPreventsCreatingAnEffect(){
        var f=new Fixture();f.backend.duringCheck=()->f.capture.request(null);
        f.capture.request(A);f.clock.next();while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(0,f.backend.opens);assertEquals(0,f.outputs);
    }
    @Test public void cancellationDuringOpenReleasesTheNewEffectWithoutDisplayingStaleAudio(){
        var f=new Fixture();f.backend.duringOpen=()->f.capture.request(null);
        f.capture.request(A);f.clock.next();while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(1,f.backend.opens);assertEquals(1,f.backend.closes);assertEquals(0,f.outputs);
    }
    @Test public void changingMediaAlwaysClosesTheOldEffectBeforeCreatingTheNext(){
        var f=new Fixture();f.capture.request(A);f.clock.next();f.capture.request(B);
        f.clock.next();f.clock.next();
        assertEquals(List.of("open77","close","open88"),f.backend.events);assertEquals(2,f.backend.opens);
    }
    @Test public void readFailureRestoresOemOnceAndNeverLeavesACaptureLoopBehind(){
        var f=new Fixture();f.backend.readable=false;f.capture.request(A);f.clock.next();
        assertEquals(0,f.outputs);assertEquals(1,f.fallbacks);assertEquals(1,f.backend.closes);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void queuedOldRequestsCannotRestartTheEffectAfterTheSwitchWasDisabled(){
        var f=new Fixture();f.capture.request(A);f.capture.request(null);f.clock.next();f.clock.next();
        assertEquals(0,f.backend.opens);assertEquals(0,f.backend.checks);
    }
    @Test public void zeroAndGlobalSessionIdsAreNeverAccepted(){
        for(int session:new int[]{0,-1})try{new MediaWaveCapture.Request(10352,session,0);fail();}
        catch(IllegalArgumentException expected){ }
    }
    @Test public void changingCaptureIntervalKeepsOneSourceAndAppliesToTheNextTick(){
        var f=new Fixture();f.capture.interval(120);f.capture.request(A);f.clock.next();assertEquals(120,f.clock.delays.getFirst().longValue());
        f.capture.interval(40);f.clock.next();assertEquals(40,f.clock.delays.getFirst().longValue());assertEquals(1,f.backend.opens);
        f.capture.interval(Integer.MAX_VALUE);f.clock.next();assertEquals(1000,f.clock.delays.getFirst().longValue());
        f.capture.interval(-1);f.clock.next();assertEquals(20,f.clock.delays.getFirst().longValue());
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();assertEquals(1,f.backend.closes);
    }
    @Test public void unverifiedRouteDoesNotReplaceTheRendererDuringReadOnlyRecheck(){
        var f=new Fixture();f.backend.unsafe=true;f.capture.request(A);f.clock.next();
        assertEquals(0,f.backend.opens);assertEquals(0,f.backend.reads);assertEquals(1,f.backend.checks);assertEquals(0,f.fallbacks);
        assertEquals(1,f.clock.tasks.size());assertEquals(180,f.clock.delays.getFirst().longValue());
    }
    @Test public void unsafeRouteCanBecomeSafeWithoutAnotherRequestOrSwitchChange(){
        var f=new Fixture();f.backend.unsafe=true;long ticket=f.capture.request(A);f.clock.next();
        f.backend.unsafe=false;f.clock.next();
        assertEquals(ticket,f.capture.generation());assertEquals(2,f.backend.checks);assertEquals(1,f.backend.opens);
        assertEquals(1,f.outputs);assertEquals(0,f.fallbacks);
    }
    @Test public void persistentUnsafeRouteHasOnlySixReadOnlyChecksAndNoEffectOrResidualTask(){
        var f=new Fixture();f.backend.unsafe=true;f.capture.request(A);while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(6,f.backend.checks);assertEquals(0,f.backend.opens);assertEquals(0,f.backend.reads);assertEquals(0,f.backend.closes);
        assertEquals(1,f.fallbacks);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void effectConflictFallsBackWithoutPollingAndCanRecoverOnNextAcquisition(){
        var f=new Fixture();f.backend.effectConflict=true;f.capture.request(A);f.clock.next();
        assertEquals(1,f.backend.checks);assertEquals(0,f.backend.opens);assertEquals(1,f.fallbacks);
        assertTrue(f.clock.tasks.isEmpty());
        f.capture.request(null);f.clock.next();
        f.backend.effectConflict=false;f.capture.request(A);f.clock.next();
        assertEquals(2,f.backend.checks);assertEquals(1,f.backend.opens);assertEquals(1,f.outputs);
    }
    @Test public void aTransientEffectReleaseCanResumeBeforeTheRendererFallsBack(){
        var f = new Fixture();
        f.backend.effectBusy = true;
        f.capture.request(A);
        f.clock.next();
        assertEquals(0, f.fallbacks);
        assertEquals(0, f.backend.opens);
        f.backend.effectBusy = false;
        f.clock.next();
        assertEquals(1, f.outputs);
        assertEquals(0, f.fallbacks);
    }

    @Test public void releasingAnOccupiedEffectCanResumeTheSamePlayingTrack(){
        var f=new Fixture();f.backend.effectBusy=true;long ticket=f.capture.request(A);f.clock.next();f.clock.next();
        assertEquals(2,f.backend.checks);assertEquals(0,f.backend.opens);assertEquals(0,f.fallbacks);
        f.backend.effectBusy=false;f.clock.next();
        assertEquals(ticket,f.capture.generation());assertEquals(1,f.backend.opens);assertEquals(1,f.outputs);
    }
    @Test public void aBusyEffectThatNeverReleasesExhaustsTheSharedBudgetWithoutOpening(){
        var f=new Fixture();f.backend.effectBusy=true;f.capture.request(A);
        while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(6,f.backend.checks);assertEquals(0,f.backend.opens);assertEquals(1,f.fallbacks);
        f.capture.request(null);f.clock.next();f.capture.request(A);f.clock.next();
        assertEquals(6,f.backend.checks);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void outputMixNeedsConsentAndTurningItOffClosesTheExistingCapture(){
        var f=new Fixture();f.backend.outputMix=true;
        f.capture.request(A);f.clock.next();
        assertEquals(0,f.backend.opens);assertEquals(1,f.fallbacks);
        f.capture.request(new MediaWaveCapture.Request(A.uid(),A.session(),A.route(),A.player(),true));f.clock.next();
        assertEquals(1,f.backend.opens);assertEquals(1,f.outputs);
        f.capture.request(A);while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(1,f.backend.closes);assertEquals(1,f.backend.opens);assertEquals(2,f.fallbacks);
    }
    @Test public void cancellingUnsafeRecoveryPreventsEveryRemainingRouteRecheck(){
        var f=new Fixture();f.backend.unsafe=true;f.capture.request(A);f.clock.next();
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(1,f.backend.checks);assertEquals(0,f.backend.opens);assertEquals(0,f.fallbacks);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void unsafeRouteVisibilityChangesNeitherRearmItsBudgetNorClearItsFailedKey(){
        var f=new Fixture();f.backend.unsafe=true;f.capture.request(A);f.clock.next();
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();
        f.capture.request(A);f.clock.next();assertEquals(360,f.clock.delays.getFirst().longValue());
        while(!f.clock.tasks.isEmpty())f.clock.next();assertEquals(6,f.backend.checks);assertEquals(1,f.fallbacks);
        f.capture.request(null);f.clock.next();f.backend.unsafe=false;f.capture.request(A);f.clock.next();
        assertEquals(6,f.backend.checks);assertEquals(0,f.backend.opens);assertEquals(2,f.fallbacks);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void unsafeRouteAndTransientReadsShareOneFiniteRecoveryBudget(){
        var f=new Fixture();f.backend.unsafe=true;f.capture.request(A);f.clock.next();
        f.backend.unsafe=false;f.backend.transientReads=100;f.clock.next();
        assertEquals(360,f.clock.delays.getFirst().longValue());
        while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(6,f.backend.checks);assertEquals(5,f.backend.opens);assertEquals(5,f.backend.closes);
        assertEquals(0,f.outputs);assertEquals(1,f.fallbacks);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void recoveredUnsafeRouteCanRestoreOemAgainIfItsLaterReadFails(){
        var f=new Fixture();f.backend.unsafe=true;f.capture.request(A);f.clock.next();
        f.backend.unsafe=false;f.clock.next();assertEquals(1,f.outputs);assertEquals(0,f.fallbacks);
        f.backend.readable=false;f.clock.next();
        assertEquals(1,f.backend.closes);assertEquals(1,f.fallbacks);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void replacingAnUnsafeRequestCannotOpenItsOldPendingRoute(){
        var f=new Fixture();f.backend.unsafe=true;f.capture.request(A);f.clock.next();
        f.backend.unsafe=false;f.capture.request(B);f.clock.next();f.clock.next();
        assertEquals(2,f.backend.checks);assertEquals(List.of("open88"),f.backend.events);assertEquals(1,f.outputs);
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(1,f.backend.closes);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void replacementAudioTrackInTheSameSessionCanRecoverFromAnOldFailedKey(){
        var f=new Fixture();f.backend.notReady=100;f.capture.request(A);while(!f.clock.tasks.isEmpty())f.clock.next();
        f.backend.notReady=0;
        f.capture.request(new MediaWaveCapture.Request(A.uid(),A.session(),A.route(),99));f.clock.next();
        assertEquals(1,f.backend.opens);assertEquals(1,f.outputs);
    }
    @Test public void transientReadsCloseAndRecheckTheRouteBeforeRecoveringWithoutOemFallback(){
        var f=new Fixture();f.backend.transientReads=2;f.capture.request(A);f.clock.next();f.clock.next();f.clock.next();
        assertEquals(3,f.backend.opens);assertEquals(2,f.backend.closes);assertEquals(3,f.backend.checks);
        assertEquals(1,f.outputs);assertEquals(0,f.fallbacks);
    }
    @Test public void repeatedDisabledSourcesHaveOneFiniteBudgetAndNeverKeepAnIdleRetryLoop(){
        var f=new Fixture();f.backend.transientReads=100;f.capture.request(A);while(!f.clock.tasks.isEmpty())f.clock.next();
        assertEquals(6,f.backend.opens);assertEquals(6,f.backend.closes);assertEquals(1,f.fallbacks);assertEquals(0,f.outputs);
        f.capture.request(null);f.clock.next();f.capture.request(A);f.clock.next();
        assertEquals(6,f.backend.opens);assertTrue(f.clock.tasks.isEmpty());
    }
    @Test public void hideDuringTransientRecoveryCancelsThePendingAcquire(){
        var f=new Fixture();f.backend.transientReads=1;f.capture.request(A);f.clock.next();
        f.capture.request(null);while(!f.clock.tasks.isEmpty())f.clock.next();assertEquals(1,f.backend.opens);assertEquals(1,f.backend.closes);
    }
    @Test public void longHealthyPlaybackRearmsRecoveryButShortRepeatedFailuresDoNot(){
        var f=new Fixture();f.backend.notReady=5;f.capture.request(A);
        for(int i=0;i<6;i++)f.clock.next();assertEquals(1,f.outputs);
        f.clock.time=60001;f.clock.next();assertEquals(2,f.outputs);
        f.backend.transientReads=1;f.clock.next();assertEquals(180,f.clock.delays.getFirst().longValue());
        f.clock.next();assertEquals(3,f.outputs);assertEquals(0,f.fallbacks);
    }
}
