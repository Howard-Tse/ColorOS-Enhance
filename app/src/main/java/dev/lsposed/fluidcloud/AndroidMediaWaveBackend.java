package dev.lsposed.fluidcloud;

import android.content.Context;
import android.media.audiofx.Visualizer;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Runs only on the capture worker. Output mix sampling requires explicit opt-in. */
final class AndroidMediaWaveBackend implements MediaWaveCapture.Backend {
    private record ApprovedCapture(MediaWaveCapture.Request request, MediaWaveCapture.Request resolved,
                                   AudioFlingerWaveRoute.Assessment assessment) { }
    private final IBinder audio;
    private final java.util.function.Supplier<MediaWaveOptions> options;
    private final java.util.function.Consumer<String> diagnostic;
    private final java.util.function.Consumer<String> acquisition;
    private final java.util.function.Supplier<MediaWaveOutput> policyOutput;
    private final Context host;
    private MediaWaveCapture.Request diagnosticRequest;
    private ApprovedCapture approved;
    // A revalidated AudioRecord can outlive the track group that opened it.
    private MediaWaveCapture.Request verifiedRequest;
    private final CopyAttempts copies = new CopyAttempts();
    /** Scoped to the serialized worker. A refresh or a new player handle can keep the same track. */
    static final class CopyAttempts {
        private record Target(int uid, int session, int ports, MediaWaveOutput output, boolean a2dp, boolean spatialized,
                              java.util.List<Integer> sessions) { }
        private Target failed, failedGroup;
        boolean select(MediaWaveCapture.Request request, int session) {
            if (request.group() != null) {
                if (failedGroup != null && !failedGroup.equals(target(request, session))) failedGroup = null;
                return failedGroup == null && AndroidMediaWaveLoopback.eligible(request);
            }
            if (failed != null && !failed.equals(target(request, session))) failed = null;
            return failed == null && AndroidMediaWaveLoopback.eligible(request);
        }
        void failed(MediaWaveCapture.Request request, int session) {
            if (request.group() == null) failed = target(request, session);
            else failedGroup = target(request, session);
        }
        private static Target target(MediaWaveCapture.Request request, int session) {
            return new Target(request.uid(), session, request.route(), request.output(), request.routedToA2dp(), request.spatialized(),
                    request.group() == null ? null : request.group().sessions());
        }
    }
    private MediaWaveOutput presentationOutput=MediaWaveOutput.UNKNOWN;
    private int requestNumber,checkNumber;
    AndroidMediaWaveBackend()throws ReflectiveOperationException{
        this(()->MediaWaveOptions.DEFAULTS);
    }
    AndroidMediaWaveBackend(java.util.function.Supplier<MediaWaveOptions> options)throws ReflectiveOperationException{
        this(options,message->{});
    }
    AndroidMediaWaveBackend(java.util.function.Supplier<MediaWaveOptions> options,java.util.function.Consumer<String> diagnostic)throws ReflectiveOperationException{
        this(options,diagnostic,message->{},()->MediaWaveOutput.UNKNOWN,null);
    }
    AndroidMediaWaveBackend(java.util.function.Supplier<MediaWaveOptions> options,java.util.function.Consumer<String> diagnostic,
                            java.util.function.Consumer<String> acquisition,
                            java.util.function.Supplier<MediaWaveOutput> policyOutput,Context host)throws ReflectiveOperationException{
        this.options=options;
        this.diagnostic=diagnostic;
        this.acquisition=acquisition;
        this.policyOutput=policyOutput;
        this.host=host;
        Class<?> services=Class.forName("android.os.ServiceManager");
        audio=(IBinder)Reflect.call(Reflect.method(services,"getService",IBinder.class,String.class),null,"media.audio_flinger");
        if(audio==null)throw new IllegalStateException("Audio service unavailable");
    }
    @Override public boolean safe(MediaWaveCapture.Request request)throws Exception{
        return route(request).canOpen();
    }
    MediaWaveOutput presentationOutput(){return presentationOutput;}
    @Override public MediaWaveCapture.Route route(MediaWaveCapture.Request request)throws Exception{
        // A bounded read-only native snapshot once per acquisition, not a per-frame dumpsys.
        // No effect is created until the actual track and output thread have passed this check.
        if(!request.equals(diagnosticRequest)){diagnosticRequest=request;requestNumber++;checkNumber=0;}
        checkNumber++;
        approved=null;
        try{
            if (request.requiresSessionCopy()) {
                String[] owners = host == null ? null : host.getPackageManager().getPackagesForUid(request.uid());
                if (owners == null || owners.length != 1) {
                    acquisition.accept("route=WAIT reason=ambiguous copy owner " + request.summary());
                    return MediaWaveCapture.Route.WAIT;
                }
            }
            String live = snapshot();
            var assessment = AudioFlingerWaveRoute.assess(live,request);
            var resolved = assessment.resolve(request);
            presentationOutput=resolved.output();
            if(presentationOutput==MediaWaveOutput.UNKNOWN)presentationOutput=policyOutput.get();
            if(assessment.route().canOpen()){
                approved=new ApprovedCapture(request,resolved,assessment);
                verifiedRequest=resolved;
            }
            diagnostic.accept("Media wave route check: request="+requestNumber+" check="+checkNumber+" "+assessment.route()+" "+assessment.reason());
            acquisition.accept("route="+assessment.route()+" reason="+assessment.reason()+assessment.output()
                    +(request.requiresSessionCopy() ? " "+request.summary() : " mode="+(request.session()==0?"scoped-copy":
                    request.legacyPrivate()?"legacy-private":options.get().mixCompatibility()?"protected-with-mix":"protected-private"))
                    +" mix-eligible="+request.allowOutputMix()
                    +" output="+presentationOutput
                    +" output-source="+outputSource(request,resolved)
                    +" a2dp-track="+resolved.routedToA2dp()
                    +" display-delay-ms="+options.get().displayDelayMs(presentationOutput));
            return assessment.route();
        }
        catch(Exception error){
            var waiting=error instanceof MediaWaveCapture.NotReady retry ? retry
                    : new MediaWaveCapture.NotReady("audio snapshot unavailable ("+error.getClass().getSimpleName()+")",error);
            diagnostic.accept("Media wave route check: request="+requestNumber+" check="+checkNumber+" WAIT "+waiting.getMessage());
            acquisition.accept("route=WAIT reason="+waiting.getMessage());
            throw waiting;
        }
    }
    private static String outputSource(MediaWaveCapture.Request request, MediaWaveCapture.Request resolved) {
        if (request.output()!=MediaWaveOutput.UNKNOWN) return "track";
        return resolved.output()==MediaWaveOutput.UNKNOWN ? "media-policy" : "mixer";
    }
    // AudioFlinger interleaves each live output with its own track history. Skip only
    // dated Local log entries, never the rest of the dump: a later output can veto capture.
    static final class Snapshot extends ByteArrayOutputStream {
        private static final int MAX_INPUT = 1024 * 1024;
        private static final Pattern DATED = Pattern.compile("[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3} ");
        private int inputBytes, lineStart;
        private boolean localLog;

