package dev.lsposed.fluidcloud;

import android.app.KeyguardManager;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.session.MediaController;
import android.media.MediaMetadata;
import android.graphics.Bitmap;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.SparseIntArray;
import android.view.Choreographer;
import android.view.View;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedInterface;

/** Single shared audio owner for OEM, shade and module-presented capsule views. */
final class MediaWaveFeature {
    private static final long TRACK_HANDOFF_GRACE_MS = 360;
    private final HookEntry module;
    private final MediaWaveTrace trace;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final MediaWaveSource source;
    private final Field devices;
    private final SparseIntArray outputTypes=new SparseIntArray();
    private final Method token,packageName,clientUid,sessionId,playerState,playerInterface,isSpatialized;
    private final ArrayList<NativeMediaWave> plugins=new ArrayList<>();
    private final MediaWaveArtworkTransition artwork = new MediaWaveArtworkTransition(main, () -> {
        for (var plugin : plugins) plugin.invalidate();
    });
    private final Set<Object> cards=Collections.newSetFromMap(new WeakHashMap<>());
    private final MediaWaveEnvelope envelope=new MediaWaveEnvelope();
    private LockMediaTemplate template;
    private LockCapsuleSurface lockTarget;
    private String stillPlayer;
    private MediaWaveLevels still;
    private long frozenAt, settleStart, ambientAt, stockStart;
    private volatile MediaWaveOptions options=MediaWaveOptions.DEFAULTS;
    private final MediaWaveContinuity continuity=new MediaWaveContinuity();
    private final Runnable refresh=this::refresh;
    private final MediaWaveFrameClock frameClock = new MediaWaveFrameClock();
    private final Choreographer.FrameCallback frame = this::frame;
    private final Runnable missingTrack=this::missingTrack;
    private final Runnable finishGroupHandoff = this::finishGroupHandoff;
    private boolean holdingGroupFrame, drawReported;
    private final Runnable finishPlaybackStop = () -> {
        ended = true;
        retireOutput();
        changed();
    };
    private WeakReference<Object> owner=new WeakReference<>(null);
    private Context context;
    private AudioManager audio;
    private MediaController media;
    private WeakReference<Bitmap> artworkSource = new WeakReference<>(null);
    private MediaSession.Token selected,destroyed;
    private String selectedPlayer;
    private boolean singlePlayer;
    private List<AudioPlaybackConfiguration> playbacks=List.of();
    private boolean enabled,listening,screenReady,playing,resting,ended,queued,rendering,blocked,waitingTrack,waitingVisibility;
    private boolean captureUnavailable;
    private int uid=-1,routeEpoch;
    private long lastScreenCheck;
    private MediaWaveCapture.Request request;
    private Run run;
    private String diagnostic;
    private String playbackBlocker, lastCaptureWait;
    private MediaController.Callback mediaCallback;
    private final AudioManager.AudioPlaybackCallback playbackCallback=new AudioManager.AudioPlaybackCallback(){
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configurations){playbacks=List.copyOf(configurations);changed();}
    };
    private final AudioDeviceCallback deviceCallback=new AudioDeviceCallback(){
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added){
            if(!listening)return;
            boolean changed=false;
            for(var device:added){
                // The analysis copy creates its own virtual port without changing playback.
                if(!device.isSink() || device.getType()==AudioDeviceInfo.TYPE_REMOTE_SUBMIX)continue;
                outputTypes.put(device.getId(),device.getType());
                changed=true;
            }
            if(changed)routeChanged();
        }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed){
            if(!listening)return;
            boolean changed=false;
            for(var device:removed){
                if(outputTypes.indexOfKey(device.getId())<0)continue;
                outputTypes.delete(device.getId());
                changed=true;
            }
            if(changed)routeChanged();
        }
    };
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent intent){
            screenState(Intent.ACTION_USER_PRESENT.equals(intent.getAction())
                    || !Intent.ACTION_SCREEN_OFF.equals(intent.getAction()) && unlocked());
        }
    };
    MediaWaveFeature(HookEntry module,ClassLoader loader)throws ReflectiveOperationException{
        this.module=module;
        trace=new MediaWaveTrace(module::info);
        source=new MediaWaveSource(name->Reflect.type(loader,name));
        token=source.data.getMethod("getToken");
        packageName=Reflect.method(source.data,"getPackageName",String.class);
        clientUid=Reflect.method(AudioPlaybackConfiguration.class,"getClientUid",int.class);
        sessionId=Reflect.method(AudioPlaybackConfiguration.class,"getSessionId",int.class);
        playerState=Reflect.method(AudioPlaybackConfiguration.class,"getPlayerState",int.class);
        Method identity;
        try{identity=Reflect.method(AudioPlaybackConfiguration.class,"getPlayerInterfaceId",int.class);}
        catch(NoSuchMethodException older){identity=null;}
        playerInterface=identity;
        Method spatial;
        try{spatial=Reflect.method(AudioPlaybackConfiguration.class,"isSpatialized",boolean.class);}
        catch(NoSuchMethodException | RuntimeException | LinkageError unavailable){spatial=null;}
        isSpatialized=spatial;
        devices=Reflect.field(AudioPlaybackConfiguration.class,"mDeviceIds",int[].class);
    }
    void installLegacySource(){
        if(source.legacyUpdate==null)return;
        module.hook(source.legacyUpdate).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
            Object result=chain.proceed();
            Object sender=chain.getThisObject();
            if(Looper.myLooper()==Looper.getMainLooper())legacyMediaChanged(sender);
            else main.post(()->legacyMediaChanged(sender));
            return result;
        });
    }
    private void legacyMediaChanged(Object sender){
        if(owner.get()==sender && (!enabled || blocked))return;
        try{nativeMediaChanged(sender);}
        catch(RuntimeException|LinkageError error){unavailable("Legacy media source unavailable");}
    }
    void nativeMediaChanged(Object value){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(()->nativeMediaChanged(value));return;}
        owner=new WeakReference<>(value);
        if(context==null)context(source.context(value));
        if(enabled){selectMedia();changed();}
    }
    void context(Context value){
        if(context==null && value!=null){context=value;configurationChanged();}
    }
    NativeMediaWave addPlugin(ClassLoader loader,View root)throws ReflectiveOperationException{
        var plugin=new NativeMediaWave(module,root,loader,this);
        try{plugin.install();plugin.enabled(enabled);plugins.add(plugin);changed();return plugin;}
        catch(RuntimeException|LinkageError error){plugin.close();throw error;}
    }
    void removePlugin(NativeMediaWave plugin){if(plugin!=null){plugin.close();plugins.remove(plugin);changed();}}
    void card(Object controller,boolean visible){
        if(visible)cards.add(controller);else cards.remove(controller);
        if(enabled){checkScreen(true);refresh();}
    }
    void configurationChanged(){
        if(Looper.myLooper()!=Looper.getMainLooper()){main.post(this::configurationChanged);return;}
        template = null;
        var previous = options;
        var previousLook = previous.appearance();
        options=module.config.extras().waveOptions();envelope.configure(options);
        if (previousLook.albumTint() != options.appearance().albumTint()) refreshArtwork();
        if (!previousLook.equals(options.appearance())) {
            for (var plugin : plugins) plugin.reconfigure();
        }
        if(run!=null)run.loop.interval(options.intervalMs());
        boolean next=module.config.realtimeMediaWave();
        if(next!=enabled){
            enabled=next;blocked=false;captureUnavailable=false;
            if(!next){
                // Cancel audio before touching optional native UI/receiver contracts.
                releaseCaptureRun();
                try{stopListening();}finally{stopOutput();}
            }
            for(var plugin:plugins)try{plugin.enabled(next);}
            catch(RuntimeException|LinkageError error){unavailable("Native waveform hook unavailable");}
        }
        if(previous.restOnFailure() && !options.restOnFailure() && enabled && !canPrepare())stopOutput();
        if(enabled && !blocked && context!=null && !listening && !captureUnavailable)startListening();
        if(enabled && !blocked){selectMedia();changed();}
    }
    private void startListening(){
        try{
            screenReady=unlocked();
            IntentFilter filter=new IntentFilter();filter.addAction(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);filter.addAction(Intent.ACTION_USER_PRESENT);
            context.registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED);
            listening=true;
            audio=context.getSystemService(AudioManager.class);if(audio==null)throw new IllegalStateException("No audio manager");
            audio.registerAudioPlaybackCallback(playbackCallback,main);audio.registerAudioDeviceCallback(deviceCallback,main);
            ensureRun();Run current=run;
            current.handler.post(()->{
                try{if(!enabled || run!=current)return;var initial=audio.getActivePlaybackConfigurations();main.post(()->{if(run==current && enabled){playbacks=List.copyOf(initial);changed();}});}
                catch(RuntimeException|LinkageError error){main.post(()->{
                    if(run==current)captureUnavailable("Playback configuration access unavailable",error);
                });}
            });
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            captureUnavailable("Media waveform capture setup unavailable",error);
        }
    }
    private void releaseCaptureRun(){
        cancelGroupHandoff();
        Run previous=run;run=null;request=null;cancelTrackWait();
        if(previous!=null){previous.bluetooth.close();previous.loop.request(null);previous.thread.quitSafely();}
    }
    private boolean unlocked(){
        KeyguardManager keyguard=context.getSystemService(KeyguardManager.class);
        return keyguard!=null && !keyguard.isKeyguardLocked() && interactive();
    }
    private boolean interactive() {
        PowerManager power = context.getSystemService(PowerManager.class);
        return power != null && power.isInteractive();
    }
    void installKeyguardObserver(ClassLoader loader) {
        try {
            Class<?> keyguard = Reflect.type(loader, "com.android.systemui.statusbar.policy.KeyguardStateControllerImpl");
            Method update = Reflect.method(keyguard, "notifyKeyguardState", void.class, boolean.class, boolean.class);
            module.hook(update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (enabled && context != null && Looper.myLooper() == main.getLooper()) {
                    boolean showing = (boolean) chain.getArg(0);
                    boolean ready = !showing && interactive();
                    if (screenReady != ready) screenState(ready);
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Firmware without this callback still sends the screen broadcasts.
        }
    }
    void rememberTemplate(View pill) {
        template = null;
        if (pill == null) return;
        try {
            for (var plugin : plugins) {
                template = plugin.lockTemplate(pill);
                if (template != null) return;
            }
        } catch (RuntimeException | LinkageError unavailable) {
            template = null;
        }
    }
    LockMediaTemplate lockTemplate() { return template; }
    NativeMediaWave.LockSlot lockSlot(View pill, String player, boolean singleMediaPlayer) {
        for (var plugin : plugins) {
            var slot = plugin.lockSlot(pill, player, singleMediaPlayer);
            if (slot != null) return slot;
        }
        return null;
    }
    private void freeze() {
        if (!module.lockOptions.enabled() || selectedPlayer == null) return;
        MediaWaveLevels snapshot = envelope.snapshot();
        stillPlayer = selectedPlayer;
        still = snapshot;
        frozenAt = SystemClock.elapsedRealtime();
        settleStart = 0;
    }
    MediaWaveLevels stillFor(String player,int count) {
        return still != null && still.size()==count && player.equals(stillPlayer) ? still : null;
    }
    void ambientChanged(boolean ambient) {
        ambientAt = ambient ? SystemClock.elapsedRealtime() : 0;
        stockStart = 0;
    }
    long startStockSettling() {
        long now = SystemClock.elapsedRealtime();
        if (ambientAt == 0 || now-ambientAt >= 1500) return 0;
        if (stockStart == 0) stockStart = now;
        return now-stockStart < 300 ? stockStart : 0;
    }
    long startSettling() {
        long now = SystemClock.elapsedRealtime();
        // ColorOS can delay attachment during the wallpaper transition. Start once
        // at the first ambient draw and never replay it after a long suspension.
        if (settleStart == 0 && now-frozenAt < 1500) settleStart = now;
        return settleStart;
    }
    void lockTarget(LockCapsuleSurface next) {
        if (lockTarget == next) return;
        if (lockTarget != null) freeze();
        lockTarget = next;
        if (next == null && !screenReady) {
            cancelCapture();
            suspendMotion();
        }
        changed();
    }
    private boolean lockVisible() {
        return lockTarget != null && lockTarget.acceptsWave(selectedPlayer) && module.lockOptions.lock();
    }
    private boolean capsuleAvailable() { return (screenReady || lockVisible()) && cards.isEmpty(); }
    private void screenState(boolean ready) {
        boolean changed = ready != screenReady;
        if (changed && !ready) freeze();
        if (ready || !interactive()) lockTarget(null);
        screenReady = ready;
        lastScreenCheck = SystemClock.uptimeMillis();
        if (changed && !ready && retainsIdleWave() && !options.holdPaused()) envelope.reset();
        refresh();
        if (changed) for (var plugin : plugins) plugin.invalidate();
    }
    private void checkScreen(boolean immediate){
        // A SystemUI restart can miss USER_PRESENT even though keyguard has gone away.
        // Reconcile on existing state/input events, never on waveform frames or a timer.
        long now=SystemClock.uptimeMillis();
        if(!screenReady && context!=null && (immediate || now-lastScreenCheck>=1000)){
            lastScreenCheck=now;screenReady=unlocked();
        }
    }
    private void stopListening(){
        boolean previous=listening;listening=false;
        if(previous){
            if(audio!=null){
                try{audio.unregisterAudioPlaybackCallback(playbackCallback);}catch(RuntimeException|LinkageError ignored){ }
                try{audio.unregisterAudioDeviceCallback(deviceCallback);}catch(RuntimeException|LinkageError ignored){ }
            }
            try{context.unregisterReceiver(screen);}catch(IllegalArgumentException ignored){ }
        }
        playbacks=List.of();
        outputTypes.clear();
        if(media!=null)try{media.unregisterCallback(mediaCallback);}catch(RuntimeException|LinkageError ignored){ }
        media=null;selected=null;selectedPlayer=null;singlePlayer=false;
        still = null;
        stillPlayer = null;
        playing=false;resting=false;uid=-1;artworkSource.clear();artwork.update(null, false);continuity.clear();
    }
    private void selectMedia(){
        if(!enabled || !listening)return;
        Object controller=owner.get();Object chosen=controller==null?null:source.selected(controller);
        MediaSession.Token next=chosen!=null && Reflect.call(token,chosen) instanceof MediaSession.Token t?t:null;
        if(next!=null && next.equals(destroyed))next=null;
        singlePlayer=source.singlePlayer(controller);
        String player=source.playerId(chosen);
        if(java.util.Objects.equals(next,selected) && java.util.Objects.equals(player,selectedPlayer))return;
        still = null;
        stillPlayer = null;
        retireOutput();
        if(media!=null)media.unregisterCallback(mediaCallback);
        media=null;selected=next;selectedPlayer=player;playing=false;resting=false;ended=false;uid=-1;
        continuity.clear();continuity.source(next);artworkSource.clear();artwork.update(null, false);
        if(next!=null)try{
            String name=(String)Reflect.call(packageName,chosen);
            uid=context.getPackageManager().getPackageUid(name,0);
            media=new MediaController(context,next);mediaCallback=callback(media,next);media.registerCallback(mediaCallback,main);
            refreshArtwork();
            updatePlayback(media.getPlaybackState());
        }catch(Exception|LinkageError error){selected=null;selectedPlayer=null;media=null;uid=-1;continuity.clear();}
    }
    private MediaController.Callback callback(MediaController controller,MediaSession.Token identity){
        return new MediaController.Callback(){
            private boolean current(){return media==controller && java.util.Objects.equals(selected,identity);}
            @Override public void onMetadataChanged(MediaMetadata metadata) {
                if (current()) updateArtwork(metadata, true);
            }
            @Override public void onPlaybackStateChanged(PlaybackState state){
                if(!current())return;
                updatePlayback(state);
                changed();
            }
            @Override public void onSessionDestroyed(){
                if(!current())return;
                destroyed=identity;playing=false;resting=false;ended=true;retireOutput();continuity.clear();selectMedia();changed();
            }
        };
    }

    private void refreshArtwork() {
        MediaMetadata metadata = null;
        if (media != null && options.appearance().albumTint()) {
            try { metadata = media.getMetadata(); }
            catch (RuntimeException unavailable) { /* Keep the OEM color while metadata is unavailable. */ }
        }
        artworkSource.clear();
        updateArtwork(metadata, false);
    }

    private void updateArtwork(MediaMetadata metadata, boolean delay) {
        Bitmap sampled = null;
        Bitmap source = null;
        if (options.appearance().albumTint() && metadata != null) {
            for (String key : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                    MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
                try {
                    source = metadata.getBitmap(key);
                    if (source != null && source == artworkSource.get()) return;
                    sampled = MediaWaveArtwork.prepare(source);
                }
                catch (RuntimeException unavailable) { continue; }
                if (sampled != null) break;
            }
        }
        // Some players omit the image in a subsequent metadata callback. Keep the
        // previous cover until the same session sends a replacement or is retired.
        if (sampled == null && options.appearance().albumTint()) return;
        artworkSource = new WeakReference<>(source);
        artwork.update(sampled, delay);
    }

    private void updatePlayback(PlaybackState state) {
        boolean wasPlaying = playing;
        boolean wasResting = resting;
        int status = state == null ? PlaybackState.STATE_NONE : state.getState();
        playing = status == PlaybackState.STATE_PLAYING;
        boolean terminal = MediaWaveTail.terminal(status);
        boolean stopping = continuity.playback(playing, terminal);
        if (status == PlaybackState.STATE_ERROR && options.restOnFailure()) {
            main.removeCallbacks(finishPlaybackStop);
            cancelTrackWait();
            cancelCapture();
            resting = false;
            ended = false;
            captureFailed("player reported a playback error");
            return;
        }
        if (stopping && status != PlaybackState.STATE_ERROR && rendering && !ended) {
            // A track change can briefly report STOPPED or NONE on the same token.
            // Release capture at once and let the custom bars settle toward rest.
            resting = false;
            cancelTrackWait();
            envelope.awaitCapture();
            cancelCapture();
            if (!main.hasCallbacks(finishPlaybackStop)) main.postDelayed(finishPlaybackStop, TRACK_HANDOFF_GRACE_MS);
            return;
        }
        main.removeCallbacks(finishPlaybackStop);
        ended = stopping;
        resting = status == PlaybackState.STATE_PAUSED || (terminal && !ended);
        if (ended) {
            retireOutput();
        } else if (wasPlaying != playing || wasResting != resting) {
            cancelTrackWait();
            if (resting) suspendMotion();
            if (!playing) cancelCapture();
        }
    }

    private void routeChanged(){routeEpoch++;changed();}
    void changed(){if(!enabled || blocked || queued)return;queued=true;main.post(refresh);}
    private void refresh(){
        queued=false;if(!enabled || blocked)return;
        try{
            checkScreen(false);
            MediaWaveCapture.Request next=null;boolean visible=false;waitingVisibility=false;
            boolean capsuleAvailable = capsuleAvailable();
            if(run!=null && capsuleAvailable && playing && uid>=0){
                visible = lockVisible();
                if (screenReady && !visible) for(var plugin:plugins)if(!plugin.captureVisible().isEmpty()){visible=true;break;}
                if(visible)next=readPlayback();
                else waitingVisibility=true;
            }
            String wait = !capsuleAvailable || !playing ? null : waitingVisibility ? "native waveform view unavailable"
                    : visible && next == null ? playbackBlocker : null;
            if (!java.util.Objects.equals(lastCaptureWait, wait)) {
                lastCaptureWait = wait;
                if (wait != null && run != null) run.detail(DiagnosticPoint.State.WAITING, "waiting="+wait);
            }
            if(android.util.Log.isLoggable("COSMediaWave",android.util.Log.DEBUG)){
                String state="Realtime media waveform readiness listening="+listening+" screen="+screenReady
                        +" playing="+playing+" source="+(uid>=0)+" visible="+visible+" route="+(next!=null)+" card="+!cards.isEmpty()+" custom="+continuity.custom()+" renderer="+rendering+" waitView="+waitingVisibility;
                if(!state.equals(diagnostic)){diagnostic=state;module.info(state);}
            }
            if(visible && next==null && !captureUnavailable && !continuity.failed()){
                if(!waitingTrack){waitingTrack=true;main.postDelayed(missingTrack,TRACK_HANDOFF_GRACE_MS);}
            }else cancelTrackWait();
            if (!java.util.Objects.equals(next, request)) {
                boolean handoff = request != null && next != null && rendering && !resting
                        && (request.group() != null || next.group() != null);
                request=next;
                if (next != null) {
                    module.report(DiagnosticPoint.MEDIA_WAVE_CAPTURE, DiagnosticPoint.State.WAITING);
                    run.delivery.reset();
                    if (handoff) {
                        envelope.captureStarting();
                        stopFrames();
                        if (!holdingGroupFrame) {
                            holdingGroupFrame = true;
                            main.postDelayed(finishGroupHandoff, TRACK_HANDOFF_GRACE_MS);
                        }
                    } else if (rendering && !resting) envelope.awaitCapture();
                    else {
                        envelope.captureStarting();
                        stopFrames();
                    }
                    run.loop.request(next);
                } else if (run != null) {
                    cancelGroupHandoff();
                    if (wait != null) module.report(DiagnosticPoint.MEDIA_WAVE_CAPTURE, DiagnosticPoint.State.WAITING);
                    run.loop.request(null);
                }
            }
            syncVisibilityWatch();
            // Pausing or temporarily hiding the capsule releases audio, not its appearance.
            // Keep the custom renderer through native card animations and reacquisition.
            if(ended){retireOutput();return;}
            if((selected==null || uid<0) && !retainsIdleWave()){retireOutput();return;}
            if(canPrepare() || lockVisible())rendering=true;
            if (!capsuleAvailable) {
                suspendMotion();
            } else if (resting && !continuity.failed()) {
                envelope.pause(options.holdPaused());
            } else if (next == null && rendering) {
                envelope.awaitCapture();
            }
            if(rendering){
                boolean presented=lockVisible();for(var plugin:plugins)presented|=plugin.present();
                if (!presented && request != null) {
                    cancelCapture();
                    suspendMotion();
                }
                if(presented)scheduleFrame();
            }
        }catch(RuntimeException|LinkageError error){unavailable("Media waveform state unavailable");}
    }
    private void cancelTrackWait(){waitingTrack=false;main.removeCallbacks(missingTrack);}
    private void cancelGroupHandoff() {
        if (!holdingGroupFrame) return;
        holdingGroupFrame = false;
        main.removeCallbacks(finishGroupHandoff);
    }
    private void finishGroupHandoff() {
        holdingGroupFrame = false;
        if (request == null || !playing || !capsuleAvailable()) return;
        envelope.awaitCapture();
        scheduleFrame();
    }
    private void missingTrack(){
        waitingTrack=false;
        if(!enabled || blocked || !capsuleAvailable() || !playing || request!=null)return;
        if(readPlayback()!=null){changed();return;}
        if(!captureUnavailable)captureFailed(playbackBlocker);
    }
    private MediaWaveCapture.Request readPlayback(){
        try{return playback();}
        catch(RuntimeException|LinkageError error){
            captureUnavailable("Media waveform track unavailable",error);
            return null;
        }
    }
    private boolean spatialized(AudioPlaybackConfiguration config) {
        // Older builds still use the mixer path. A native SPATIALIZER alone never opts in.
        if (isSpatialized == null) return false;
        try { return (boolean) Reflect.call(isSpatialized, config); }
        catch (RuntimeException | LinkageError unavailable) { return false; }
    }
    private MediaWaveCapture.Request playback(){
        playbackBlocker=null;
        AudioPlaybackConfiguration found=null;
        boolean allowOutputMix=options.mixCompatibility();
        for(var config:playbacks){
            if((int)Reflect.call(playerState,config)!=2)continue;
            int client=(int)Reflect.call(clientUid,config);
            // A shared mixer may contain another app's audio. Keep those samples
            // out of the selected player's waveform even in compatibility mode.
            if(client!=uid){allowOutputMix=false;continue;}
            AudioAttributes attributes=config.getAudioAttributes();
            boolean capturable=attributes.getAllowedCapturePolicy()!=AudioAttributes.ALLOW_CAPTURE_BY_NONE;
            if(attributes.getUsage()!=AudioAttributes.USAGE_MEDIA)return blockedTrack("non-media track in selected session");
            if(!capturable)return blockedTrack("track disallows capture");
            if(found!=null)return groupPlayback();
            found=config;
        }
        if(found==null)return blockedTrack("no active track for selected app");
        int id=(int)Reflect.call(sessionId,found);
        boolean allowCopy=found.getAudioAttributes().getAllowedCapturePolicy()==AudioAttributes.ALLOW_CAPTURE_BY_ALL;
        if(id<=0 && options.legacyPrivate())return blockedTrack("private audio session unavailable in legacy mode");
        if(id<=0 && !allowCopy)return blockedTrack("no private session and playback copy not allowed");
        int[] ports=(int[])Reflect.get(devices,found);
        boolean spatial=spatialized(found);
        boolean a2dp=MediaWaveOutput.isSingleA2dp(ports,outputTypes::get);
        if (spatial && ports != null && ports.length > 0 && !a2dp)
            return blockedTrack("spatial track requires one A2DP output");
        // Recheck safety on resume or policy updates without changing the physical port identity.
        int revision=31*routeEpoch+continuity.epoch();
        int player=playerInterface==null?0:(int)Reflect.call(playerInterface,found);
        return new MediaWaveCapture.Request(uid,Math.max(0,id),Arrays.hashCode(ports),player,allowOutputMix,options.legacyPrivate(),
                MediaWaveOutput.resolve(ports,outputTypes::get),
                a2dp,allowCopy,revision,null,spatial);
    }
    private MediaWaveCapture.Request groupPlayback() {
        try {
            var tracks = new ArrayList<MediaWaveTracks.Track>();
            for (var config : playbacks) {
                if ((int) Reflect.call(playerState, config) != 2 || (int) Reflect.call(clientUid, config) != uid) continue;
                if (spatialized(config)) return blockedTrack("spatial capture requires one track");
                var attributes = config.getAudioAttributes();
                if (attributes.getUsage() != AudioAttributes.USAGE_MEDIA)
                    return blockedTrack("non-media track in selected session");
                tracks.add(MediaWaveTracks.Track.from((int) Reflect.call(sessionId, config),
                        playerInterface == null ? 0 : (int) Reflect.call(playerInterface, config),
                        (int[]) Reflect.get(devices, config),
                        attributes.getAllowedCapturePolicy() == AudioAttributes.ALLOW_CAPTURE_BY_ALL));
            }
            var group = new MediaWaveTracks(tracks, options.mixCompatibility());
            String reason = group.blocker();
            if (options.legacyPrivate()) reason = "legacy mode requires one track";
            if (reason == null && (media == null || !source.uniquePlayer(owner.get(), packageName, media.getPackageName())))
                reason = "ambiguous media player";
            if (reason != null) return blockedTrack(reason + " " + group.summary());
            int[] ports = group.ports();
            return new MediaWaveCapture.Request(uid, group.tracks().getFirst().session(), Arrays.hashCode(ports), 0,
                    false, false, MediaWaveOutput.resolve(ports, outputTypes::get),
                    MediaWaveOutput.isSingleA2dp(ports, outputTypes::get), true, 31*routeEpoch+continuity.epoch(), group);
        } catch (RuntimeException | LinkageError unavailable) {
            // A failed optional check must not disable capture when one track remains.
            return blockedTrack("group ownership unavailable");
        }
    }
    private MediaWaveCapture.Request blockedTrack(String reason) { playbackBlocker=reason;return null; }
    private void ensureRun()throws ReflectiveOperationException{
        if(run==null)run=new Run();
    }
    private final class Run{
        final HandlerThread thread=new HandlerThread("ColorOS-MediaWave",Process.THREAD_PRIORITY_BACKGROUND);
        final Handler handler;
        final MediaWaveCapture loop;
        final MediaWaveBluetooth bluetooth;
        final MediaWaveDelivery delivery = new MediaWaveDelivery();
        Run()throws ReflectiveOperationException{
            bluetooth=new MediaWaveBluetooth(context,()->main.post(()->{
                if(run==this && request!=null && (request.output()==MediaWaveOutput.BLUETOOTH
                        || request.output()==MediaWaveOutput.UNKNOWN))routeChanged();
            }));
            AudioManager manager=audio;
            var backend=new AndroidMediaWaveBackend(()->module.config.extras().waveOptions(),message->{
                if(android.util.Log.isLoggable("COSMediaWave",android.util.Log.DEBUG))module.info(message);
            },message->detail(DiagnosticPoint.State.WAITING,message),()->MediaWaveOutput.mediaPolicy(manager),context);
            thread.start();handler=new Handler(thread.getLooper());
            loop=new MediaWaveCapture(new MediaWaveCapture.Scheduler(){
                public void post(Runnable action,long delay){handler.postDelayed(action,delay);}
                public void remove(Runnable action){handler.removeCallbacks(action);}
            },backend,(ticket,levels)->main.post(()->accept(this,ticket,levels)),
                    (ticket,reason)->main.post(()->fallback(this,ticket,reason)),
                    error->DiagnosticReporter.failure(DiagnosticPoint.MEDIA_WAVE_CAPTURE,error),
                    request->module.config.extras().waveOptions().displayDelayMs(backend.presentationOutput()),
                    ticket->main.post(()->captureInterrupted(this,ticket)));
            loop.interval(options.intervalMs());
            bluetooth.start();
        }
        void detail(DiagnosticPoint.State state,String value) {
            if ((value.startsWith("capture") || value.startsWith("long-window fallback="))
                    && android.util.Log.isLoggable("COSMediaWave", android.util.Log.DEBUG))
                android.util.Log.d("COSMediaWave", value);
            DiagnosticReporter.detail(DiagnosticPoint.MEDIA_WAVE_CAPTURE,state,
                    value+" active-a2dp="+bluetooth.current());
        }
    }
    private void fallback(Run source,long ticket,String reason){
        if(run==source && request!=null && ticket==source.loop.generation())captureFailed(reason);
    }
    private void captureInterrupted(Run source,long ticket){
        if(run!=source || request==null || ticket!=source.loop.generation())return;
        source.delivery.reset();
        module.report(DiagnosticPoint.MEDIA_WAVE_CAPTURE, DiagnosticPoint.State.WAITING);
        if (!options.restOnFailure()) return;
        envelope.awaitCapture();
        scheduleFrame();
    }
    private void captureFailed(String reason){
        cancelGroupHandoff();
        continuity.fallback();
        boolean rest=options.restOnFailure();
        var state=rest ? DiagnosticPoint.State.WAITING : DiagnosticPoint.State.NATIVE;
        module.report(DiagnosticPoint.MEDIA_WAVE_CAPTURE,state);
        String detail=(rest?"resting=":"fallback=")+reason;
        if(run!=null)run.detail(state,detail);
        else DiagnosticReporter.detail(DiagnosticPoint.MEDIA_WAVE_CAPTURE,state,detail);
        if(rest){
            envelope.awaitCapture();
            scheduleFrame();
        }else stopOutput();
        module.info("Realtime media waveform "+detail);
    }
    private void captureUnavailable(String reason,Throwable error){
        captureUnavailable=true;
        DiagnosticReporter.failure(DiagnosticPoint.MEDIA_WAVE_CAPTURE,error);
        captureFailed(reason);
        releaseCaptureRun();
    }
    private void accept(Run source,long ticket,MediaWaveLevels levels){
        if(run!=source || !enabled || !playing || !capsuleAvailable()
                || ticket!=source.loop.generation() || request==null)return;
        if(android.util.Log.isLoggable("COSMediaWave",android.util.Log.DEBUG))trace.sample(SystemClock.uptimeMillis(),levels);
        cancelGroupHandoff();
        envelope.sample(levels);
        String delivery = source.delivery.accept(request);
        if (delivery != null) {
            module.report(DiagnosticPoint.MEDIA_WAVE_CAPTURE, DiagnosticPoint.State.ACTIVE);
            source.detail(DiagnosticPoint.State.ACTIVE, delivery);
            if (!continuity.custom()) module.info("Realtime media spectrum active: bands=" + levels.size());
        }
        continuity.sampled();
        if(!rendering){
            rendering=true;
            boolean any=lockVisible();for(var plugin:plugins)any|=plugin.present();
            if(!any){rendering=false;changed();return;}
        }
        scheduleFrame(true);
    }

    private void scheduleFrame() { scheduleFrame(false); }

    private void scheduleFrame(boolean fromSample) {
        if (!rendering || frameClock.running() || !capsuleAvailable()) return;
        // Even silence must release capture when the last visible capsule disappears.
        boolean moving = envelope.moving();
        if (!moving && !fromSample) return;
        boolean visible = lockVisible();
        if (!visible) for (var plugin : plugins) if (plugin.activeVisible()) { visible=true; break; }
        if (visible) {
            if (moving) {
                frameClock.start(System.nanoTime());
                Choreographer.getInstance().postFrameCallback(frame);
            }
            return;
        }
        if (fromSample) changed();
    }

    private void frame(long vsync) {
        if (!frameClock.running()) return;
        if (!rendering || !enabled || !capsuleAvailable()) {
            frameClock.stop();
            return;
        }
        try {
            float elapsed = frameClock.advance(vsync, options.appearance().spring());
            if (elapsed > 0 && !drawFrame(elapsed, vsync)) frameClock.stop();
            if (frameClock.running()) Choreographer.getInstance().postFrameCallback(frame);
        } catch (RuntimeException | LinkageError error) {
            unavailable("Media waveform display unavailable");
        }
    }

    private boolean drawFrame(float elapsed, long vsync) {
        // Recheck only local view/presentation facts, not Binder services, on animation frames.
        boolean locked = lockVisible();
        boolean any = locked;
        for (var plugin : plugins) any |= plugin.prepareFrame();
        if (!any) { changed(); return false; }
        if (android.util.Log.isLoggable("COSMediaWave", android.util.Log.DEBUG)) trace.frame(SystemClock.uptimeMillis());
        boolean moving = envelope.step(elapsed);
        if (locked) lockTarget.waveFrame(envelope, !moving);
        for (var plugin : plugins) plugin.invalidateFrame(envelope, !moving, vsync);
        return moving;
    }

    private void stopFrames() {
        if (!frameClock.running()) return;
        frameClock.stop();
        Choreographer.getInstance().removeFrameCallback(frame);
    }

    private void suspendMotion() {
        envelope.suspend();
        stopFrames();
    }

    private void cancelCapture() {
        cancelGroupHandoff();
        if (request == null) return;
        request = null;
        if (run != null) run.loop.request(null);
    }

    private void stopOutput(){
        main.removeCallbacks(finishPlaybackStop);
        waitingVisibility=false;syncVisibilityWatch();
        rendering=false;envelope.reset();stopFrames();
        for(var plugin:plugins)try{plugin.restore();}
        catch(RuntimeException|LinkageError error){module.error("Media waveform restore failed; native drawing retained",error);}
    }
    private void retireOutput(){
        // Audio/session ownership ends immediately. Already-bound waveforms alone keep
        // their last displayed pixels until the native outgoing capsule becomes hidden.
        main.removeCallbacks(finishPlaybackStop);
        cancelTrackWait();
        waitingVisibility=false;syncVisibilityWatch();
        cancelCapture();
        if(rendering || canPrepare()){
            var levels=envelope.snapshot();
            for(var plugin:plugins)try{plugin.retire(levels);}
            catch(RuntimeException|LinkageError error){
                module.error("Media waveform exit retention unavailable",error);
                try{plugin.restore();}catch(RuntimeException|LinkageError restore){module.error("Media waveform exit restore failed",restore);}
            }
        }
        rendering=false;envelope.reset();stopFrames();
    }
    private void unavailable(String reason){
        if(run!=null)run.detail(DiagnosticPoint.State.FAILED,"fallback="+reason);
        releaseCaptureRun();
        blocked=true;stopOutput();module.info(reason+"; OEM animation retained");
    }
    void renderFailure(){if(Looper.myLooper()==Looper.getMainLooper())unavailable("Media waveform rendering unavailable");else main.post(()->unavailable("Media waveform rendering unavailable"));}
    boolean rendering(){return rendering;}
    boolean retainsIdleWave(){return options.restOnFailure();}
    boolean canPrepare(){
        // The native unlock transition can draw before the screen/media callbacks.
        // A known waveform can render at rest while capture still waits for unlock.
        if(enabled && !blocked && !ended && retainsIdleWave())return true;
        return enabled && listening && screenReady && selected!=null && uid>=0
                && (playing || resting || continuity.custom()) && !ended && !blocked && !continuity.failed();
    }
    boolean ownsPlayer(String player){
        return selected!=null && (player==null ? singlePlayer : player.equals(selectedPlayer));
    }
    boolean awaitingVisibility(){return waitingVisibility && enabled && !blocked && listening && screenReady && playing && !ended && selected!=null && uid>=0 && cards.isEmpty() && request==null && !captureUnavailable && !continuity.failed();}
    private void syncVisibilityWatch(){for(var plugin:plugins)plugin.awaitVisibility(awaitingVisibility());}
    boolean resumeOem(){return playing && screenReady;}
    boolean awaitingVisibleWave(){return enabled && !blocked && !continuity.failed() && run!=null && playing && screenReady && request==null && cards.isEmpty();}
    MediaWaveOptions.Appearance appearance() { return options.appearance(); }
    Bitmap artwork() { return artwork.displayed(); }
    float level(int index){return screenReady || lockTarget != null ? envelope.at(index) : 0;}
    boolean missedLastFrame(MediaWaveRedraw redraw) {
        return !frameClock.running() && !envelope.moving() && redraw.needed(envelope, true);
    }
    void waveformDrawn(boolean tail){
        if (!tail && !drawReported) {
            drawReported = true;
            DiagnosticPoint.MEDIA_WAVE.observed();
        }
        if(android.util.Log.isLoggable("COSMediaWave",android.util.Log.DEBUG))trace.draw(SystemClock.uptimeMillis(),tail);
    }
    boolean visible(View view){return screenReady && module.mediaWaveVisible(view);}
    void pixels(View view){pixels(view, 0);}
    void pixels(View view, long vsync){module.mediaWavePixels(view, vsync);}
}
