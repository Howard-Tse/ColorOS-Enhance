package dev.lsposed.fluidcloud;

import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

/** Avoids the AIDL Visualizer's latency-window wrap defect without altering audio output. */
final class MediaWavePcmSource implements MediaWaveCapture.Source {
    interface Engine extends AutoCloseable {
        int captureSize();
        int samplingRateHz() throws Exception;
        int latencyMs() throws Exception;
        void latencyMs(int value) throws Exception;
        void capture(byte[] pcm) throws Exception;
        @Override void close();
    }
    private final Engine engine;
    private final Supplier<MediaWaveOptions> options;
    private final LongSupplier clock;
    private final byte[] pcm;
    private MediaWavePcmAnalyzer analyzer;
    private MediaWaveBands bands;
    private MediaWaveLevels alignedSeed;
    private int rate, delayMs;
    private boolean resetAlignment;
    private MediaWaveInputTrace trace;
    private final Consumer<String> diagnostic;
    private final BooleanSupplier traceEnabled;

    MediaWavePcmSource(Engine engine, Supplier<MediaWaveOptions> options, LongSupplier clock) throws Exception {
        this(engine, options, clock, null, () -> false);
    }
    MediaWavePcmSource(Engine engine, Supplier<MediaWaveOptions> options, LongSupplier clock,
                       Consumer<String> diagnostic, BooleanSupplier traceEnabled) throws Exception {
        this.engine = engine; this.options = options; this.clock = clock;
        this.diagnostic = diagnostic; this.traceEnabled = traceEnabled;
        int size = engine.captureSize();
        pcm = new byte[size];
        int latency = engine.latencyMs();
        if (latency < 0 || latency > MediaWaveCapture.MAX_ALIGNMENT_MS)
            throw new IllegalArgumentException("Unknown visualizer latency");
        delayMs = latency;
        // Read the currently aligned frame before switching only this capture window.
        engine.capture(pcm);
        MediaWaveLevels first = levels(options.get());
        if (latency != 0 && !first.isSilent()) alignedSeed = first;
        engine.latencyMs(0);
        if (engine.latencyMs() != 0) throw new IllegalStateException("Capture latency did not settle");
    }

    @Override public int fftSize() { return pcm.length; }

    @Override public MediaWaveLevels read() throws Exception {
        if (diagnostic != null && traceEnabled.getAsBoolean()) {
            if (trace == null) trace = new MediaWaveInputTrace(diagnostic);
        } else trace = null;
        long began = trace == null ? 0 : clock.getAsLong();
        // AudioFlinger may reconfigure this private effect when its mixer changes.
        int latency = engine.latencyMs();
        if (latency < 0 || latency > MediaWaveCapture.MAX_ALIGNMENT_MS)
            throw new IllegalStateException("Unknown visualizer latency");
        if (latency != 0) {
            delayMs = latency;
            engine.latencyMs(0);
            alignedSeed = null;
            resetAlignment = true;
            analyzer = null;
        }
        engine.capture(pcm);
        MediaWaveOptions selected = options.get();
        MediaWaveLevels next = levels(selected);
        if (trace != null) {
            long now = clock.getAsLong();
            trace.read(now, now - began, pcm, pcm, next, selected);
        }
        return next;
    }

    @Override public MediaWaveCapture.Timing takeTiming() {
        var timing = new MediaWaveCapture.Timing(delayMs, alignedSeed, resetAlignment);
        alignedSeed = null;
        resetAlignment = false;
        return timing;
    }

    private MediaWaveLevels levels(MediaWaveOptions selected) throws Exception {
        int actual = engine.samplingRateHz();
        if (actual <= 0 || actual > 192000) throw new IllegalStateException("Unknown capture sampling rate");
        if (analyzer == null || rate != actual || !selected.bands().equals(bands)) {
            if (analyzer != null) {
                alignedSeed = null;
                resetAlignment = true;
            }
            analyzer = new MediaWavePcmAnalyzer(Math.multiplyExact(actual, 1000), pcm.length, selected.bands());
            rate = actual;
            bands = selected.bands();
        }
        return analyzer.read(pcm, clock.getAsLong(), selected);
    }

    @Override public void close() {
        // Engines may survive a client disconnect and be reused by the next capture.
        // Do not leave our zero capture-window hint behind for another client/resume.
        try { engine.latencyMs(delayMs); }
        catch (Exception | LinkageError ignored) { /* Lost control or already dead; never steal it back. */ }
        finally { engine.close(); }
    }
}