        Snapshot() { super(32768); }

        void append(byte[] chunk, int length) throws MediaWaveCapture.NotReady {
            if (length > MAX_INPUT - inputBytes)
                throw new MediaWaveCapture.NotReady("audio route snapshot input exceeds size limit");
            inputBytes += length;
            int start = 0;
            for (int i = 0; i < length; i++) {
                if (chunk[i] != '\n') continue;
                write(chunk, start, i + 1 - start);
                start = i + 1;
                finishLine();
            }
            write(chunk, start, length - start);
            if (count > AudioFlingerWaveRoute.MAX_SNAPSHOT_SIZE)
                throw new MediaWaveCapture.NotReady("audio route snapshot exceeds size limit");
        }

        private void finishLine() {
            int first = lineStart;
            while (first < count && (buf[first] == ' ' || buf[first] == '\t')) first++;
            if (localLog || (first < count && buf[first] == 'L')) {
                String prefix = new String(buf, first, Math.min(19, count - first), StandardCharsets.US_ASCII);
                if (localLog && DATED.matcher(prefix).matches()) {
                    count = lineStart;
                    return;
                }
                localLog = prefix.trim().equals("Local log:") || (localLog && prefix.startsWith("Type "));
            }
            lineStart = count;
        }
    }
    private String snapshot()throws Exception{
        ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
        try(var read=pipe[0];var write=pipe[1]){
            audio.dumpAsync(write.getFileDescriptor(),new String[0]);write.close();
            var poll=new StructPollfd();poll.fd=read.getFileDescriptor();poll.events=(short)OsConstants.POLLIN;
            var descriptors=new StructPollfd[]{poll};var bytes=new Snapshot();byte[] buffer=new byte[4096];
            long deadline=SystemClock.uptimeMillis()+250;
            while(true){
                long remaining=deadline-SystemClock.uptimeMillis();
                if(remaining<=0 || Os.poll(descriptors,(int)remaining)==0)throw new MediaWaveCapture.NotReady("audio route snapshot timed out");
                if((poll.revents&(OsConstants.POLLERR|OsConstants.POLLNVAL))!=0)throw new MediaWaveCapture.NotReady("audio route snapshot pipe failed");
                int size=Os.read(read.getFileDescriptor(),buffer,0,buffer.length);
                if(size==0){
                    if (bytes.inputBytes > AudioFlingerWaveRoute.MAX_SNAPSHOT_SIZE)
                        diagnostic.accept("Media wave route snapshot bytes="+bytes.inputBytes+" retained="+bytes.size());
                    return bytes.toString(StandardCharsets.UTF_8);
                }
                bytes.append(buffer,size);
            }
        }
    }
    @Override public MediaWaveCapture.Source open(MediaWaveCapture.Request original)throws MediaWaveCapture.NotReady{
        ApprovedCapture capture=approved;approved=null;
        if(capture==null || !capture.request().equals(original))throw new MediaWaveCapture.NotReady("Audio route changed");
        var request=capture.resolved();
        boolean outputMix=capture.assessment().route()==MediaWaveCapture.Route.SAFE_OUTPUT_MIX;
        boolean retainedVisualizer=capture.assessment().route()==MediaWaveCapture.Route.SAFE_RETAINED_VISUALIZER;
        if(outputMix && (!request.allowOutputMix() || !options.get().mixCompatibility()))
            throw new MediaWaveCapture.NotReady("Output mix disabled");
        int pcmRate=capture.assessment().samplingRateHz();
        int copySession=request.session()==0 ? capture.assessment().matchedSession() : request.session();
        if(copies.select(request,copySession) && host!=null){
            try{
                var source=AndroidMediaWaveLoopback.open(host,request,copySession,options,reason->{
                    copies.failed(verifiedRequest,copySession);
                    acquisition.accept("long-window fallback="+reason);
                });
                if(source!=null){
                    acquisition.accept("capture="+(request.spatialized()?"spatial-session":request.group()!=null?"group":request.session()==0?"verified-uid-session":"session")
                            +"-pcm-copy analysis-rate=48000 mixer-rate="+pcmRate+" fft="+source.fftSize()
                            +(request.group()==null?"":" "+request.summary())
                            +" output="+request.output()+" a2dp="+request.routedToA2dp()
                            +" output-source="+outputSource(original,request));
                    return source;
                }
                copies.failed(request,copySession);
                acquisition.accept("long-window fallback=system audio permission unavailable");
            }catch(ReflectiveOperationException | RuntimeException | LinkageError unavailable){
                copies.failed(request,copySession);
                acquisition.accept("long-window fallback="+unavailable.getClass().getSimpleName());
            }
        }
        // Neither a spatial output nor a group permits a private or global effect.
        if (request.requiresSessionCopy())
            throw new MediaWaveCapture.CopyFailed((request.spatialized() ? "spatial" : "group") + " PCM copy unavailable");
        // Without a reported private session, the copy above is the only allowed route.
        if(request.session()==0)throw new MediaWaveCapture.NotReady("scoped PCM without private session unavailable");
        boolean preferShort=AndroidMediaWaveLoopback.eligible(request);
        if(outputMix){
            diagnostic.accept("Media wave capture: compatible output mix");
            MediaWaveCapture.Source source=platformVisualizer(0,null,preferShort); // Android chooses the music output for session 0.
            acquisition.accept("capture=output-mix-visualizer fft="+source.fftSize());
            return source;
        }
        // The allow-listed private PCM route has already been checked by the worker.
        // Newer AIDL engines expose their visual-only latency and can avoid their
        // broken wrapped capture window. Unsupported older engines keep the API path.
        try {
            MediaWaveCapture.Source fresh = pcmRate > 0
                    ? AndroidMediaWavePcm.open(request.session(), pcmRate, options, diagnostic, retainedVisualizer, preferShort) : null;
            if (fresh != null) {
                acquisition.accept("capture=private-pcm rate="+pcmRate+" fft="+fresh.fftSize()
                        +" output="+request.output()+" output-source="+outputSource(original,request)
                        +" copy-allowed="+request.allowPlaybackCopy()+" legacy="+request.legacyPrivate()
                        +(retainedVisualizer?" recovered-retained-visualizer":""));
                return fresh;
            }
        } catch (MediaWaveCapture.NotReady waiting) {
            throw waiting;
        } catch (Exception | LinkageError unavailable) {
            if (retainedVisualizer) throw new MediaWaveCapture.NotReady("retained private visualizer unavailable", unavailable);
            diagnostic.accept("Media wave capture: platform Visualizer API (fresh PCM capability unavailable: "
                    + unavailable.getClass().getSimpleName() + ")");
            acquisition.accept("private-pcm unavailable exception="+unavailable.getClass().getSimpleName());
        }
        if (retainedVisualizer) throw new MediaWaveCapture.NotReady("retained visualizer lacks private PCM support");
        MediaWaveCapture.Source source=platformVisualizer(request.session(),diagnostic,preferShort);
        acquisition.accept("capture=private-platform-visualizer fft="+source.fftSize());
        return source;
    }
    private MediaWaveCapture.Source platformVisualizer(int session,java.util.function.Consumer<String> trace,boolean preferShort)
            throws MediaWaveCapture.NotReady{
        Visualizer visualizer;
        try{visualizer=new Visualizer(session);}
        catch(RuntimeException error){
            // Visualizer's Java wrapper exposes NO_INIT as a RuntimeException. A new
            // playback track can be advertised before its effect engine is attachable.
            if(error.getMessage()!=null && error.getMessage().endsWith("error: -3"))
                throw new MediaWaveCapture.NotReady("platform visualizer initialization status=-3",error);
            throw error;
        }
        return configure(visualizer, options, trace, preferShort);
    }
    static MediaWaveCapture.Source configure(Visualizer visualizer,java.util.function.Supplier<MediaWaveOptions> options)throws MediaWaveCapture.NotReady{
        return configure(visualizer, options, null, false);
    }
    private static boolean supports(int[] range, int size) {
        return range != null && range.length >= 2 && range[0] <= size && size <= range[1];
    }

