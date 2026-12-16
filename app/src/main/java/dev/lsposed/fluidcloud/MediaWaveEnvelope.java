package dev.lsposed.fluidcloud;

/** Hides retain their geometry. A visible capture handoff eases toward the resting height. */
final class MediaWaveEnvelope {
    static final int FRAME_MS = 34;
    private static final float RESUME_RAMP_MS = 120;
    private enum Motion { LIVE, PAUSED, SUSPENDED, AWAITING_CAPTURE }

    private float[] shown = new float[MediaWaveLevels.COUNT];
    private float[] velocity = new float[MediaWaveLevels.COUNT];
    private MediaWaveLevels target=MediaWaveLevels.SILENT;
    private int attackMs=45,releaseMs=105;
    private MediaWaveOptions.Appearance appearance = MediaWaveOptions.Appearance.DEFAULTS;
    private Motion motion = Motion.LIVE;
    private boolean held, skippedEmptySample;
    private float resumeElapsed = RESUME_RAMP_MS;

    void configure(MediaWaveOptions options) {
        attackMs = options.attackMs();
        releaseMs = options.releaseMs();
        if (options.appearance().count() != shown.length) {
            shown = new float[options.appearance().count()];
            velocity = new float[shown.length];
            target = MediaWaveLevels.silent(shown.length);
        }
        if (appearance.spring() != options.appearance().spring()) java.util.Arrays.fill(velocity, 0);
        appearance = options.appearance();
    }
    boolean sample(MediaWaveLevels value) {
        if (value.size() != shown.length) return false;
        // A newly opened capture may report an empty window. Give it one read
        // before easing retained heights toward a genuinely quiet signal.
        if (!skippedEmptySample && value.isSilent()
                && (motion == Motion.AWAITING_CAPTURE || motion == Motion.SUSPENDED && !target.isSilent())) {
            skippedEmptySample = true;
            return false;
        }
        if (motion != Motion.LIVE) resumeElapsed = 0;
        motion = Motion.LIVE;
        boolean changed = !target.equals(value);
        target = value;
        return changed;
    }

    void suspend() {
        if (motion == Motion.SUSPENDED) return;
        motion = Motion.SUSPENDED;
        target = snapshot();
        java.util.Arrays.fill(velocity, 0);
        resumeElapsed = RESUME_RAMP_MS;
    }

    void captureStarting() {
        suspend();
        skippedEmptySample = false;
    }

    void awaitCapture() {
        if (motion == Motion.AWAITING_CAPTURE) return;
        motion = Motion.AWAITING_CAPTURE;
        target = MediaWaveLevels.silent(shown.length);
        resumeElapsed = RESUME_RAMP_MS;
        skippedEmptySample = false;
        // A bar may have been rising. Carry downward motion through the handoff
        // and turn an upward bar around without making it jump to the floor.
        for (int i = 0; i < velocity.length; i++) velocity[i] = Math.min(0, velocity[i]);
    }

    void pause(){pause(false);}
    void pause(boolean hold){
        if (motion == Motion.PAUSED && held == hold) return;
        motion = Motion.PAUSED;
        held = hold;
        resumeElapsed = RESUME_RAMP_MS;
        target = hold ? snapshot() : MediaWaveLevels.silent(shown.length);
        if (hold) java.util.Arrays.fill(velocity, 0);
    }

    void reset() {
        motion = Motion.LIVE;
        resumeElapsed = RESUME_RAMP_MS;
        target = MediaWaveLevels.silent(shown.length);
        java.util.Arrays.fill(shown, 0);
        java.util.Arrays.fill(velocity, 0);
    }
    int size(){return shown.length;}
    float at(int index){return shown[index];}
    MediaWaveLevels snapshot(){return new MediaWaveLevels(shown);}
    boolean moving(){
        for(int i=0;i<shown.length;i++)
            if(Math.abs(target.at(i)-shown[i])>.002f || Math.abs(velocity[i])>.02f)return true;
        return false;
    }
    boolean step(float elapsed){
        elapsed=Math.max(1,Math.min(66,elapsed));
        boolean resuming = resumeElapsed < RESUME_RAMP_MS;
        if (resuming) {
            // Ease in the normal response, retaining the configured attack and
            // release once the handoff from the saved frame is complete.
            elapsed = Math.min(FRAME_MS, elapsed);
            float response = Math.min(1, (resumeElapsed + elapsed / 2) / RESUME_RAMP_MS);
            resumeElapsed += elapsed;
            elapsed *= response;
        }
        if (appearance.spring()) {
            spring(elapsed / 1000d);
            return moving();
        }
        for(int i=0;i<shown.length;i++){
            float delta=target.at(i)-shown[i];float tau=delta>0?attackMs:releaseMs;
            // Even the fastest steady-state setting must ease in from the saved frame.
            if (resuming) tau = Math.max(20, tau);
            if(Math.abs(delta)>.002f)shown[i]+=delta*(1-(float)Math.exp(-elapsed/tau));
            else shown[i]=target.at(i);
        }
        return moving();
    }

    private void spring(double seconds) {
        // apple-like-waves uses settling duration. Pause has its own critically damped spring.
        boolean collapse = motion == Motion.PAUSED && !held;
        double frequency = 8.95 * 1000 / (collapse ? 600 : appearance.springMs());
        double decay = frequency * (collapse ? 1.0 : appearance.dampingPercent() / 100d);
        double oscillation = Math.sqrt(Math.max(0, frequency * frequency - decay * decay));
        double exponent = Math.exp(-decay * seconds);
        double cosine = Math.cos(oscillation * seconds);
        double sine = Math.sin(oscillation * seconds);
        double sineOverFrequency = oscillation > 1e-6 ? sine / oscillation : seconds;
        for (int i = 0; i < shown.length; i++) {
            double goal = target.at(i);
            double displacement = shown[i] - goal;
            double coefficient = velocity[i] + decay * displacement;
            double wave = displacement * cosine + coefficient * sineOverFrequency;
            double next = goal + exponent * wave;
            double speed = exponent * (coefficient * cosine - displacement * oscillation * sine - decay * wave);
            if (Math.abs(next - goal) <= .002 && Math.abs(speed) <= .02) {
                shown[i] = (float) goal;
                velocity[i] = 0;
            } else {
                shown[i] = (float) Math.max(0, Math.min(1, next));
                velocity[i] = next < 0 || next > 1 ? 0 : (float) speed;
            }
        }
    }
}
