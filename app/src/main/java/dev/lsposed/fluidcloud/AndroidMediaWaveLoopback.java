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
    private long lastData = SystemClock.uptimeMillis();
    private boolean closed;
    private boolean reportedBass;
    private String failure;

    static boolean eligible(MediaWaveCapture.Request request, int mixerRate) {
        return request.allowPlaybackCopy() && !request.legacyPrivate()
                && (request.session() == 0 || request.routedToA2dp()
                && mixerRate >= MediaWaveBands.DEFAULTS.edgeHz(1) * MediaWaveSpectrum.SIZE);
    }

    static AndroidMediaWaveLoopback open(Context host, MediaWaveCapture.Request request, int session,
            Supplier<MediaWaveOptions> options, Consumer<String> onFailure) throws ReflectiveOperationException {
        if (session < 0 || !request.allowPlaybackCopy()) return null;
        if (host.checkSelfPermission(ROUTING_PERMISSION) != PackageManager.PERMISSION_GRANTED
                || host.checkSelfPermission(RECORD_PERMISSION) != PackageManager.PERMISSION_GRANTED) return null;
        Looper looper = Looper.myLooper();
        if (looper == null || looper == Looper.getMainLooper()) return null;
        AudioManager manager = host.getSystemService(AudioManager.class);
        if (manager == null) return null;

        Class<?> ruleType = Class.forName(POLICY + "AudioMixingRule");
        Class<?> ruleBuilder = Class.forName(POLICY + "AudioMixingRule$Builder");
        Class<?> mixType = Class.forName(POLICY + "AudioMix");
        Class<?> mixBuilder = Class.forName(POLICY + "AudioMix$Builder");
        Class<?> policyType = Class.forName(POLICY + "AudioPolicy");
        Class<?> policyBuilder = Class.forName(POLICY + "AudioPolicy$Builder");

        Object rules = ruleBuilder.getConstructor().newInstance();
        Method addRule = Reflect.method(ruleBuilder, "addMixRule", ruleBuilder, int.class, Object.class);
        Reflect.call(addRule, rules, constant(ruleType, "RULE_MATCH_ATTRIBUTE_USAGE"),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
        Reflect.call(addRule, rules, constant(ruleType, "RULE_MATCH_UID"), request.uid());
        Reflect.call(addRule, rules, constant(ruleType, "RULE_MATCH_AUDIO_SESSION_ID"), session);
        Object rule = Reflect.call(Reflect.method(ruleBuilder, "build", ruleType), rules);

        Object mixConfig = mixBuilder.getConstructor(ruleType).newInstance(rule);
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
            result.worker.post(result.drain);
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
            worker.postDelayed(drain, READ_INTERVAL_MS);
        } catch (RuntimeException | LinkageError error) {
            failure = error.getClass().getSimpleName();
        }
    }

    @Override public MediaWaveLevels read() throws MediaWaveCapture.NotReady {
        if (failure == null && SystemClock.uptimeMillis() - lastData >= DATA_TIMEOUT_MS)
            failure = "no session PCM";
        if (failure != null) {
            onFailure.accept(failure);
            throw new MediaWaveCapture.NotReady(failure);
        }
        MediaWaveLevels levels = window.levels(options.get());
        if (!reportedBass && levels.a() > 0 && Log.isLoggable(TAG, Log.DEBUG)) {
            reportedBass = true;
            Log.d(TAG, "session-pcm-copy sample-rate=48000 bass-percent=" + Math.round(levels.a() * 100));
        }
        return levels;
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