    private static int[] captureRange() {
        try { return Visualizer.getCaptureSizeRange(); }
        catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    static int configureSize(boolean preferShort, java.util.function.IntUnaryOperator setSize) throws MediaWaveCapture.NotReady {
        int[] range = captureRange();
        if ((!preferShort || !supports(range, MediaWaveSpectrum.COMPAT_SIZE)) && supports(range, MediaWaveSpectrum.SIZE)) {
            int status = setSize.applyAsInt(MediaWaveSpectrum.SIZE);
            if (status != Visualizer.ERROR_BAD_VALUE) {
                require(status, "capture size");
                return MediaWaveSpectrum.SIZE;
            }
        }
        int size = MediaWaveSpectrum.COMPAT_SIZE;
        // When only the private effect is available, its command still verifies the legacy size.
        if (range != null && !supports(range, size)) throw new IllegalStateException("FFT capture size unavailable");
        require(setSize.applyAsInt(size), "capture size");
        return size;
    }

    static MediaWaveCapture.Source configure(Visualizer visualizer,
            java.util.function.Supplier<MediaWaveOptions> options,
            java.util.function.Consumer<String> diagnostic, boolean preferShort) throws MediaWaveCapture.NotReady {
        try{
            // Another client can acquire the effect after the route snapshot.
            if(visualizer.getEnabled())throw new MediaWaveCapture.NotReady("Visualizer already enabled");
            int size=configureSize(preferShort, visualizer::setCaptureSize);
            require(visualizer.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED),"scaling");
            require(visualizer.setEnabled(true),"activation");
            return new MediaWaveCapture.Source(){
                private final byte[] samples=new byte[size];
                private int rate;
                private MediaWaveBands bands;
                private MediaWaveSpectrum spectrum;
                private MediaWavePcmAnalyzer analyzer;
                private boolean fftOnly;
                private long lastRead = -1;
                private int traceReads;
                private MediaWaveInputTrace inputTrace;
                public int fftSize() { return size; }
                public MediaWaveLevels read()throws MediaWaveCapture.NotReady{
                    boolean tracing=diagnostic!=null && Log.isLoggable("COSMediaWave",Log.DEBUG);
                    long began=tracing?SystemClock.uptimeMillis():0;
                    // Native Visualizer can report SUCCESS with a zero buffer while
                    // disabled. That is not a measured silent frequency spectrum.
                    int actual;
                    try{
                        if(!visualizer.getEnabled())throw new MediaWaveCapture.NotReady("capture disabled");
                        actual=visualizer.getSamplingRate();
                    }catch(IllegalStateException state){throw new MediaWaveCapture.NotReady(state);}
                    if(actual<=0)throw new MediaWaveCapture.NotReady("sampling rate not ready");
                    MediaWaveOptions currentOptions = options.get();
                    MediaWaveBands selectedBands = currentOptions.bands();
                    if (spectrum == null || actual != rate || !selectedBands.equals(bands)) {
                        traceReads = diagnostic != null && Log.isLoggable("COSMediaWave", Log.DEBUG) ? 4 : 0;
                        spectrum = new MediaWaveSpectrum(actual, selectedBands, size);
                        analyzer = null;
                        lastRead = -1;
                        rate = actual;
                        bands = selectedBands;
                    }
                    if (!fftOnly) {
                        try { fftOnly = visualizer.getWaveForm(samples) != Visualizer.SUCCESS; }
                        catch (RuntimeException | LinkageError unsupported) { fftOnly = true; }
                    }
                    try {
                        if (fftOnly && visualizer.getFft(samples) != Visualizer.SUCCESS)
                            throw new MediaWaveCapture.NotReady("FFT not ready");
                        if (!visualizer.getEnabled()) throw new MediaWaveCapture.NotReady("capture disabled");
                    } catch (IllegalStateException state) { throw new MediaWaveCapture.NotReady(state); }
                    long tick = SystemClock.uptimeMillis();
                    MediaWaveLevels levels;
                    if (fftOnly) {
                        double dt = (lastRead < 0 ? currentOptions.intervalMs() : tick - lastRead) / 1000d;
                        lastRead = tick;
                        levels = spectrum.read(samples, currentOptions, dt);
                    } else {
                        if (analyzer == null) analyzer = new MediaWavePcmAnalyzer(actual, size, selectedBands);
                        levels = analyzer.read(samples, tick, currentOptions);
                    }
                    if(tracing){
                        if(inputTrace==null)inputTrace=new MediaWaveInputTrace(diagnostic);
                        long now=SystemClock.uptimeMillis();inputTrace.read(now,now-began,samples,fftOnly?null:samples,levels,currentOptions);
                    }else inputTrace=null;
                    if (traceReads > 0 && (--traceReads == 0 || !levels.isSilent())) {
                        diagnostic.accept("Media wave bands rateHz=" + actual / 1000 + " fft=" + size
                                + " configuredHz=" + selectedBands.encode()
                                + " bins=" + spectrum.binSummary() + " levels=" + percentLevels(levels)
                                + " input=" + (fftOnly ? "packed-fft" : "hann-pcm"));
                        traceReads = 0;
                    }
                    return levels;
                }
                public void close(){try{visualizer.setEnabled(false);}finally{visualizer.release();}}
            };
        }catch(MediaWaveCapture.NotReady|RuntimeException|LinkageError error){visualizer.release();throw error;}
    }
    private static String percentLevels(MediaWaveLevels levels) {
        var values = new java.util.StringJoiner(",", "[", "]");
        for (int index = 0; index < levels.size(); index++) {
            values.add(Integer.toString(Math.round(100 * levels.at(index))));
        }
        return values.toString();
    }
    private static void require(int status,String operation)throws MediaWaveCapture.NotReady{
        if(status==Visualizer.SUCCESS)return;
        if(status==Visualizer.ERROR_NO_INIT || status==Visualizer.ERROR_INVALID_OPERATION || status==Visualizer.ERROR_DEAD_OBJECT)
            throw new MediaWaveCapture.NotReady("platform visualizer "+operation+" status="+status);
        throw new IllegalStateException("Visualizer refused "+operation);
    }
}
