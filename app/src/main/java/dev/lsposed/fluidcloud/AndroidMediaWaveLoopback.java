package dev.lsposed.fluidcloud;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A temporary secondary output limited to one media session. */
final class AndroidMediaWaveLoopback implements MediaWaveCapture.Source {
    private static final String POLICY = "android.media.audiopolicy.";
    private static final String ROUTING_PERMISSION = "android.permission.MODIFY_AUDIO_ROUTING";
    private static final String RECORD_PERMISSION = "android.permission.RECORD_AUDIO";
    private static final int READ_INTERVAL_MS = 12;
    private static final int DATA_TIMEOUT_MS = 600;
    private static final String TAG = "COSMediaWave";

    private final AudioRecord recorder;
    private final Runnable unregister;
    private final Handler worker;
    private final Supplier<MediaWaveOptions> options;
    private final Consumer<String> onFailure;
    private final MediaWavePcmWindow window = new MediaWavePcmWindow();
    private final short[] samples = new short[MediaWaveSpectrum.SIZE * 2];
    private final Runnable drain = this::drain;
    private final long openedAt = SystemClock.uptimeMillis();
    private long lastData = openedAt;
    private boolean closed;
    private long traceStart;
    private int traceFrames, traceNonzero, traceEnhanced, traceClipped;
    private String failure;

    static boolean eligible(MediaWaveCapture.Request request) {
        if (!request.allowPlaybackCopy() || request.legacyPrivate()) return false;
        // A sessionless player already requires a scoped copy of the uniquely matched track.
        return request.session() == 0 || request.routedToA2dp()
                || request.output() == MediaWaveOutput.SPEAKER || request.output() == MediaWaveOutput.WIRED;
    }

    @Override public boolean sessionCopy() { return true; }

