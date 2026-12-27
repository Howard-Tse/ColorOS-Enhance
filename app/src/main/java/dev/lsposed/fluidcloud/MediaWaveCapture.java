package dev.lsposed.fluidcloud;

import java.util.ArrayDeque;
import java.util.function.BiConsumer;
import java.util.function.LongConsumer;
import java.util.function.ToIntFunction;

/** One serialized worker and effect, bounded user capture interval; no UI-thread audio calls. */
final class MediaWaveCapture {
    record Request(int uid,int session,int route,int player,boolean allowOutputMix,boolean legacyPrivate,
                   MediaWaveOutput output,boolean routedToA2dp,boolean allowPlaybackCopy,int revision,
                   MediaWaveTracks group,boolean spatialized) {
        Request(int uid,int session,int route,int player,boolean allowOutputMix,boolean legacyPrivate,
                MediaWaveOutput output,boolean routedToA2dp,boolean allowPlaybackCopy,int revision,MediaWaveTracks group) {
            this(uid,session,route,player,allowOutputMix,legacyPrivate,output,routedToA2dp,allowPlaybackCopy,revision,group,false);
        }
        Request(int uid,int session,int route,int player,boolean allowOutputMix,boolean legacyPrivate,
                MediaWaveOutput output,boolean routedToA2dp,boolean allowPlaybackCopy,int revision) {
            this(uid,session,route,player,allowOutputMix,legacyPrivate,output,routedToA2dp,allowPlaybackCopy,revision,null);
        }
        Request(int uid,int session,int route,int player,boolean allowOutputMix,boolean legacyPrivate,
                MediaWaveOutput output,boolean routedToA2dp,boolean allowPlaybackCopy) {
            this(uid,session,route,player,allowOutputMix,legacyPrivate,output,routedToA2dp,allowPlaybackCopy,0);
        }
        Request(int uid,int session,int route){this(uid,session,route,0);}
        Request(int uid,int session,int route,int player){this(uid,session,route,player,false);}
        Request(int uid,int session,int route,int player,boolean allowOutputMix){
            this(uid,session,route,player,allowOutputMix,false,MediaWaveOutput.UNKNOWN,false,false);
        }
        Request {
            if(uid<0 || session<0 || session==0 && (!allowPlaybackCopy || legacyPrivate))
                throw new IllegalArgumentException("A scoped media source is required");
            if (group != null && (spatialized || legacyPrivate || !allowPlaybackCopy || group.blocker() != null
                    || session != group.tracks().getFirst().session()))
                throw new IllegalArgumentException("Invalid scoped playback group");
            if(legacyPrivate || session==0 || group!=null || spatialized)allowOutputMix=false;
        }
        boolean requiresSessionCopy() { return group != null || spatialized; }
        String summary() {
            if (spatialized) return "tracks=1 sessions=1 mode=spatial-copy";
            return group == null ? "tracks=1 sessions=1 mode=single" : group.summary();
        }
        boolean sameCopyScope(Request next) {
            if (next == null || spatialized != next.spatialized || group == null && next.group == null || uid != next.uid
                    || session <= 0 || session != next.session || revision != next.revision
                    || route != next.route || output == MediaWaveOutput.UNKNOWN || output != next.output
                    || routedToA2dp != next.routedToA2dp || !allowPlaybackCopy || !next.allowPlaybackCopy
                    || legacyPrivate || next.legacyPrivate) return false;
            return (group == null ? java.util.List.of(session) : group.sessions())
                    .equals(next.group == null ? java.util.List.of(next.session) : next.group.sessions());
        }
    }
    interface Scheduler {
        void post(Runnable action,long delay);void remove(Runnable action);
        default long now(){return System.nanoTime()/1_000_000L;}
    }
    interface Source extends AutoCloseable {
        MediaWaveLevels read() throws Exception;
        default boolean sessionCopy() { return false; }
        default int fftSize() { return MediaWaveSpectrum.SIZE; }
        /** No new audible-time frame yet; keep the last presentation, not a zero sample. */
        default boolean buffering(){return false;}
        default Timing takeTiming() { return Timing.IMMEDIATE; }
        @Override void close();
    }
    record Timing(int alignmentMs, MediaWaveLevels alignedSeed, boolean reset) {
        private static final Timing IMMEDIATE = new Timing(0, null, false);
    }
    enum Route {
        SAFE, SAFE_OUTPUT_MIX, SAFE_RETAINED_VISUALIZER, WAIT, UNSAFE, EFFECT_CONFLICT, EFFECT_BUSY;
        boolean canOpen() { return this == SAFE || this == SAFE_OUTPUT_MIX || this == SAFE_RETAINED_VISUALIZER; }
    }
    interface Backend {
        boolean safe(Request request) throws Exception;
        default Route route(Request request)throws Exception{return safe(request)?Route.SAFE:Route.WAIT;}
        Source open(Request request) throws Exception;
    }
    /** A bounded retry is permitted only for transient native initialization/readiness. */
    static class NotReady extends Exception {
        NotReady(Throwable cause){this(cause.getClass().getSimpleName(),cause);}
        NotReady(String reason,Throwable cause){super(reason,cause);}
        NotReady(String reason){super(reason);}
    }
    /** The backend has retired this session copy. Recheck the route before opening an effect. */
    static final class CopyFailed extends NotReady {
        CopyFailed(String reason) { super(reason); }
    }
    private static final int[] RETRY_MS={180,360,720,1440,2000};
    static final int MAX_ALIGNMENT_MS = 3000;
    private static final int MAX_DELAYED_LEVELS =
            (MediaWaveOptions.DELAY_MAX_MS + MAX_ALIGNMENT_MS) / MediaWaveOptions.INTERVAL_MIN_MS + 2;
    private record DelayedLevels(long due, MediaWaveLevels levels) { }
    private final Scheduler worker;
    private final Backend backend;
    private final BiConsumer<Long,MediaWaveLevels> output;
    private final BiConsumer<Long,String> fallback;
    private final java.util.function.Consumer<Throwable> failure;
    private final ToIntFunction<Request> displayDelay;
    private final LongConsumer interrupted;
    private final ArrayDeque<DelayedLevels> delayed=new ArrayDeque<>();
    private volatile long generation;
    private Request requested,failed;
    private Request budgetKey;
    private int retries;
    private long healthySince=-1;
    private long bufferingSince=-1;
    private Source source;
    private long sourceTicket;
    private long fallbackTicket;
    private Runnable pending;
    private Runnable delivery;
    private int queuedDelay, queuedAlignment;
    private boolean presenting;
    private volatile int intervalMs = MediaWaveOptions.DEFAULTS.intervalMs();
    void interval(int value) {
        intervalMs = Math.max(MediaWaveOptions.INTERVAL_MIN_MS, Math.min(MediaWaveOptions.INTERVAL_MAX_MS, value));
    }
    MediaWaveCapture(Scheduler worker,Backend backend,BiConsumer<Long,MediaWaveLevels> output,BiConsumer<Long,String> fallback){
        this(worker,backend,output,fallback,error->{});
    }
    MediaWaveCapture(Scheduler worker,Backend backend,BiConsumer<Long,MediaWaveLevels> output,
                     BiConsumer<Long,String> fallback,java.util.function.Consumer<Throwable> failure){
        this(worker,backend,output,fallback,failure,request->0);
    }
    MediaWaveCapture(Scheduler worker,Backend backend,BiConsumer<Long,MediaWaveLevels> output,
                     BiConsumer<Long,String> fallback,java.util.function.Consumer<Throwable> failure,
                     ToIntFunction<Request> displayDelay){
        this(worker,backend,output,fallback,failure,displayDelay,ticket->{});
    }
    MediaWaveCapture(Scheduler worker,Backend backend,BiConsumer<Long,MediaWaveLevels> output,
                     BiConsumer<Long,String> fallback,java.util.function.Consumer<Throwable> failure,
                     ToIntFunction<Request> displayDelay,LongConsumer interrupted){
        this.worker=worker;this.backend=backend;this.output=output;this.fallback=fallback;
        this.failure=failure;this.displayDelay=displayDelay;this.interrupted=interrupted;
    }
    // Called on main. Invalidate an in-flight route check before posting its cancellation.
    long request(Request next){
        long ticket=++generation;
        worker.post(()->begin(ticket,next),0);return ticket;
    }
    long generation(){return generation;}
    private void begin(long ticket,Request next){
        if(ticket!=generation)return;
        // A change in track count alone need not tear down the same scoped AudioRecord.
        // Invalidate queued samples, then recheck all native tracks before reusing it.
        Source retained = null;
        if (source != null && sourceTicket == ticket - 1 && requested.sameCopyScope(next)
                && source.sessionCopy() && !next.equals(failed)) {
            retained = source;
            source = null;
        }
        stop();requested=next;presenting=false;
        if(next==null)return;
        if(next.equals(failed)){notifyFallback(ticket,"unavailable");return;}
        if(!next.equals(budgetKey)){budgetKey=next;retries=0;}
        acquire(ticket,next,retained);
    }
    private void acquire(long ticket,Request next,Source retained){
        try{
            if(ticket!=generation)return;
            Route route=backend.route(next);
            if(ticket!=generation)return;
            if(route==Route.EFFECT_CONFLICT || route==Route.SAFE_OUTPUT_MIX && !next.allowOutputMix()){
                notifyFallback(ticket,"audio effect compatibility");
                return;
            }
            if(route==Route.UNSAFE || route==Route.EFFECT_BUSY){
                // The retry never opens an unapproved effect. Leave the renderer
                // at rest during this finite startup window to keep capsule geometry.
                String reason=route==Route.UNSAFE?"unsafe audio route":"audio effect release pending";
                stop();
                retry(ticket,next,reason);return;
            }
            if(!route.canOpen()){retry(ticket,next,"audio route not ready");return;}
            if(ticket!=generation)return;
            source=retained!=null ? retained : backend.open(next);
            retained=null;
            sourceTicket=ticket;
            if(source==null)throw new IllegalStateException("No visualizer");
            if(ticket!=generation){stop();return;}
            sample(ticket);
        }catch(CopyFailed error){fail(ticket,error.getMessage());}
        catch(NotReady error){stop();retry(ticket,next,"audio engine not ready: "+error.getMessage());}
        catch(Exception|LinkageError error){failure.accept(error);fail(ticket,"audio visualization unavailable");}
        finally { if (retained != null) close(retained); }
    }
    private void retry(long ticket,Request next,String reason){
        if(ticket!=generation)return;
        if(retries>=RETRY_MS.length){fail(ticket,reason);return;}
        // No background polling after this short startup window. Every attempt must
        // positively pass the route check again before it may create a private effect.
        int delay=RETRY_MS[retries++];pending=()->acquire(ticket,next,null);worker.post(pending,delay);
    }
    private void sample(long ticket){
        if(ticket!=generation){if(sourceTicket==ticket)stop();return;}
        try{
            MediaWaveLevels levels=source.read();
            if(levels==null)throw new IllegalStateException("No measurement");
            if(ticket!=generation){stop();return;}
            long now=worker.now();
            if(source.buffering()){
                if(bufferingSince<0)bufferingSince=now;
                if(now-bufferingSince>3500)throw new IllegalStateException("Capture timeline did not settle");
                pending=()->sample(ticket);worker.post(pending,intervalMs);return;
            }
            bufferingSince=-1;
            if(healthySince<0)healthySince=now;
            else if(now-healthySince>=60000){retries=0;healthySince=now;}
            Timing timing = source.takeTiming();
            int extraDelay = displayDelay.applyAsInt(requested);
            int alignment = Math.clamp(timing.alignmentMs(), 0, MAX_ALIGNMENT_MS);
            if (timing.reset() || queuedDelay != extraDelay || queuedAlignment != alignment) {
                clearPresentation();
                queuedDelay = extraDelay;
                queuedAlignment = alignment;
            }
            if (timing.alignedSeed() != null) queuePresentation(ticket, now, timing.alignedSeed(), extraDelay);
            queuePresentation(ticket, now, levels, alignment + extraDelay);
            pending=()->sample(ticket);worker.post(pending,intervalMs);
        }catch(NotReady error){
            // Do not re-enable a shared effect in place. Release this handle, recheck
            // the actual route, and use the same finite budget as startup readiness.
            if(ticket==generation && presenting){
                presenting=false;
                interrupted.accept(ticket);
            }
            stop();
            if (error instanceof CopyFailed && requested.requiresSessionCopy()) {
                fail(ticket, (requested.spatialized() ? "spatial" : "group") + " PCM unavailable: " + error.getMessage());
            } else if (ticket == generation && error instanceof CopyFailed && requested.session() > 0) {
                // A change of source is independent of the bounded startup retries.
                pending = () -> acquire(ticket, requested, null);
                worker.post(pending, 0);
            } else retry(ticket,requested,"audio data not ready: "+error.getMessage());
        }catch(Exception|LinkageError error){failure.accept(error);fail(ticket,"audio data unavailable");}
    }
    private void queuePresentation(long ticket,long now,MediaWaveLevels levels,int delay){
        if(delay==0){
            publish(ticket,levels);
            return;
        }
        // One timer services audio alignment and the user's extra delay, so a
        // computed frame can be delivered between two capture reads.
        if(delayed.size()==MAX_DELAYED_LEVELS)delayed.removeFirst();
        delayed.addLast(new DelayedLevels(now+delay,levels));
        if(delivery==null)scheduleDelivery(ticket,now);
    }
    private void scheduleDelivery(long ticket,long now){
        delivery=()->deliver(ticket);
        worker.post(delivery,Math.max(0,delayed.getFirst().due()-now));
    }
    private void deliver(long ticket){
        delivery=null;
        if(ticket!=generation || displayDelay.applyAsInt(requested)!=queuedDelay){
            clearPresentation();
            return;
        }
        long now=worker.now();
        DelayedLevels newest=null;
        while(!delayed.isEmpty() && delayed.getFirst().due()<=now)newest=delayed.removeFirst();
        if(newest!=null)publish(ticket,newest.levels());
        if(!delayed.isEmpty())scheduleDelivery(ticket,now);
    }
    private void publish(long ticket,MediaWaveLevels levels){
        if(ticket!=generation)return;
        // Permit another fallback after custom output has actually resumed.
        fallbackTicket=0;
        presenting=true;
        output.accept(ticket,levels);
    }
    private void clearPresentation(){
        if(delivery!=null){worker.remove(delivery);delivery=null;}
        delayed.clear();
    }
    private void fail(long ticket,String reason){
        if(ticket==generation){failed=requested;stop();notifyFallback(ticket,reason);}
        else if(sourceTicket==ticket)stop();
    }
    private void notifyFallback(long ticket,String reason){
        if(ticket==generation&&fallbackTicket!=ticket){fallbackTicket=ticket;fallback.accept(ticket,reason);}
    }
    private void stop(){
        healthySince=-1;
        bufferingSince=-1;
        clearPresentation();
        if(pending!=null){worker.remove(pending);pending=null;}
        Source previous=source;source=null;
        if(previous!=null)close(previous);
    }
    private static void close(Source previous) {
        try{previous.close();}catch(RuntimeException|LinkageError ignored){/* Already failing closed. */}
    }
}
