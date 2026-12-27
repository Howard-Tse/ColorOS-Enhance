package dev.lsposed.fluidcloud;

import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Verify the live playback thread before allowing a mixer capture or a spatial session copy. */
final class AudioFlingerWaveRoute {
    static final int MAX_SNAPSHOT_SIZE = 256 * 1024;
    record Assessment(MediaWaveCapture.Route route,String reason,int samplingRateHz,String output,int matchedSession,
                      MediaWaveOutput mixerDevice) {
        Assessment(MediaWaveCapture.Route route,String reason){this(route,reason,0);}
        Assessment(MediaWaveCapture.Route route,String reason,int samplingRateHz){this(route,reason,samplingRateHz,"");}
        Assessment(MediaWaveCapture.Route route,String reason,int samplingRateHz,String output) {
            this(route,reason,samplingRateHz,output,-1,MediaWaveOutput.UNKNOWN);
        }
        Assessment result(MediaWaveCapture.Route next,String reason){
            return new Assessment(next,reason,samplingRateHz,output,matchedSession,mixerDevice);
        }
        MediaWaveCapture.Request resolve(MediaWaveCapture.Request request) {
            if (!route.canOpen() || request.output() != MediaWaveOutput.UNKNOWN || mixerDevice == MediaWaveOutput.UNKNOWN)
                return request;
            return new MediaWaveCapture.Request(request.uid(), request.session(), request.route(), request.player(),
                    request.allowOutputMix(), request.legacyPrivate(), mixerDevice, mixerDevice == MediaWaveOutput.BLUETOOTH,
                    request.allowPlaybackCopy(), request.revision(), request.group(), request.spatialized());
        }
    }
    private static final Pattern RATE=Pattern.compile("^Sample rate: (\\d+) Hz$");
    private static final Pattern DEVICE=Pattern.compile("^Output devices:\\s+0x[0-9a-fA-F]+\\s+\\(AUDIO_DEVICE_OUT_([A-Z0-9_]+)\\)$");
    private static final Pattern OUTPUT=Pattern.compile("^Output thread .*type \\d+ \\(([A-Z_]+)\\):\\s*$");
    private static final Pattern STREAM=Pattern.compile("^AudioStreamOut:\\s+(\\S+)\\s+flags\\s+(0[xX][\\da-fA-F]+|0)\\s*(?:\\([^\\r\\n]*\\))?\\s*$");
    private static final Pattern TRACK=Pattern.compile("^\\s*(?:(F\\d+)\\s+)?(?:([A-Za-z?]+)\\s+)?(\\d+)\\s+(yes|no)\\s+(\\d+)\\s*/\\s*(\\d+)\\s+(\\d+)(?:\\s+(.*))?$");
    private static final Pattern DETAILS=Pattern.compile("^\\d+\\s+(\\S+)\\s+(0[xX][\\da-fA-F]+)\\s+([\\da-fA-F]{8})\\s+.*$");
    private static final Pattern PERFECT=Pattern.compile(".*\\s[A-Za-z]\\s+\\d+\\s+\\d+\\s+(true|false)\\s+(true|false)\\s+\\S+.*");
    // AudioStreamOut::flags is audio_output_flags_t.
    private static final long ORDINARY_OUTPUT_FLAGS=0x2|0x8; // PRIMARY, DEEP_BUFFER
    private static final long FAST_OUTPUT_FLAG=0x4;
    private static final long SPATIALIZER_OUTPUT_FLAG=0x40000;
    private static final long ULTRASOUND_OUTPUT_FLAG=0x80000;
    // The track table's Flags column is audio_track_cblk_t::mFlags, not output flags.
    private static final long KNOWN_CBLK_FLAGS=0x7ef;
    private static final long HARMLESS_CBLK_FLAGS=0x1|0x2|0x20; // UNDERRUN, FORCEREADY, LOOP_CYCLE
    private static final class Output {
        final String type;long flags;int streams,rate,rateFields;boolean invalid;
        int deviceFields;
        MediaWaveOutput device=MediaWaveOutput.UNKNOWN;
        void device(String line) {
            // AudioPlaybackConfiguration can omit every port. Only a single named sink
            // on this playback thread can supplement it. BLE/SCO do not imply A2DP.
            var match=DEVICE.matcher(line);
            device=++deviceFields==1 && match.matches() ? switch(match.group(1)) {
                case "SPEAKER","SPEAKER_SAFE" -> MediaWaveOutput.SPEAKER;
                case "WIRED_HEADSET","WIRED_HEADPHONE","USB_HEADSET","USB_DEVICE","USB_ACCESSORY","LINE" -> MediaWaveOutput.WIRED;
                case "BLUETOOTH_A2DP","BLUETOOTH_A2DP_HEADPHONES","BLUETOOTH_A2DP_SPEAKER" -> MediaWaveOutput.BLUETOOTH;
                default -> MediaWaveOutput.UNKNOWN;
            } : MediaWaveOutput.UNKNOWN;
        }
        int effectsStart=-1,effectsEnd;
        Output(String type,int end){this.type=type;effectsEnd=end;}
        void stream(String line){
            streams++;
            Matcher value=STREAM.matcher(line);
            if(!value.matches() || value.group(1).equals("(nil)") || value.group(1).equals("0x0")){invalid=true;return;}
            try{flags=value.group(2).equals("0")?0:Long.parseLong(value.group(2).substring(2),16);}
            catch(NumberFormatException unknown){invalid=true;}
        }
    }
    private record Candidate(Output output,String fast,String kind,String details,String line,int session) { }
    static boolean safe(String dump,int uid,int session){
        return inspect(dump,uid,session)==MediaWaveCapture.Route.SAFE;
    }
    static MediaWaveCapture.Route inspect(String dump,int uid,int session){
        return assess(dump,uid,session).route();
    }
    static Assessment assess(String dump,int uid,int session){
        return assess(dump,uid,session,false);
    }
    static Assessment assess(String dump,int uid,int session,boolean allowOutputMix){
        return assess(dump,uid,session,allowOutputMix,false);
    }
    static Assessment assess(String dump,int uid,int session,boolean allowOutputMix,boolean legacyPrivate){
        return assess(dump,uid,session,allowOutputMix,legacyPrivate,false);
    }
    static Assessment assess(String dump,int uid,int session,boolean allowOutputMix,boolean legacyPrivate,
                             boolean routedToA2dp){
        if (session <= 0) return new Assessment(MediaWaveCapture.Route.WAIT, "private session not ready");
        return assessOutput(dump, uid, session, allowOutputMix, legacyPrivate, routedToA2dp, false, null);
    }
    static Assessment assessForScopedCopy(String dump, int uid, boolean routedToA2dp) {
        return assessOutput(dump, uid, 0, false, false, routedToA2dp, false, null);
    }
    static Assessment assess(String dump, MediaWaveCapture.Request request) {
        return assessOutput(dump, request.uid(), request.session(), request.allowOutputMix(), request.legacyPrivate(),
                request.routedToA2dp(), request.output()==MediaWaveOutput.UNKNOWN, request);
    }
    private static Assessment assessOutput(String dump,int uid,int session,boolean allowOutputMix,boolean legacyPrivate,
                                           boolean routedToA2dp, boolean inferDevice, MediaWaveCapture.Request request) {
        if(dump==null || uid<0 || session<0 || dump.length()>MAX_SNAPSHOT_SIZE)return new Assessment(MediaWaveCapture.Route.WAIT,"snapshot not ready");
        MediaWaveTracks group = request == null ? null : request.group();
        boolean spatial = request != null && request.spatialized();
        if (spatial && (session <= 0 || request.legacyPrivate() || !request.allowPlaybackCopy()))
            return new Assessment(MediaWaveCapture.Route.UNSAFE, "spatial session copy not allowed");
        if (spatial && request.output() != MediaWaveOutput.UNKNOWN
                && (request.output() != MediaWaveOutput.BLUETOOTH || !routedToA2dp))
            return new Assessment(MediaWaveCapture.Route.UNSAFE, "spatial track not on A2DP");
        var trackIds = group == null ? null : new java.util.HashSet<Integer>();
        Output current=null;boolean tracks=false;var candidates=new ArrayList<Candidate>();
        String[] lines=dump.split("\n");
        var outputs=new ArrayList<Output>();
        int orphanStart=-1,orphanEnd=lines.length;
        boolean unknownOutput=false;
        for(int index=0;index<lines.length;index++){
            String line=lines[index];
            String trimmed=line.trim();
            if(trimmed.equals("Orphan Effect Chains")){
                if(current!=null)current.effectsEnd=Math.min(current.effectsEnd,index);
                orphanStart=index;current=null;tracks=false;
                continue;
            }
            if(orphanStart>=0 && trimmed.startsWith("Historical Thread Log"))orphanEnd=Math.min(orphanEnd,index);
            Matcher output=OUTPUT.matcher(trimmed);
            if(trimmed.startsWith("Output thread") || trimmed.startsWith("Input thread") || trimmed.startsWith("Record thread")){
                if(current!=null)current.effectsEnd=Math.min(current.effectsEnd,index);
                current=output.matches()?new Output(output.group(1),lines.length):null;
                if(allowOutputMix && trimmed.startsWith("Output thread")){
                    if(current==null)unknownOutput=true;
                    else outputs.add(current);
                }
                tracks=false;
                continue;
            }
            if(current==null)continue;
            if(trimmed.startsWith("Output devices:") && !tracks && current.effectsStart==-1 && current.effectsEnd==lines.length){
                current.device(trimmed);
                continue;
            }
            Matcher rate=RATE.matcher(trimmed);
            if(rate.matches() && !tracks){
                current.rateFields++;
                try{current.rate=Integer.parseInt(rate.group(1));}catch(NumberFormatException invalid){current.rate=0;}
                continue;
            }
            if(trimmed.startsWith("AudioStreamOut:")){current.stream(trimmed);continue;}
            if(trimmed.matches("\\d+ Tracks(?: of which \\d+ are active)?")){tracks=true;continue;}
            if(trimmed.endsWith(" Effect Chains") && index<current.effectsEnd){
                current.effectsStart=current.effectsStart==-1?index:-2;
                tracks=false;
            }
            if(trimmed.startsWith("Local log:")){
                current.effectsEnd=Math.min(current.effectsEnd,index);
                tracks=false;
            }
            if(!tracks)continue;
            Matcher row=TRACK.matcher(line);
            if(!row.matches())continue;
            try{
                if(Integer.parseInt(row.group(6))!=uid)continue;
                int trackSession = Integer.parseInt(row.group(7));
                // Old inactive AudioTracks can outlive their replacements in the same
                // session. Only the live output describes the route we may capture.
                if(!row.group(4).equals("yes"))continue;
                if(group == null && session != 0 && trackSession != session){
                    if (spatial) return new Assessment(MediaWaveCapture.Route.WAIT, "spatial session mismatch");
                    continue;
                }
                if (trackIds != null && !trackIds.add(Integer.parseInt(row.group(3))))
                    return new Assessment(MediaWaveCapture.Route.WAIT,"duplicate native track");
                candidates.add(new Candidate(current,row.group(1),row.group(2),row.group(8),line,trackSession));
            }catch(NumberFormatException invalid){return new Assessment(MediaWaveCapture.Route.WAIT,"track values not ready");}
        }
        // Finish each thread block before judging it: stream metadata must not leak
        // across outputs, and a later contradictory field must still fail closed.
        Assessment waiting=null,safe=null;
        for(Candidate candidate:candidates){
            Output thread=candidate.output();
            boolean a2dp=routedToA2dp || (inferDevice && thread.device==MediaWaveOutput.BLUETOOTH);
            Assessment result=assess(candidate,a2dp,session==0,spatial);
            String output=" playback-thread="+thread.type+" flags="+(thread.streams==1 && !thread.invalid
                    ? "0x"+Long.toHexString(thread.flags) : "unknown")
                    +" mixer-rate="+(thread.rateFields==1 ? thread.rate : 0);
            result=new Assessment(result.route(),result.reason(),result.samplingRateHz(),output,candidate.session(),thread.device);
            if(result.route()==MediaWaveCapture.Route.UNSAFE)return result;
            if(result.route()==MediaWaveCapture.Route.WAIT){if(waiting==null)waiting=result;}
            else safe=result;
        }
        if(waiting!=null)return waiting;
        if (group != null) return verifyGroup(request, candidates, safe, lines);
        if(candidates.size()!=1)return new Assessment(MediaWaveCapture.Route.WAIT,candidates.isEmpty()?"live track not ready":"ambiguous live tracks");
        // The pre-compatibility path still requires a positively identified ordinary PCM track.
        // For a missing session, the verified mixer track supplies the exact session
        // for a UID-scoped copy. This branch never attaches an effect to the output.
        if(session==0)return safe;
        Output selected=candidates.getFirst().output();
        var effects=AudioFlingerWaveEffects.inspect(lines,selected.effectsStart,selected.effectsEnd,session);
        if(legacyPrivate && effects!=AudioFlingerWaveEffects.Result.RETAINED_PRIVATE_VISUALIZER)return safe;
        if(effects!=AudioFlingerWaveEffects.Result.CLEAR && effects!=AudioFlingerWaveEffects.Result.UNKNOWN
                && effects!=AudioFlingerWaveEffects.Result.RETAINED_PRIVATE_VISUALIZER && allowOutputMix){
            var mix=unknownOutput ? AudioFlingerWaveEffects.Result.UNKNOWN
                    : outputMixStatus(lines,outputs,orphanStart,orphanEnd);
            if(mix==AudioFlingerWaveEffects.Result.CLEAR)
                return safe.result(MediaWaveCapture.Route.SAFE_OUTPUT_MIX,"audio effect compatibility: output mix ("+effects.name()+")");
            safe=new Assessment(safe.route(),safe.reason(),safe.samplingRateHz(),safe.output()+" mix-check="+mix,
                    safe.matchedSession(),safe.mixerDevice());
        }
        return switch(effects){
            case CLEAR -> safe;
            case UNKNOWN -> safe.result(MediaWaveCapture.Route.WAIT,"audio effect state not ready");
            case GLOBAL -> safe.result(MediaWaveCapture.Route.EFFECT_CONFLICT,"global audio effect active");
            case SESSION -> safe.result(MediaWaveCapture.Route.EFFECT_CONFLICT,"playback session audio effect active");
            case VISUALIZER_IN_USE -> safe.result(MediaWaveCapture.Route.EFFECT_BUSY,"playback session visualizer in use");
            case STOCK_AUDIO_X_SUSPENDED -> safe.result(MediaWaveCapture.Route.EFFECT_BUSY,"stock audio effect suspended");
            case RETAINED_PRIVATE_VISUALIZER -> spatial ? safe : safe.samplingRateHz()>0
                    ? safe.result(MediaWaveCapture.Route.SAFE_RETAINED_VISUALIZER,"unowned stock visualizer retained on private session")
                    : safe.result(MediaWaveCapture.Route.WAIT,"retained visualizer mixer rate not ready");
        };
    }
    private static Assessment verifyGroup(MediaWaveCapture.Request request, ArrayList<Candidate> live,
                                          Assessment safe, String[] lines) {
        var group = request.group();
        // Require the complete multiset, not just one row per session. A route change
        // can reach the Java and native snapshots in either order.
        if (live.size() != group.tracks().size())
            return new Assessment(MediaWaveCapture.Route.WAIT, "group track count mismatch");
        Output mixer = live.getFirst().output();
        if (mixer.deviceFields > 1 || mixer.deviceFields == 1 && mixer.device == MediaWaveOutput.UNKNOWN
                || mixer.device != MediaWaveOutput.UNKNOWN && request.output() != MediaWaveOutput.UNKNOWN
                && mixer.device != request.output())
            return new Assessment(MediaWaveCapture.Route.WAIT, "group sink mismatch");
        if (!AndroidMediaWaveLoopback.eligible(safe.resolve(request)))
            return new Assessment(MediaWaveCapture.Route.WAIT, "group PCM output unavailable");
        live.sort(java.util.Comparator.comparingInt(Candidate::session));
        int checked = -1;
        for (int i = 0; i < live.size(); i++) {
            Candidate track = live.get(i);
            if (track.output() != mixer || track.session() != group.tracks().get(i).session())
                return new Assessment(MediaWaveCapture.Route.WAIT, "group mixer or session mismatch");
            if (checked == track.session()) continue;
            checked = track.session();
            var effects = AudioFlingerWaveEffects.inspect(lines, mixer.effectsStart, mixer.effectsEnd, checked);
            switch (effects) {
                case UNKNOWN -> { return safe.result(MediaWaveCapture.Route.WAIT, "group effect state unknown"); }
                case STOCK_AUDIO_X_SUSPENDED, VISUALIZER_IN_USE -> {
                    return safe.result(MediaWaveCapture.Route.EFFECT_BUSY, "group effect busy");
                }
                case GLOBAL, SESSION -> {
                    if (!group.effectCompatibility())
                        return safe.result(MediaWaveCapture.Route.EFFECT_CONFLICT, "group audio effect active");
                }
                case CLEAR, RETAINED_PRIVATE_VISUALIZER -> { /* Copy only, never attach an effect. */ }
            }
        }
        return safe.result(MediaWaveCapture.Route.SAFE, "verified group PCM mixer");
    }
    private static AudioFlingerWaveEffects.Result outputMixStatus(String[] lines,ArrayList<Output> outputs,int orphanStart,int orphanEnd){
        // AudioPolicy chooses the mix output and can move the global chain between threads.
        for(Output output:outputs){
            var result=AudioFlingerWaveEffects.inspectOutputMix(lines,output.effectsStart,output.effectsEnd);
            if(result!=AudioFlingerWaveEffects.Result.CLEAR)return result;
        }
        return orphanStart<0 ? AudioFlingerWaveEffects.Result.CLEAR
                : AudioFlingerWaveEffects.inspectOutputMix(lines,orphanStart,orphanEnd);
    }
    private static Assessment assess(Candidate track,boolean routedToA2dp,boolean scopedCopy,boolean spatial){
        Output output=track.output();
        if(!output.type.equals(spatial ? "SPATIALIZER" : "MIXER"))
            return new Assessment(MediaWaveCapture.Route.UNSAFE,"output="+output.type);
        boolean fast=track.fast()!=null;
        if(fast && !scopedCopy)return new Assessment(MediaWaveCapture.Route.UNSAFE,"fast track");
        if(track.kind()!=null)return new Assessment(MediaWaveCapture.Route.WAIT,"track type not ordinary");
        if(output.streams!=1 || output.invalid)return new Assessment(MediaWaveCapture.Route.WAIT,"output flags not ready");
        int rate=output.rateFields==1 && output.rate>=32000 && output.rate<=192000?output.rate:0;
        if (spatial) {
            // The verified spatial thread must identify its own single A2DP sink, even
            // when the Java track already has a port. Never infer it from audio policy.
            if (!routedToA2dp || output.device != MediaWaveOutput.BLUETOOTH
                    || output.flags != SPATIALIZER_OUTPUT_FLAG || rate != MediaWavePcmWindow.RATE)
                return new Assessment(MediaWaveCapture.Route.UNSAFE, "unverified spatial A2DP output");
        } else {
            // AAudio can omit the Java session while using a FAST track on the PCM mixer.
            long allowedFlags=ORDINARY_OUTPUT_FLAGS | (scopedCopy && fast && rate!=0 ? FAST_OUTPUT_FLAG : 0);
            long extraFlags=output.flags&~allowedFlags;
            // Some A2DP outputs advertise the ultrasound capability on a PCM mixer.
            boolean a2dpMixer=routedToA2dp && rate!=0 && extraFlags==ULTRASOUND_OUTPUT_FLAG;
            if(extraFlags!=0 && !a2dpMixer)
                return new Assessment(MediaWaveCapture.Route.UNSAFE,"output flags=0x"+Long.toHexString(output.flags));
        }
        Matcher detail=DETAILS.matcher(track.details()==null?"":track.details());
        if(!detail.matches())return new Assessment(MediaWaveCapture.Route.WAIT,"track columns not ready");
        try{
            long cblk=Long.parseLong(detail.group(2).substring(2),16);
            if((cblk&~KNOWN_CBLK_FLAGS)!=0)return new Assessment(MediaWaveCapture.Route.WAIT,"unknown cblk=0x"+Long.toHexString(cblk));
            if((cblk&~HARMLESS_CBLK_FLAGS)!=0)return new Assessment(MediaWaveCapture.Route.WAIT,"cblk not ready=0x"+Long.toHexString(cblk));
            long format=Long.parseLong(detail.group(3),16);
            if(format<1 || format>6)return new Assessment(MediaWaveCapture.Route.UNSAFE,"format=0x"+Long.toHexString(format));
            Matcher perfect=PERFECT.matcher(track.line());
            if(!perfect.matches())return new Assessment(MediaWaveCapture.Route.WAIT,"track columns not ready");
            if(!perfect.group(1).equals("false"))return new Assessment(MediaWaveCapture.Route.UNSAFE,"bit-perfect track");
            if(!(detail.group(1).equals("A") || detail.group(1).equals("r")))return new Assessment(MediaWaveCapture.Route.WAIT,"track state not ready");
            String source=spatial?"spatial session PCM copy":fast?"scoped copy of fast PCM mixer":"ordinary PCM mixer";
            return new Assessment(MediaWaveCapture.Route.SAFE,source+" output=0x"+Long.toHexString(output.flags)+" cblk=0x"+Long.toHexString(cblk),rate);
        }catch(NumberFormatException invalid){return new Assessment(MediaWaveCapture.Route.WAIT,"track values not ready");}
    }
}