    static Object mixingRule(MediaWaveCapture.Request request, int session) throws ReflectiveOperationException {
        Class<?> ruleType = Class.forName(POLICY + "AudioMixingRule");
        Class<?> ruleBuilder = Class.forName(POLICY + "AudioMixingRule$Builder");
        Object rules = ruleBuilder.getConstructor().newInstance();
        Method addRule = Reflect.method(ruleBuilder, "addMixRule", ruleBuilder, int.class, Object.class);
        Reflect.call(addRule, rules, constant(ruleType, "RULE_MATCH_ATTRIBUTE_USAGE"),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
        Reflect.call(addRule, rules, constant(ruleType, "RULE_MATCH_UID"), request.uid());
        // Positive rules within one dimension are alternatives. UID and usage still
        // apply to every session, with one policy, AudioRecord and analysis window.
        int matchSession = constant(ruleType, "RULE_MATCH_AUDIO_SESSION_ID");
        if (request.group() == null) Reflect.call(addRule, rules, matchSession, session);
        else for (int id : request.group().sessions()) Reflect.call(addRule, rules, matchSession, id);
        return Reflect.call(Reflect.method(ruleBuilder, "build", ruleType), rules);
    }

    static AndroidMediaWaveLoopback open(Context host, MediaWaveCapture.Request request, int session,
            Supplier<MediaWaveOptions> options, Consumer<String> onFailure) throws ReflectiveOperationException {
        if (session < 0 || !eligible(request)) return null;
        if (host.checkSelfPermission(ROUTING_PERMISSION) != PackageManager.PERMISSION_GRANTED
                || host.checkSelfPermission(RECORD_PERMISSION) != PackageManager.PERMISSION_GRANTED) return null;
        Looper looper = Looper.myLooper();
        if (looper == null || looper == Looper.getMainLooper()) return null;
        AudioManager manager = host.getSystemService(AudioManager.class);
        if (manager == null) return null;

        Object rule = mixingRule(request, session);
        Class<?> mixType = Class.forName(POLICY + "AudioMix");
        Class<?> mixBuilder = Class.forName(POLICY + "AudioMix$Builder");
        Class<?> policyType = Class.forName(POLICY + "AudioPolicy");
        Class<?> policyBuilder = Class.forName(POLICY + "AudioPolicy$Builder");

        Object mixConfig = mixBuilder.getConstructor(rule.getClass()).newInstance(rule);
        int duplicate = constant(mixType, "ROUTE_FLAG_RENDER") | constant(mixType, "ROUTE_FLAG_LOOP_BACK");
        Reflect.call(Reflect.method(mixBuilder, "setRouteFlags", mixBuilder, int.class), mixConfig, duplicate);
        Reflect.call(Reflect.method(mixBuilder, "setFormat", mixBuilder, AudioFormat.class), mixConfig,
                new AudioFormat.Builder().setSampleRate(MediaWavePcmWindow.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build());
        Object mix = Reflect.call(Reflect.method(mixBuilder, "build", mixType), mixConfig);
        Object builder = policyBuilder.getConstructor(Context.class).newInstance(host);
        Reflect.call(Reflect.method(policyBuilder, "addMix", policyBuilder, mixType), builder, mix);
        Object policy = Reflect.call(Reflect.method(policyBuilder, "build", policyType), builder);
        Method register = Reflect.method(AudioManager.class, "registerAudioPolicy", int.class, policyType);
        Method remove = Reflect.method(AudioManager.class, "unregisterAudioPolicy", void.class, policyType);
        Method create = Reflect.method(policyType, "createAudioRecordSink", AudioRecord.class, mixType);
        Runnable unregister = () -> Reflect.call(remove, manager, policy);
        int registrationStatus = (int) Reflect.call(register, manager, policy);
        if (registrationStatus != 0)
            throw new IllegalStateException("Session audio policy status=" + registrationStatus);
        AudioRecord recorder = null;
        boolean transferred = false;
        try {
            recorder = (AudioRecord) Reflect.call(create, policy, mix);
            if (recorder == null || recorder.getState() != AudioRecord.STATE_INITIALIZED
                    || recorder.getSampleRate() != MediaWavePcmWindow.RATE || recorder.getChannelCount() != 2)
                throw new IllegalStateException("Session PCM format unavailable");
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IllegalStateException("Session PCM did not start");
            var result = new AndroidMediaWaveLoopback(recorder, unregister, new Handler(looper), options, onFailure);
            if (!result.worker.post(result.drain)) throw new IllegalStateException("PCM worker stopped");
            transferred = true;
            return result;
        } finally {
            if (!transferred) release(recorder, unregister);
        }
    }

    private AndroidMediaWaveLoopback(AudioRecord recorder, Runnable unregister, Handler worker,
            Supplier<MediaWaveOptions> options, Consumer<String> onFailure) {
        this.recorder = recorder;
        this.unregister = unregister;
        this.worker = worker;
        this.options = options;
        this.onFailure = onFailure;
    }

    private static int constant(Class<?> type, String name) throws NoSuchFieldException {
        return (int) Reflect.get(Reflect.field(type, name, int.class), null);
    }

    private void drain() {
        if (closed || failure != null) return;
        try {
            for (int i = 0; i < 4; i++) {
                int count = recorder.read(samples, 0, samples.length, AudioRecord.READ_NON_BLOCKING);
                if (count < 0) {
                    failure = "PCM read status=" + count;
                    return;
                }
                if (count == 0) break;
                window.append(samples, count);
                lastData = SystemClock.uptimeMillis();
            }
            if (!worker.postDelayed(drain, READ_INTERVAL_MS)) failure = "PCM worker stopped";
        } catch (RuntimeException | LinkageError error) {
            failure = error.getClass().getSimpleName();
        }
    }

    static boolean timedOut(long now, long openedAt, long lastData, boolean ready) {
        // Bound first-window warmup as well as subsequent stalls. Silent frames still count.
        return now - (ready ? lastData : openedAt) >= DATA_TIMEOUT_MS;
    }

    @Override public MediaWaveLevels read() throws MediaWaveCapture.CopyFailed {
        if (failure == null && timedOut(SystemClock.uptimeMillis(), openedAt, lastData, window.ready()))
            failure = "no session PCM";
        if (failure != null) {
            onFailure.accept(failure);
            throw new MediaWaveCapture.CopyFailed(failure);
        }
        MediaWaveLevels levels;
        MediaWaveOptions selected;
        try {
            selected = options.get();
            levels = window.levels(selected);
        } catch (RuntimeException | LinkageError error) {
            failure = "PCM analysis " + error.getClass().getSimpleName();
            onFailure.accept(failure);
            throw new MediaWaveCapture.CopyFailed(failure);
        }
        if (window.ready() && Log.isLoggable(TAG, Log.DEBUG)) trace(levels, selected);
        return levels;
    }

    private void trace(MediaWaveLevels levels, MediaWaveOptions selected) {
        long now = SystemClock.uptimeMillis();
        if (traceStart == 0) traceStart = now;
        traceFrames++;
        if (!levels.isSilent()) traceNonzero++;
        traceEnhanced += window.enhancedBands();
        for (int i = 0; i < levels.size(); i++) if (levels.at(i) >= .999f) traceClipped++;
        if (now - traceStart < 2000) return;
        var look = selected.appearance();
        Log.d(TAG, "session-pcm-copy hann-float sample-rate=48000 fft=" + fftSize() + " bars=" + levels.size()
                + " rhythm=" + selected.reactivityPercent() + " sensitivity=" + selected.sensitivityPercent()
                + " spring=" + look.spring() + " duration=" + look.springMs() + " damping=" + look.dampingPercent()
                + " reads=" + traceFrames + " nonzero=" + traceNonzero + " enhancedBands=" + traceEnhanced
                + " clippedBands=" + traceClipped);
        traceFrames = traceNonzero = traceEnhanced = traceClipped = 0;
        traceStart = now;
    }

    @Override public boolean buffering() { return !window.ready(); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        worker.removeCallbacks(drain);
        release(recorder, unregister);
    }

    private static void release(AudioRecord recorder, Runnable unregister) {
        try {
            if (recorder != null) {
                try {
                    if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) recorder.stop();
                } finally {
                    recorder.release();
                }
            }
        } finally {
            unregister.run();
        }
    }
}
