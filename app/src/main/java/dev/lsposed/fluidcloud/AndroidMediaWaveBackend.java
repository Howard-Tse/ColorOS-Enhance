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

/** Runs only on the capture worker. Output mix sampling requires explicit opt-in. */
final class AndroidMediaWaveBackend implements MediaWaveCapture.Backend {
    private record ApprovedCapture(MediaWaveCapture.Request request, AudioFlingerWaveRoute.Assessment assessment) { }
    private final IBinder audio;
    private final java.util.function.Supplier<MediaWaveOptions> options;
    private final java.util.function.Consumer<String> diagnostic;
    private final java.util.function.Consumer<String> acquisition;
    private final java.util.function.Supplier<MediaWaveOutput> policyOutput;
    private final Context host;
    private MediaWaveCapture.Request diagnosticRequest;
    private ApprovedCapture approved;
    private MediaWaveCapture.Request copyUnavailable;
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
        if(!request.equals(diagnosticRequest)){diagnosticRequest=request;copyUnavailable=null;requestNumber++;checkNumber=0;}
        checkNumber++;
        approved=null;
        try{
            String live = snapshot();
            var assessment = request.session() == 0
                    ? AudioFlingerWaveRoute.assessForScopedCopy(live, request.uid(), request.routedToA2dp())
                    : AudioFlingerWaveRoute.assess(live, request.uid(), request.session(),
                            request.allowOutputMix(), request.legacyPrivate(), request.routedToA2dp());
            presentationOutput=request.output();
            if(presentationOutput==MediaWaveOutput.UNKNOWN)presentationOutput=policyOutput.get();
            if(assessment.route().canOpen())approved=new ApprovedCapture(request,assessment);
            diagnostic.accept("Media wave route check: request="+requestNumber+" check="+checkNumber+" "+assessment.route()+" "+assessment.reason());
            acquisition.accept("route="+assessment.route()+" reason="+assessment.reason()+assessment.output()
                    +" mode="+(request.session()==0?"scoped-copy":request.legacyPrivate()?"legacy-private":
                    options.get().mixCompatibility()?"protected-with-mix":"protected-private")
                    +" mix-eligible="+request.allowOutputMix()
                    +" output="+presentationOutput
                    +" output-source="+(request.output()==MediaWaveOutput.UNKNOWN?"media-policy":"track")
                    +" a2dp-track="+request.routedToA2dp()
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
    private String snapshot()throws Exception{
        ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
        try(var read=pipe[0];var write=pipe[1]){
            audio.dumpAsync(write.getFileDescriptor(),new String[0]);write.close();
            var poll=new StructPollfd();poll.fd=read.getFileDescriptor();poll.events=(short)OsConstants.POLLIN;
            var descriptors=new StructPollfd[]{poll};var bytes=new ByteArrayOutputStream(32768);byte[] buffer=new byte[4096];
            long deadline=SystemClock.uptimeMillis()+250;
            while(bytes.size()<=262144){
                long remaining=deadline-SystemClock.uptimeMillis();
                if(remaining<=0 || Os.poll(descriptors,(int)remaining)==0)throw new MediaWaveCapture.NotReady("audio route snapshot timed out");
                if((poll.revents&(OsConstants.POLLERR|OsConstants.POLLNVAL))!=0)throw new MediaWaveCapture.NotReady("audio route snapshot pipe failed");
                int size=Os.read(read.getFileDescriptor(),buffer,0,buffer.length);
                if(size==0)return bytes.toString(StandardCharsets.UTF_8);
                bytes.write(buffer,0,size);
            }
            throw new MediaWaveCapture.NotReady("audio route snapshot exceeds size limit");
        }
    }
    @Override public MediaWaveCapture.Source open(MediaWaveCapture.Request request)throws MediaWaveCapture.NotReady{
        ApprovedCapture capture=approved;approved=null;
        if(capture==null || !capture.request().equals(request))throw new MediaWaveCapture.NotReady("Audio route changed");
        boolean outputMix=capture.assessment().route()==MediaWaveCapture.Route.SAFE_OUTPUT_MIX;
        boolean retainedVisualizer=capture.assessment().route()==MediaWaveCapture.Route.SAFE_RETAINED_VISUALIZER;
        if(outputMix && (!request.allowOutputMix() || !options.get().mixCompatibility()))
            throw new MediaWaveCapture.NotReady("Output mix disabled");
        int pcmRate=capture.assessment().samplingRateHz();
        int copySession=request.session()==0 ? capture.assessment().matchedSession() : request.session();
        if(host!=null && AndroidMediaWaveLoopback.eligible(request,pcmRate) && !request.equals(copyUnavailable)){
            try{
                var source=AndroidMediaWaveLoopback.open(host,request,copySession,options,reason->{
                    copyUnavailable=request;
                    acquisition.accept("long-window fallback="+reason);
                });
                if(source!=null){
                    acquisition.accept("capture="+(request.session()==0?"verified-uid-session":"session")
                            +"-pcm-copy analysis-rate=48000 mixer-rate="+pcmRate);
                    return source;
                }
                copyUnavailable=request;
                acquisition.accept("long-window fallback=system audio permission unavailable");
            }catch(ReflectiveOperationException | RuntimeException | LinkageError unavailable){
                copyUnavailable=request;
                acquisition.accept("long-window fallback="+unavailable.getClass().getSimpleName());
            }
        }
        // Without a reported private session, the copy above is the only allowed route.
        if(request.session()==0)throw new MediaWaveCapture.NotReady("scoped PCM without private session unavailable");
        if(outputMix){
            diagnostic.accept("Media wave capture: compatible output mix");
            MediaWaveCapture.Source source=platformVisualizer(0,null); // Android chooses the music output for session 0.
            acquisition.accept("capture=output-mix-visualizer");
            return source;
        }
        // The allow-listed private PCM route has already been checked by the worker.
        // Newer AIDL engines expose their visual-only latency and can avoid their
        // broken wrapped capture window. Unsupported older engines keep the API path.
        try {
            MediaWaveCapture.Source fresh = pcmRate > 0
                    ? AndroidMediaWavePcm.open(request.session(), pcmRate, options, diagnostic, retainedVisualizer) : null;
            if (fresh != null) {
                acquisition.accept("capture=private-pcm rate="+pcmRate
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
        MediaWaveCapture.Source source=platformVisualizer(request.session(),diagnostic);
        acquisition.accept("capture=private-platform-visualizer");
        return source;
    }
    private MediaWaveCapture.Source platformVisualizer(int session,java.util.function.Consumer<String> trace)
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
        return configure(visualizer, options, trace);
    }
    static MediaWaveCapture.Source configure(Visualizer visualizer,java.util.function.Supplier<MediaWaveOptions> options)throws MediaWaveCapture.NotReady{
        return configure(visualizer, options, null);
    }
    private static MediaWaveCapture.Source configure(Visualizer visualizer,
            java.util.function.Supplier<MediaWaveOptions> options,
            java.util.function.Consumer<String> diagnostic) throws MediaWaveCapture.NotReady {
        try{
            int[] range=Visualizer.getCaptureSizeRange();
            int size=MediaWaveSpectrum.SIZE;
            if(range.length<2 || range[0]>size || range[1]<size)throw new IllegalStateException("FFT capture size unavailable");
            // Another client can acquire the effect after the route snapshot.
            if(visualizer.getEnabled())throw new MediaWaveCapture.NotReady("Visualizer already enabled");
            require(visualizer.setCaptureSize(size),"capture size");
            require(visualizer.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED),"scaling");
            require(visualizer.setEnabled(true),"activation");
            return new MediaWaveCapture.Source(){
                private final byte[] samples=new byte[size];
                private int rate;
                private MediaWaveBands bands;
                private MediaWaveSpectrum spectrum;
                private MediaWaveSpectrum previousSpectrum;
                private int traceReads;
                private MediaWaveInputTrace inputTrace;
                private byte[] traceWaveform;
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
                        previousSpectrum = traceReads > 0 && rate == actual ? spectrum : null;
                        spectrum = new MediaWaveSpectrum(actual, selectedBands);
                        rate = actual;
                        bands = selectedBands;
                    }
                    try{
                        if(visualizer.getFft(samples)!=Visualizer.SUCCESS || !visualizer.getEnabled())throw new MediaWaveCapture.NotReady("FFT not ready");
                    }catch(IllegalStateException state){throw new MediaWaveCapture.NotReady(state);}
                    int sensitivity = currentOptions.sensitivityPercent();
                    MediaWaveLevels levels = spectrum.read(samples, sensitivity);
                    if(tracing){
                        if(inputTrace==null)inputTrace=new MediaWaveInputTrace(diagnostic);
                        if(traceWaveform==null)traceWaveform=new byte[size];
                        byte[] observed=null;
                        try{if(visualizer.getWaveForm(traceWaveform)==Visualizer.SUCCESS)observed=traceWaveform;}
                        catch(RuntimeException ignored){/* Diagnostics cannot fail a valid FFT capture. */}
                        long now=SystemClock.uptimeMillis();inputTrace.read(now,now-began,samples,observed,levels,currentOptions);
                    }else{inputTrace=null;traceWaveform=null;}
                    if (traceReads > 0 && (--traceReads == 0 || !levels.isSilent())) {
                        // Compare the same real FFT under both mappings. Only normalized bar
                        // heights are logged, once per mapping change when diagnostics are enabled.
                        String previous = previousSpectrum == null ? "" : " previous="
                                + percentLevels(previousSpectrum.read(samples, sensitivity));
                        diagnostic.accept("Media wave bands rateHz=" + actual / 1000 + " edges=" + selectedBands.encode()
                                + " bins=" + spectrum.binSummary() + " levels=" + percentLevels(levels) + previous);
                        previousSpectrum = null;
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
