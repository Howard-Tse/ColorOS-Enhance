package dev.lsposed.fluidcloud;

import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class AudioFlingerWaveRouteTest {
    @Test public void sessionZeroOnlyPermitsTheScopedPlaybackCopyForAnOrdinaryUniqueTrack() {
        var request = new MediaWaveCapture.Request(10352, 0, 1, 0, true, false,
                MediaWaveOutput.SPEAKER, false, true);
        assertFalse(request.allowOutputMix());
        assertTrue(AndroidMediaWaveLoopback.eligible(request));
        assertThrows(IllegalArgumentException.class, () -> new MediaWaveCapture.Request(10352, 0, 1));
        String zero = ROW.replace("3673", "0");
        assertEquals(MediaWaveCapture.Route.SAFE, AudioFlingerWaveRoute.assessForScopedCopy(HEADER + zero, 10352, false).route());
        assertEquals(3673, AudioFlingerWaveRoute.assessForScopedCopy(HEADER + ROW, 10352, false).matchedSession());
        assertEquals(MediaWaveCapture.Route.WAIT,
                AudioFlingerWaveRoute.assessForScopedCopy(HEADER + ROW + zero, 10352, false).route());
        assertEquals(MediaWaveCapture.Route.WAIT,
                AudioFlingerWaveRoute.assessForScopedCopy(HEADER + zero + zero, 10352, false).route());
        assertEquals(MediaWaveCapture.Route.UNSAFE,
                AudioFlingerWaveRoute.assessForScopedCopy(HEADER.replace("MIXER", "OFFLOAD") + zero, 10352, false).route());
    }
    @Test public void captureRateBelongsToTheVerifiedOutputNotTheResampledTrackOrAnotherThread(){
        String rateHeader=HEADER.replace("  1 Tracks", " Sample rate: 48000 Hz\n  1 Tracks");
        assertEquals(48000,assess(rateHeader+ROW,10352,3673).samplingRateHz());
        assertEquals(0,assess(HEADER+ROW,10352,3673).samplingRateHz());
        assertEquals(0,assess(rateHeader.replace("48000","invalid")+ROW,10352,3673).samplingRateHz());
        assertEquals(0,assess(rateHeader.replace("MIXER","OFFLOAD")+ROW,10352,3673).samplingRateHz());
        String other=rateHeader.replace("48000","96000").replace("AudioOut_15","AudioOut_20");
        assertEquals(48000,assess(other+ROW.replace("3673","3674")+rateHeader+ROW,10352,3673).samplingRateHz());
    }
    @Test public void sessionlessAAudioCanCopyExactlyOneVerifiedFastPcmTrack() {
        String header = HEADER.replace(STREAM, " AudioStreamOut: 0x456 flags 0x4 (AUDIO_OUTPUT_FLAG_FAST)\n"
                + " Sample rate: 48000 Hz\n");
        String fast = " F1 " + ROW.trim().replace("00000001", "00000005").replace("44100", "48000") + "\n";
        var result = AudioFlingerWaveRoute.assessForScopedCopy(header + fast, 10352, false);
        assertEquals(MediaWaveCapture.Route.SAFE, result.route());
        assertEquals(3673, result.matchedSession());
        assertEquals(48000, result.samplingRateHz());
        assertEquals(MediaWaveCapture.Route.UNSAFE, inspect(header + fast, 10352, 3673));
        assertEquals(MediaWaveCapture.Route.WAIT,
                AudioFlingerWaveRoute.assessForScopedCopy(header + fast + fast.replace("3673", "3674"), 10352, false).route());
        for (String unsupported : new String[]{
                header.replace("MIXER", "DIRECT") + fast,
                header.replace("flags 0x4", "flags 0x5") + fast,
                header + fast.replace("false false 10", "true false 10"),
                header.replace("48000", "16000") + fast}) {
            assertEquals(MediaWaveCapture.Route.UNSAFE,
                    AudioFlingerWaveRoute.assessForScopedCopy(unsupported, 10352, false).route());
        }
    }
    private static final String STREAM=" AudioStreamOut: 0x456 flags 0x8 (AUDIO_OUTPUT_FLAG_DEEP_BUFFER)\n";
    private static final String HEADER="Output thread 0x123, name AudioOut_15, tid 10, type 0 (MIXER):\n"+STREAM+"  1 Tracks of which 1 are active\n"
            +" Type Id Active Client(pid/uid) Session Port Id S Flags Format Chn mask SRate ST Usg CT G db L dB R dB VS dB PortVol dB PortMuted Server FrmCnt FrmRdy F Underruns Flushed BitPerfect InternalMute Latency\n";
    private static final String ROW=" 1245 yes 100/ 10352 3673 1311 A 0x000 00000001 00000003 44100 3 1 2 0 0 0 0 0 false 00000000 2058 0 f 0 0 false false 10\n";
    private static final String JDSP = "f98765f4-c321-5de6-9a45-123459495ab2";
    private static final String VISUALIZER = "e46b26a0-dddd-11db-8afd-0002a5d5c51b";
    private static final String DYNAMICS = "7261676f-6d75-7369-6364-28e2fd3ac39e";
    private static final String VOLUME = "09e8ede0-ddde-11db-b4f6-0002a5d5c51b";
    private static final String OPLUS_AUDIO_X = "41f6c0f4-5d8f-11ec-bf63-0242ac130002";

    private static String mixer(String devices) {
        return HEADER.replace(STREAM,devices+"  Sample rate: 48000 Hz\n"+STREAM)+ROW+"  0 Effect Chains\n";
    }
    private static final String SECOND = ROW.replace("1245 yes", "1246 yes").replace("1311 A", "1312 A");
    private static final String OTHER_SESSION = SECOND.replace("3673", "3674");
    private static final String EMPTY_EFFECTS = "  0 Effect Chains\n";
    private static final String TWO = HEADER.replace("1 Tracks of which 1", "2 Tracks of which 2");
    private static final String A2DP = "  Output devices: 0x80 (AUDIO_DEVICE_OUT_BLUETOOTH_A2DP)\n";
    private static final String SPATIAL = mixer(A2DP)
            .replace("type 0 (MIXER)", "type 7 (SPATIALIZER)")
            .replace("0x8 (AUDIO_OUTPUT_FLAG_DEEP_BUFFER)", "0x40000 (AUDIO_OUTPUT_FLAG_SPATIALIZER)")
            .replace(EMPTY_EFFECTS, "  1 Effect Chains\n    1 effects for session -1\n");

    private static MediaWaveCapture.Request spatial(MediaWaveOutput output, boolean a2dp) {
        return new MediaWaveCapture.Request(10352,3673,1,22,true,false,output,a2dp,true,7,null,true);
    }

    private static String readSnapshot(String dump, int chunkSize) throws MediaWaveCapture.NotReady {
        var result = new AndroidMediaWaveBackend.Snapshot();
        byte[] input = dump.getBytes(StandardCharsets.UTF_8);
        byte[] chunk = new byte[chunkSize];
        for (int offset = 0; offset < input.length; offset += chunkSize) {
            int length = Math.min(chunkSize, input.length - offset);
            System.arraycopy(input, offset, chunk, 0, length);
            result.append(chunk, length);
        }
        return result.toString(StandardCharsets.UTF_8);
    }

    private static final String LOCAL_LOG = "  Local log:\n       Type     Id Active Client(pid/uid) Session\n";
    private static final String HISTORY = "   01-02 03:04:05.678 old track " + ROW;

    @Test public void largeLocalLogsDoNotHideTheSpatialOutputOrLaterConflicts() throws Exception {
        var request = spatial(MediaWaveOutput.UNKNOWN,false);
        String history = LOCAL_LOG + HISTORY.repeat(2000);
        String live = readSnapshot(history + SPATIAL, 4096);
        assertEquals(LOCAL_LOG + SPATIAL, live);
        assertEquals(MediaWaveCapture.Route.SAFE, AudioFlingerWaveRoute.assess(live,request).route());
        String second = HEADER + OTHER_SESSION + EMPTY_EFFECTS;
        String conflict = readSnapshot(SPATIAL + history + second, 101);
        assertEquals(SPATIAL + LOCAL_LOG + second, conflict);
        assertFalse(AudioFlingerWaveRoute.assess(conflict,request).route().canOpen());
        String blocked = SPATIAL.replace("1 Effect Chains","2 Effect Chains") + chain(3673, JDSP, true, false, 1);
        assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,
                AudioFlingerWaveRoute.assess(readSnapshot(history + blocked, 4096),request).route());
    }

    @Test public void onlyCompleteDatedLocalLogRowsAreSkippedAcrossPipeReads() throws Exception {
        String tail = "Wakelock abnormal log:\n" + HISTORY + "Orphan Effect Chains\n音频";
        String incomplete = HISTORY.trim();
        String input = HISTORY + LOCAL_LOG + HISTORY + tail + "\n  Local log:\r\n" + HISTORY + incomplete;
        String expected = HISTORY + LOCAL_LOG + tail + "\n  Local log:\r\n" + incomplete;
        for (int chunkSize : new int[]{1, 19, 4096})
            assertEquals(expected, readSnapshot(input, chunkSize));
    }

    @Test public void unknownOrUnboundedDataCannotAuthorizeEvenAnInitiallySafeRoute() {
        assertThrows(MediaWaveCapture.NotReady.class,
                () -> readSnapshot(SPATIAL + LOCAL_LOG + "x".repeat(256 * 1024), 4096));
        assertThrows(MediaWaveCapture.NotReady.class,
                () -> readSnapshot(SPATIAL + LOCAL_LOG + HISTORY.repeat(8000), 4096));
    }

    @Test public void spatialCopyRequiresAgreementWithTheLiveBluetoothThreadAndKeepsItsScope() {
        for (var request : new MediaWaveCapture.Request[]{spatial(MediaWaveOutput.BLUETOOTH,true),
                spatial(MediaWaveOutput.UNKNOWN,false)}) {
            var result = AudioFlingerWaveRoute.assess(SPATIAL,request);
            assertEquals(MediaWaveCapture.Route.SAFE,result.route());
            assertEquals(48000,result.samplingRateHz());
            assertEquals(request.session(),result.matchedSession());
            var resolved = result.resolve(request);
            assertEquals(MediaWaveOutput.BLUETOOTH,resolved.output());
            assertTrue(resolved.routedToA2dp());
            assertTrue(resolved.spatialized());
            assertTrue(resolved.requiresSessionCopy());
            assertTrue(AndroidMediaWaveLoopback.eligible(resolved));
            assertFalse(resolved.allowOutputMix());
            assertEquals(request.uid(),resolved.uid());
            assertEquals(request.session(),resolved.session());
            assertEquals(request.revision(),resolved.revision());
            assertFalse(AudioFlingerWaveRoute.assess(mixer(A2DP),request).route().canOpen());
        }
        var regular = new MediaWaveCapture.Request(10352,3673,1,22,true,false,MediaWaveOutput.BLUETOOTH,true,true,7);
        assertFalse(AudioFlingerWaveRoute.assess(SPATIAL,regular).route().canOpen());
        assertTrue(AudioFlingerWaveRoute.assess(mixer(A2DP),regular).route().canOpen());
        assertFalse(AudioFlingerWaveRoute.assessForScopedCopy(SPATIAL,10352,true).route().canOpen());
    }

    @Test public void spatialNeverInfersPermissionOrUsesAnIncompatiblePlaybackMode() {
        for (var blocked : new MediaWaveCapture.Request[]{
                spatial(MediaWaveOutput.BLUETOOTH,false), spatial(MediaWaveOutput.SPEAKER,false),
                spatial(MediaWaveOutput.WIRED,true),
                new MediaWaveCapture.Request(10352,3673,1,22,true,true,MediaWaveOutput.BLUETOOTH,true,true,7,null,true),
                new MediaWaveCapture.Request(10352,3673,1,22,true,false,MediaWaveOutput.BLUETOOTH,true,false,7,null,true),
                new MediaWaveCapture.Request(10352,0,1,22,true,false,MediaWaveOutput.BLUETOOTH,true,true,7,null,true),
                MediaWaveTracksTest.group(3673,3674)}) {
            assertFalse(AudioFlingerWaveRoute.assess(SPATIAL,blocked).route().canOpen());
        }
        var request = spatial(MediaWaveOutput.BLUETOOTH,true);
        for (String unsafe : new String[]{ SPATIAL.replace(A2DP,""), SPATIAL.replace(A2DP,A2DP+A2DP),
                SPATIAL.replace("BLUETOOTH_A2DP","BLE_HEADSET"), SPATIAL.replace("BLUETOOTH_A2DP","SPEAKER"),
                SPATIAL.replace("48000","96000"), SPATIAL.replace("48000","unknown"),
                SPATIAL.replace("0x40000","0x40008"), SPATIAL.replace("0x40000","0x8"),
                SPATIAL.replace("SPATIALIZER","OFFLOAD"), SPATIAL.replace("SPATIALIZER","DIRECT"),
                SPATIAL.replace(ROW,ROW+SECOND), SPATIAL.replace(ROW,ROW+OTHER_SESSION),
                SPATIAL.replace("3673","3674"), SPATIAL.replace("1245 yes","F1 1245 yes"),
                SPATIAL.replace("false false 10","true false 10"), SPATIAL.replace("00000001","08000000"),
                SPATIAL.replace("0x000","0x004"), SPATIAL.replace("1311 A","1311 S"),
                SPATIAL.replace("1 Effect Chains","2 Effect Chains") }) {
            assertFalse(unsafe,AudioFlingerWaveRoute.assess(unsafe,request).route().canOpen());
        }
        assertTrue(AudioFlingerWaveRoute.assess(SPATIAL.replace(ROW,ROW+OTHER_SESSION.replace("yes","no")),request)
                .route().canOpen());
    }

    @Test public void spatialRespectsEffectConflictsEvenWhenMixCompatibilityIsSelected() {
        var request = spatial(MediaWaveOutput.BLUETOOTH,true);
        for (int session : new int[]{0,3673}) {
            String dump = SPATIAL.replace("1 Effect Chains","2 Effect Chains") + chain(session,JDSP,true,false,1);
            assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,AudioFlingerWaveRoute.assess(dump,request).route());
        }
    }

    @Test public void groupRequiresDistinctNativeTracksMatchingEverySessionOnOneMixer() {
        var shared = MediaWaveTracksTest.group(3673, 3673);
        var merged = MediaWaveTracksTest.group(3673, 3674);
        String sharedDump = TWO + ROW + SECOND + EMPTY_EFFECTS;
        String mergedDump = TWO + OTHER_SESSION + ROW + EMPTY_EFFECTS;
        assertEquals(MediaWaveCapture.Route.SAFE, AudioFlingerWaveRoute.assess(sharedDump, shared).route());
        assertEquals(MediaWaveCapture.Route.SAFE, AudioFlingerWaveRoute.assess(mergedDump, merged).route());
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.assess(sharedDump, merged).route());
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.assess(mergedDump, shared).route());
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.assess(TWO+ROW+ROW+EMPTY_EFFECTS, shared).route());
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.assess(HEADER+ROW+EMPTY_EFFECTS, merged).route());
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.assess(
                HEADER+ROW+EMPTY_EFFECTS+HEADER+OTHER_SESSION+EMPTY_EFFECTS, merged).route());
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.assess(
                TWO+ROW+OTHER_SESSION.replace("10352","10353")+EMPTY_EFFECTS, merged).route());
        assertEquals(MediaWaveCapture.Route.SAFE, AudioFlingerWaveRoute.assess(
                TWO+ROW.replace("10352","10353")+ROW+OTHER_SESSION+EMPTY_EFFECTS, merged).route());
        assertEquals(MediaWaveCapture.Route.WAIT, inspect(sharedDump, 10352, 3673));
    }

    @Test public void noUnsafeTrackOrUnverifiedSinkCanHideBehindASafeMember() {
        var group = MediaWaveTracksTest.group(3673, 3674);
        for (String bad : new String[] { OTHER_SESSION.replace("false false 10", "true false 10"),
                OTHER_SESSION.replace("00000001", "08000000"), OTHER_SESSION.replace("1312 A", "1312 S"),
                OTHER_SESSION.replace("1246 yes", "1246 no"), OTHER_SESSION.replace("3674", "0") }) {
            assertFalse(AudioFlingerWaveRoute.assess(TWO+ROW+bad+EMPTY_EFFECTS,group).route().canOpen());
        }
        for (String type : new String[]{"OFFLOAD","DIRECT","MMAP_PLAYBACK","SPATIALIZER"}) {
            assertEquals(MediaWaveCapture.Route.UNSAFE, AudioFlingerWaveRoute.assess(
                    TWO.replace("MIXER", type)+ROW+OTHER_SESSION+EMPTY_EFFECTS, group).route());
        }
        var missing = new MediaWaveCapture.Request(10352,3673,1,0,false,false,MediaWaveOutput.UNKNOWN,
                false,true,7,group.group());
        String usb = mixer("  Output devices: 0x4000 (AUDIO_DEVICE_OUT_USB_DEVICE)\n").replace(ROW, ROW+OTHER_SESSION);
        var approved = AudioFlingerWaveRoute.assess(usb, missing);
        assertEquals(MediaWaveCapture.Route.SAFE,approved.route());
        assertEquals(MediaWaveOutput.WIRED,approved.resolve(missing).output());
        assertEquals(group.group(), approved.resolve(missing).group());
        assertEquals(MediaWaveCapture.Route.WAIT,AudioFlingerWaveRoute.assess(usb,group).route());
        assertEquals(MediaWaveCapture.Route.WAIT,AudioFlingerWaveRoute.assess(TWO+ROW+OTHER_SESSION+EMPTY_EFFECTS,missing).route());
    }

    @Test public void theSecondSessionsEffectsAreCheckedAndNeverEnableAnOutputMix() {
        var normal = MediaWaveTracksTest.group(3673,3674);
        var compatible = new MediaWaveCapture.Request(10352,3673,39,0,true,false,MediaWaveOutput.SPEAKER,
                false,true,0,new MediaWaveTracks(normal.group().tracks(),true));
        String dump = TWO+ROW+OTHER_SESSION+"  1 Effect Chains\n";
        String session = dump + chain(3674, JDSP, true, false, 1);
        assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT, AudioFlingerWaveRoute.assess(session,normal).route());
        assertEquals(MediaWaveCapture.Route.SAFE, AudioFlingerWaveRoute.assess(session,compatible).route());
        assertFalse(compatible.allowOutputMix());
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.assess(dump,compatible).route());
        assertEquals(MediaWaveCapture.Route.EFFECT_BUSY, AudioFlingerWaveRoute.assess(
                dump + chain(3674,VISUALIZER,true,false,1),compatible).route());
    }
    @Test public void emptyPlaybackPortsUseOnlyTheMatchingTracksSingleMixerSink(){
        var request=new MediaWaveCapture.Request(10352,3673,1,22,false,false,MediaWaveOutput.UNKNOWN,false,true,7);
        String speaker=mixer("  Output devices: 0x2 (AUDIO_DEVICE_OUT_SPEAKER)\n");
        String usb=mixer("  Output devices: 0x4000 (AUDIO_DEVICE_OUT_USB_DEVICE)\n");
        var match=AudioFlingerWaveRoute.assess(speaker+usb.replace("3673","3674"),request);
        assertEquals(MediaWaveCapture.Route.SAFE,match.route());
        var selected=match.resolve(request);
        assertEquals(MediaWaveOutput.SPEAKER,selected.output());
        assertTrue(AndroidMediaWaveLoopback.eligible(selected));
        assertEquals(request.session(),selected.session());
        assertEquals(request.revision(),selected.revision());
        assertEquals(request.player(),selected.player());
        assertFalse(selected.allowOutputMix());
        assertEquals(MediaWaveOutput.WIRED,AudioFlingerWaveRoute.assess(usb,request).resolve(request).output());
        for(String dev:new String[]{"USB_HEADSET","WIRED_HEADSET","WIRED_HEADPHONE"}){
            var wired=AudioFlingerWaveRoute.assess(usb.replace("USB_DEVICE",dev),request).resolve(request);
            assertEquals(MediaWaveOutput.WIRED,wired.output());
            assertTrue(AndroidMediaWaveLoopback.eligible(wired));
        }
        var blocked=new MediaWaveCapture.Request(10352,3673,1,22,false,false,MediaWaveOutput.UNKNOWN,false,false);
        assertFalse(AndroidMediaWaveLoopback.eligible(AudioFlingerWaveRoute.assess(speaker,blocked).resolve(blocked)));
        var legacy=new MediaWaveCapture.Request(10352,3673,1,22,false,true,MediaWaveOutput.UNKNOWN,false,true);
        assertFalse(AndroidMediaWaveLoopback.eligible(AudioFlingerWaveRoute.assess(speaker,legacy).resolve(legacy)));
    }
    @Test public void onlyAnExplicitSingleA2dpSinkCanSupplyMissingBluetoothPorts(){
        var request=new MediaWaveCapture.Request(10352,3673,1,0,false,false,MediaWaveOutput.UNKNOWN,false,true);
        String a2dp=mixer("  Output devices: 0x80 (AUDIO_DEVICE_OUT_BLUETOOTH_A2DP)\n").replace("flags 0x8 ","flags 0x80000 ");
        for(int rate:new int[]{44100,48000,96000,192000}){
            var route=AudioFlingerWaveRoute.assess(a2dp.replace("48000",Integer.toString(rate)),request);
            assertEquals(MediaWaveCapture.Route.SAFE,route.route());
            assertTrue(route.resolve(request).routedToA2dp());
            assertTrue(AndroidMediaWaveLoopback.eligible(route.resolve(request)));
        }
        var other=new MediaWaveCapture.Request(10352,3673,1,0,false,false,MediaWaveOutput.BLUETOOTH,false,true);
        assertEquals(MediaWaveCapture.Route.UNSAFE,AudioFlingerWaveRoute.assess(a2dp,other).route());
        assertEquals(MediaWaveCapture.Route.UNSAFE,AudioFlingerWaveRoute.assess(a2dp.replace("BLUETOOTH_A2DP","BLE_HEADSET"),request).route());
    }
    @Test public void missingAmbiguousAndSpecialOutputsCannotSupplyACopyRoute(){
        var request=new MediaWaveCapture.Request(10352,3673,1,0,false,false,MediaWaveOutput.UNKNOWN,false,true);
        String line="  Output devices: 0x2 (AUDIO_DEVICE_OUT_SPEAKER)\n";
        for(String dump:new String[]{mixer(""), mixer(line+line), mixer(line.replace("SPEAKER","BLE_HEADSET")),
                mixer(line.replace("SPEAKER","SPEAKER|AUDIO_DEVICE_OUT_USB_HEADSET")),
                mixer(line)+mixer(line),mixer(line).replace("MIXER","DIRECT"),mixer(line).replace("MIXER","OFFLOAD"),
                mixer(line).replace("false false 10","true false 10"),mixer(line).replace("3673","3674")+mixer("")}){
            var route=AudioFlingerWaveRoute.assess(dump,request);
            assertSame(request,route.resolve(request));
            assertFalse(AndroidMediaWaveLoopback.eligible(route.resolve(request)));
        }
    }

    // Earlier route fixtures omit the effect table. Supply the native empty table.
    private static AudioFlingerWaveRoute.Assessment assess(String dump, int uid, int session) {
        if (dump != null && !dump.contains("Effect Chains") && !dump.contains("Local log:"))
            dump += "  0 Effect Chains\n";
        return AudioFlingerWaveRoute.assess(dump, uid, session);
    }
    private static MediaWaveCapture.Route inspect(String dump, int uid, int session) {
        return assess(dump, uid, session).route();
    }
    private static boolean safe(String dump, int uid, int session) {
        return inspect(dump, uid, session) == MediaWaveCapture.Route.SAFE;
    }
    private static String chain(int session, String type, boolean enabled, boolean suspended, int clients) {
        return "    1 effects for session " + session + "\n"
                + "        Effect ID 35:\n"
                + "            Session State Registered Internal Enabled Suspended:\n"
                + "            " + session + " 003 y n " + (enabled ? "y" : "n") + " " + (suspended ? "y" : "n") + "\n"
                + "            Descriptor:\n"
                + "            - TYPE: " + type + "\n"
                + "            - flags: 00000208 (conn. mode: insert, insert pref: first)\n"
                + "            " + clients + " Clients:\n"
                + "        Effect ID 35 HAL dump:\n";
    }
    @Test public void protectEnabledOrSuspendedGlobalProcessorsOnlyOnTheActualPlaybackOutput() {
        String enabled = "  1 Effect Chains\n" + chain(0, JDSP, true, false, 1);
        String suspended = "  1 Effect Chains\n" + chain(0, JDSP, false, true, 1);
        assertEquals("global audio effect active", assess(HEADER+ROW+enabled,10352,3673).reason());
        assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT, inspect(HEADER+ROW+suspended,10352,3673));
        assertTrue(safe(HEADER+enabled+HEADER+ROW+"  0 Effect Chains\n",10352,3673));
        assertTrue(safe(HEADER+ROW+"  1 Effect Chains\n"+chain(0,JDSP,false,false,1),10352,3673));
    }
    private static String stockAudioX(boolean enabled, boolean suspended) {
        return chain(0,OPLUS_AUDIO_X,enabled,suspended,1)
                .replace("Descriptor:\n","Descriptor:\n            - UUID: "+OPLUS_AUDIO_X+"\n")
                .replace("1 Clients:","- name: OplusAudioX\n            - implementor: Oplus Holdings Corp.\n            1 Clients:");
    }
    @Test public void verifiedStockColorOsAudioXAllowsPrivateCaptureWithCompatibilityOffOrOn() {
        String snapshot=HEADER+ROW+"  1 Effect Chains\n"+stockAudioX(true,false);
        assertEquals(MediaWaveCapture.Route.SAFE,AudioFlingerWaveRoute.assess(snapshot,10352,3673,false).route());
        assertEquals(MediaWaveCapture.Route.SAFE,AudioFlingerWaveRoute.assess(snapshot,10352,3673,true).route());
    }
    @Test public void audioXExemptionDoesNotCoverOtherDriversOrOtherEffectsInTheSameChain() {
        String stock=stockAudioX(true,false);
        String head=HEADER+ROW+"  1 Effect Chains\n";
        for(String driver:new String[]{stock.replace("Oplus Holdings Corp.","Other vendor"),
                stock.replace("- UUID: "+OPLUS_AUDIO_X,"- UUID: "+JDSP),
                stock.replace("00000208","00000008")}){
            assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,inspect(head+driver,10352,3673));
        }
        assertEquals(MediaWaveCapture.Route.EFFECT_BUSY,inspect(head+stockAudioX(false,true),10352,3673));
        assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,
                inspect(head+stockAudioX(false,true).replace("Oplus Holdings Corp.","Other vendor"),10352,3673));
        String second=chain(0,JDSP,true,false,1).split("\n",2)[1].replace("Effect ID 35","Effect ID 80");
        String combined=stock.replace("1 effects for session 0","2 effects for session 0")+second;
        assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,inspect(head+combined,10352,3673));
        assertEquals(MediaWaveCapture.Route.SAFE_OUTPUT_MIX,AudioFlingerWaveRoute.assess(head+combined,10352,3673,true).route());
    }
    @Test public void standardExemptionsApplyOnlyToTheGlobalOutputMix() {
        for (String type : new String[]{VISUALIZER, DYNAMICS, VOLUME})
            assertTrue(safe(HEADER+ROW+"  1 Effect Chains\n"+chain(0,type,true,false,1),10352,3673));
        assertTrue(safe(HEADER+ROW+"  1 Effect Chains\n"+chain(0,JDSP,true,false,1)
                .replace("00000208 (conn. mode: insert","00000001 (conn. mode: auxiliary"),10352,3673));
        for (String type : new String[]{JDSP, DYNAMICS, VOLUME})
            assertEquals("playback session audio effect active",
                    assess(HEADER+ROW+"  1 Effect Chains\n"+chain(3673,type,true,false,1),10352,3673).reason());
        assertTrue(safe(HEADER+ROW+"  1 Effect Chains\n"+chain(3674,JDSP,true,false,1),10352,3673));
    }
    @Test public void doNotTakeControlOfAnotherVisualizerEvenWhenItIsDisabled() {
        var busy=assess(HEADER+ROW+"  1 Effect Chains\n"+chain(3673,VISUALIZER,false,false,1),10352,3673);
        assertEquals("playback session visualizer in use",busy.reason());
        assertEquals(MediaWaveCapture.Route.EFFECT_BUSY,busy.route());
        assertFalse(busy.route().canOpen());
        assertTrue(safe(HEADER+ROW+"  1 Effect Chains\n"+chain(3673,VISUALIZER,false,false,0),10352,3673));
    }
    @Test public void recoverOnlyTheUnregisteredStockPrivateVisualizerWithNoClients() {
        String head = HEADER.replace("  1 Tracks", " Sample rate: 48000 Hz\n  1 Tracks") + ROW;
        String retained = chain(3673, VISUALIZER, true, false, 0)
                .replace("003 y n y n", "003 n y y n")
                .replace("Descriptor:\n", "Descriptor:\n            - UUID: d069d9e0-8329-11df-9168-0002a5d5c51b\n")
                .replace("00000208", "00000008")
                .replace("0 Clients:", "- implementor: The Android Open Source Project\n            0 Clients:");
        String snapshot = head + "  2 Effect Chains\n" + retained + stockAudioX(true, false);
        assertEquals(MediaWaveCapture.Route.SAFE_RETAINED_VISUALIZER,
                AudioFlingerWaveRoute.assess(snapshot, 10352, 3673, false).route());
        assertEquals(MediaWaveCapture.Route.SAFE_RETAINED_VISUALIZER,
                AudioFlingerWaveRoute.assess(snapshot, 10352, 3673, true, true).route());
        assertEquals(MediaWaveCapture.Route.WAIT, inspect(snapshot.replace("48000 Hz", "invalid"), 10352, 3673));

        for (String busy : new String[]{
                retained.replace("0 Clients:", "1 Clients:"),
                retained.replace("003 n y y n", "003 y y y n"),
                retained.replace("003 n y y n", "003 n n y n"),
                retained.replace("003 n y y n", "003 n y y y"),
                retained.replace("The Android Open Source Project", "Unknown Vendor")}) {
            assertEquals(MediaWaveCapture.Route.EFFECT_BUSY, inspect(head + "  1 Effect Chains\n" + busy, 10352, 3673));
        }
        assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,
                inspect(head + "  2 Effect Chains\n" + retained + chain(0, JDSP, true, false, 1), 10352, 3673));
    }
    @Test public void onlyOptedInConflictsUseTheOutputMix() {
        String plain=HEADER+ROW+"  0 Effect Chains\n";
        assertEquals(MediaWaveCapture.Route.SAFE,AudioFlingerWaveRoute.assess(plain,10352,3673,true).route());
        for(int session:new int[]{0,3673}){
            String effect=HEADER+ROW+"  1 Effect Chains\n"+chain(session,JDSP,true,false,1);
            assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,AudioFlingerWaveRoute.assess(effect,10352,3673,false).route());
            assertEquals(MediaWaveCapture.Route.SAFE_OUTPUT_MIX,AudioFlingerWaveRoute.assess(effect,10352,3673,true).route());
            assertEquals(MediaWaveCapture.Route.UNSAFE,
                    AudioFlingerWaveRoute.assess(effect.replace("MIXER","OFFLOAD"),10352,3673,true).route());
        }
    }

    @Test public void legacyStrategyUsesThePrivateMixerPathWithoutTheCompatibilityGate() {
        String blocked=HEADER+ROW+"  1 Effect Chains\n"+chain(0,JDSP,true,false,1);
        assertEquals(MediaWaveCapture.Route.SAFE,AudioFlingerWaveRoute.assess(blocked,10352,3673,false,true).route());
        assertEquals(MediaWaveCapture.Route.WAIT,AudioFlingerWaveRoute.assess(HEADER+ROW,10352,3673,false).route());
        assertEquals(MediaWaveCapture.Route.SAFE,AudioFlingerWaveRoute.assess(HEADER+ROW,10352,3673,false,true).route());
        var rejected=AudioFlingerWaveRoute.assess(blocked.replace("MIXER","OFFLOAD"),10352,3673,false,true);
        assertEquals(MediaWaveCapture.Route.UNSAFE,rejected.route());
        assertTrue(rejected.output().contains("thread=OFFLOAD"));
        assertTrue(rejected.output().contains("flags=0x8"));
    }
    @Test public void outputMixChecksOtherOutputsAndOrphanedEffectsForExistingVisualizerClients() {
        String conflict=HEADER+ROW+"  1 Effect Chains\n"+chain(3673,JDSP,true,false,1);
        String mixReader=chain(0,VISUALIZER,false,false,1);
        for(String suffix:new String[]{HEADER+"  1 Effect Chains\n"+mixReader,
                "  Orphan Effect Chains\n"+mixReader,
                HEADER}){
            assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,
                    AudioFlingerWaveRoute.assess(conflict+suffix,10352,3673,true).route());
        }
        String idleReader=chain(0,VISUALIZER,false,false,0);
        assertEquals(MediaWaveCapture.Route.SAFE_OUTPUT_MIX,
                AudioFlingerWaveRoute.assess(conflict+"  Orphan Effect Chains\n"+idleReader,10352,3673,true).route());
    }
    @Test public void missingAndIncompleteEffectTablesWaitWithoutUsingAnotherOutputOrHistory() {
        assertEquals(MediaWaveCapture.Route.WAIT, AudioFlingerWaveRoute.inspect(HEADER+ROW,10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT, inspect(HEADER+ROW+"  1 Effect Chains\n"
                +HEADER+"  1 Effect Chains\n"+chain(0,JDSP,true,false,1),10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT, inspect(HEADER+ROW+"  1 Effect Chains\n"
                +chain(0,JDSP,false,false,1).replace("0 003 y n n n","bad state"),10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT, inspect(HEADER+ROW+"  1 Effect Chains\n"
                +"    2 effects for session 0\n"+chain(0,JDSP,false,false,1).split("\n",2)[1],10352,3673));
        assertTrue(safe(HEADER+ROW+"  0 Effect Chains\n  Local log:\n"+chain(0,JDSP,true,false,1),10352,3673));
    }
    @Test public void onlyAPositiveLivePrivateOrdinaryPcmTrackIsAllowed(){
        assertTrue(safe(HEADER+ROW,10352,3673));
        assertFalse(safe(HEADER+ROW,10351,3673));
        assertFalse(safe(HEADER+ROW,10352,0));
        assertFalse(safe(HEADER+ROW.replace("yes","no"),10352,3673));
    }
    @Test public void fillingStateColumnDoesNotChangeTheBitPerfectOrRouteSafetyDecision(){
        for(String state:new String[]{"A","F","f"})
            assertTrue(state,safe(HEADER+ROW.replace(" 0 f 0 0 false"," 0 "+state+" 0 0 false"),10352,3673));
    }
    @Test public void resumingOrdinaryMixerTrackKeepsTheSameSafetyConstraints(){
        String resuming=ROW.replace("1311 A ","1311 r ");
        assertTrue(safe(HEADER+resuming,10352,3673));
        assertFalse(safe(HEADER.replace("MIXER","OFFLOAD")+resuming,10352,3673));
        assertFalse(safe(HEADER+resuming.replace("0x000","0x004"),10352,3673));
        assertFalse(safe(HEADER+resuming.replace("yes","no"),10352,3673));
        for(String state:new String[]{"p","P","S","I","T","x"})
            assertFalse(safe(HEADER+ROW.replace("1311 A ","1311 "+state+" "),10352,3673));
    }
    @Test public void offloadDirectMmapAndSpatializedOrUnknownThreadsAreRejectedBeforeCreatingEffects(){
        for(String type:new String[]{"OFFLOAD","DIRECT","MMAP_PLAYBACK","SPATIALIZER","VENDOR","DUPLICATING"})
            assertFalse(type,safe(HEADER.replace("MIXER",type)+ROW,10352,3673));
        assertFalse(safe("Tracks\n"+ROW,10352,3673));
    }
    @Test public void fastRawDirectAndUnrecognizedOutputFlagsNeverBecomeABestGuess(){
        for(String flags:new String[]{"0x4","0x1","0x10","0x100","0x4000","0x100000","0xdeadbeef"})
            assertEquals(flags,MediaWaveCapture.Route.UNSAFE,inspect(HEADER.replace("flags 0x8","flags "+flags)+ROW,10352,3673));
        assertFalse(safe(HEADER+ROW.replace("00000001","08000000"),10352,3673));
        assertFalse(safe(HEADER+ROW.replace("false false 10","true false 10"),10352,3673));
    }
    @Test public void duplicatesHistoryAndInputTracksCannotPassAsACurrentPlaybackRoute(){
        assertFalse(safe(HEADER+ROW+ROW,10352,3673));
        assertFalse(safe(HEADER+" Local log:\n"+ROW,10352,3673));
        assertFalse(safe(HEADER+" 0 Effect Chains\n"+ROW,10352,3673));
        assertFalse(safe("Input thread test\n"+HEADER.substring(HEADER.indexOf("  1 Tracks"))+ROW,10352,3673));
        assertFalse(safe(null,10352,3673));
        assertFalse(safe(HEADER+ROW.replace("false false 10",""),10352,3673));
    }
    @Test public void staleInactiveTrackDoesNotRejectItsLiveReplacementInTheSamePrivateSession(){
        String old=ROW.replace("1245 yes","1244 no").replace("1311 A","1310 S");
        assertTrue(safe(HEADER+old+ROW,10352,3673));
        assertTrue(safe(HEADER+ROW+old,10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(HEADER+old,10352,3673));
    }
    @Test public void knownUnsafeOutputsAreSeparatedFromAStartupSnapshotThatIsNotReady(){
        assertEquals(MediaWaveCapture.Route.UNSAFE,inspect(HEADER.replace("MIXER","OFFLOAD")+ROW,10352,3673));
        assertEquals(MediaWaveCapture.Route.UNSAFE,inspect(HEADER.replace("flags 0x8","flags 0x4")+ROW,10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(HEADER+ROW.replace("0x000","0x004"),10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(null,10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(HEADER,10352,3673));
    }
    @Test public void currentBilibiliUnderrunIsAControlBlockStatusNotAnUnsafeOutputRoute(){
        String row="5702 yes 19248/ 10350 16841 6118 A 0x001 00000001 00000003 44100 3 1 0 -1.5 0 0 0 -1.5 false 0016AE80 26390 26390 A 1881 0 false false 1241.78 t 0 1 4 0 0\n";
        var assessment=assess(HEADER+row,10350,16841);
        assertEquals(MediaWaveCapture.Route.SAFE,assessment.route());
        assertEquals("ordinary PCM mixer output=0x8 cblk=0x1",assessment.reason());
        assertEquals(MediaWaveCapture.Route.WAIT,assess(HEADER+row.replace("0x001","0x004"),10350,16841).route());
    }
    @Test public void diagnosticsExplainRouteRejectionWithoutIncludingClientIdentity(){
        assertEquals("output=OFFLOAD",assess(HEADER.replace("MIXER","OFFLOAD")+ROW,10352,3673).reason());
        assertEquals("output flags=0x4",assess(HEADER.replace("flags 0x8","flags 0x4")+ROW,10352,3673).reason());
        assertEquals("cblk not ready=0x4",assess(HEADER+ROW.replace("0x000","0x004"),10352,3673).reason());
        assertEquals("bit-perfect track",assess(HEADER+ROW.replace("false false 10","true false 10"),10352,3673).reason());
    }
    @Test public void onlyNonePrimaryAndDeepBufferOutputFlagsOrTheirCombinationAreAllowed(){
        for(String flags:new String[]{"0","0x0","0x2","0x8","0xa"})
            assertTrue(flags,safe(HEADER.replace("flags 0x8","flags "+flags)+ROW,10352,3673));
    }
    @Test public void a2dpMixerCanUsePrivatePcmAcrossRatesWithTheUltrasoundCapability(){
        String output = HEADER.replace(STREAM, " AudioStreamOut: 0x456 flags 0x80000\n"
                + " Sample rate: 192000 Hz\n");
        String snapshot = output+ROW+"  0 Effect Chains\n";
        for(int rate:new int[]{44100,48000,88200,96000,176400,192000}){
            for(String format:new String[]{"00000001","00000003","00000006"}){
                String route = snapshot.replace("192000",Integer.toString(rate)).replace("00000001",format);
                var assessment = AudioFlingerWaveRoute.assess(route,10352,3673,false,false,true);
                assertEquals(MediaWaveCapture.Route.SAFE,assessment.route());
                assertEquals(rate,assessment.samplingRateHz());
                var request = new MediaWaveCapture.Request(10352, 3673, 1, 0, false, false,
                        MediaWaveOutput.BLUETOOTH, true, true);
                assertTrue(new AndroidMediaWaveBackend.CopyAttempts().select(request, assessment.matchedSession()));
            }
        }
        assertEquals(MediaWaveCapture.Route.UNSAFE,inspect(snapshot,10352,3673));
        for(String invalid:new String[]{snapshot.replace("192000","16000"),snapshot.replace("192000","384000"),
                snapshot.replace(" Sample rate: 192000 Hz\n",""),snapshot.replace("MIXER","OFFLOAD"),
                snapshot.replace("0x80000","0x80010"),snapshot.replace("0x80000","0x80001"),
                snapshot.replace("false false 10","true false 10"),snapshot.replace("00000001","08000000")}){
            assertEquals(invalid,MediaWaveCapture.Route.UNSAFE,
                    AudioFlingerWaveRoute.assess(invalid,10352,3673,true,false,true).route());
        }
        assertEquals(MediaWaveCapture.Route.UNSAFE,
                AudioFlingerWaveRoute.assess(output+" F1 "+ROW.trim()+"\n  0 Effect Chains\n",
                        10352,3673,false,true,true).route());
    }
    @Test public void highRateA2dpMixerStillUsesTheExistingEffectPolicy(){
        String snapshot = HEADER.replace("flags 0x8","flags 0x80008")
                .replace("  1 Tracks"," Sample rate: 192000 Hz\n  1 Tracks")+ROW
                +"  1 Effect Chains\n"+chain(0,JDSP,true,false,1);
        assertEquals(MediaWaveCapture.Route.EFFECT_CONFLICT,
                AudioFlingerWaveRoute.assess(snapshot,10352,3673,false,false,true).route());
        assertEquals(MediaWaveCapture.Route.SAFE_OUTPUT_MIX,
                AudioFlingerWaveRoute.assess(snapshot,10352,3673,true,false,true).route());
        assertEquals(MediaWaveCapture.Route.SAFE,
                AudioFlingerWaveRoute.assess(snapshot,10352,3673,false,true,true).route());
    }
    @Test public void absentMalformedNullOrRepeatedOutputStreamFieldsFailClosed(){
        for(String stream:new String[]{"",STREAM.replace("flags 0x8","flags unknown"),STREAM.replace("0x456","(nil)"),
                STREAM+STREAM,STREAM+STREAM.replace("flags 0x8","flags 0x2")})
            assertEquals(stream,MediaWaveCapture.Route.WAIT,inspect(HEADER.replace(STREAM,stream)+ROW,10352,3673));
    }
    @Test public void outputFlagsBelongOnlyToTheirOwnThreadAndAreCheckedAfterTheWholeBlock(){
        String missing=HEADER.replace(STREAM,"");
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(HEADER+missing+ROW,10352,3673));
        assertTrue(safe(HEADER.replace("flags 0x8","flags 0x1")+HEADER+ROW,10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(HEADER+ROW+STREAM.replace("flags 0x8","flags 0x2"),10352,3673));
        assertTrue(safe(missing+ROW+STREAM,10352,3673));
    }
    @Test public void knownHarmlessControlBlockFlagsDoNotChangeAnOrdinaryMixerRoute(){
        for(String flags:new String[]{"0x000","0x001","0x002","0x003","0x020","0x023"})
            assertTrue(flags,safe(HEADER+ROW.replace("0x000",flags),10352,3673));
    }
    @Test public void invalidDisabledEndingInterruptedOrUnknownControlBlockFlagsWaitForAReadyTrack(){
        for(String flags:new String[]{"0x004","0x008","0x040","0x080","0x100","0x200","0x400","0x010","0x800","0xdeadbeef"})
            assertEquals(flags,MediaWaveCapture.Route.WAIT,inspect(HEADER+ROW.replace("0x000",flags),10352,3673));
    }
    @Test public void fastTrackPrefixIsRejectedEvenBesideAnOrdinaryTrackInTheSameSession(){
        String fast=" F1 "+ROW.trim()+"\n";
        for(String rows:new String[]{fast,ROW+fast,fast+ROW," F12 S "+ROW.trim()+"\n"})
            assertEquals(rows,MediaWaveCapture.Route.UNSAFE,inspect(HEADER+rows,10352,3673));
        assertTrue(safe(HEADER+fast.replace("10352","10351")+ROW,10352,3673));
        assertTrue(safe(HEADER+fast.replace("yes","no")+ROW,10352,3673));
    }
    @Test public void specialOrUnrecognizedTrackTypesAreNeverTreatedAsOrdinaryDynamicTracks(){
        for(String type:new String[]{"S","P","?","Vendor"})
            assertEquals(type,MediaWaveCapture.Route.WAIT,inspect(HEADER+" "+type+" "+ROW,10352,3673));
    }
    @Test public void malformedSelectedActiveTrackCannotBeIgnoredBesideAValidTrack(){
        String invalid=ROW.replace("1311 A 0x000 00000001","1311 A unknown 00000001");
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(HEADER+invalid+ROW,10352,3673));
        assertEquals(MediaWaveCapture.Route.WAIT,inspect(HEADER+ROW+invalid,10352,3673));
    }
}
