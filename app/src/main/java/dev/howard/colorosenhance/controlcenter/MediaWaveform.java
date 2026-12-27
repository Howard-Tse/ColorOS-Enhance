package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;

/** Coordinates are local to the original progress view, including in the OEM ghost layer. */
final class MediaWaveform {
    private static final float TAU = (float) (2 * Math.PI);
    private final Path path = new Path();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint erase = new Paint();
    private float level;
    private long last = -1;
    private boolean flowing;
    private long sampledAt = -1, rewindAt = -1;
    private float target, displayed, origin, rewindDuration, rewindMix;
    private int rewindCycles;
    // SystemUI polls at 500 ms. Some players only publish whole seconds.
    private static final int MAX_COAST_MS = 1100;
    private static final int POLL_JITTER_MS = 64;
    private long changedAt, rateAt;
    private int duration;
    private float rateBase, rate, lead, forward, phase;

    MediaWaveform() {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        erase.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        erase.setStyle(Paint.Style.STROKE);
        erase.setStrokeCap(Paint.Cap.ROUND);
        erase.setStrokeJoin(Paint.Join.ROUND);
    }

    void reset() { level = 0; last = -1; forgetPosition(); }

    void forgetPosition() {
        sampledAt = rewindAt = -1;
        duration = 0;
        forward = phase = 0;
    }

    void follow(MediaWaveform source) {
        level = source.level;
        last = source.last;
        flowing = source.flowing;
        sampledAt = source.sampledAt;
        rewindAt = source.rewindAt;
        target = source.target;
        displayed = source.displayed;
        origin = source.origin;
        rewindDuration = source.rewindDuration;
        rewindMix = source.rewindMix;
        rewindCycles = source.rewindCycles;
        changedAt = source.changedAt;
        duration = source.duration;
        rateAt = source.rateAt;
        rateBase = source.rateBase;
        rate = source.rate;
        lead = source.lead;
        phase = source.phase;
        forward = 0;
    }

    // Observe the actual reset, independent of which player changed the song
    // or when its artwork arrived. Never seek the player or animate a stale frame.
    boolean rewinding() { return rewindAt>=0; }

    float playhead(long frame, float fraction, float durationScale, boolean straight, int playingDuration) {
        if (!Float.isFinite(fraction) || fraction<0 || fraction>1 || durationScale<=0) {
            forgetPosition();
            return fraction;
        }
        // A straight bar may only be drawn on the OEM's 500 ms player poll.
        long maxAge = straight && !rewinding() ? 700 : 160;
        boolean fresh = sampledAt>=0 && frame>=sampledAt && frame-sampledAt<=maxAge;
        if (!fresh || fraction>.05f) {
            rewindAt = -1;
        } else if (target-fraction>.01f && rewindAt<0) {
            origin = displayed;
            rewindAt = frame;
            rewindCycles = -1;
            rewindDuration = (180f+160f*origin)*durationScale;
        }
        // Keep song-change detection on the reported position. Only the drawing advances.
        forward = 0;
        float live = project(frame,fraction,playingDuration,fresh);
        target = fraction;
        sampledAt = frame;
        if (rewindAt<0) return displayed = live;
        float t = Math.min(1,(frame-rewindAt)/rewindDuration);
        rewindMix = t*t*(3-2*t);
        if (t>=1) {
            rewindAt = -1;
            return displayed = live;
        }
        return displayed = origin+(live-origin)*rewindMix;
    }

    // Advance in media milliseconds, independent of animation scale and refresh rate.
    // A late poll can slow the next few frames, but never pulls the wave backwards.
    private float project(long frame, float fraction, int millis, boolean fresh) {
        long interval = frame-changedAt;
        float delta = (fraction-target)*millis;
        if (!fresh || millis<=0 || duration!=millis || delta<0
                || delta>Math.max(1200f,interval*3.25f)) {
            duration = millis;
            changedAt = frame;
            rate = 1;
            lead = 0;
            rateAt = -1;
            return fraction;
        }
        if (delta>0) {
            lead = Math.clamp(coast(interval)-delta,0f,(float)MAX_COAST_MS);
            // Ignore the partial poll on first opening. Group frequent updates
            // so a short burst of native animation isn't mistaken for speed.
            long window = frame-rateAt;
            if (rateAt<0 || window>=400) {
                if (rateAt>=0 && window<=MAX_COAST_MS) {
                    float media = (fraction-rateBase)*millis;
                    rate = Math.abs(media-window)<=POLL_JITTER_MS ? 1 : Math.clamp(media/window,.25f,3f);
                }
                rateBase = fraction;
                rateAt = frame;
            }
            changedAt = frame;
        }
        float result = Math.min(1f,fraction+coast(frame-changedAt)/millis);
        if (!rewinding()) forward = Math.max(0,result-displayed);
        return result;
    }

    private float coast(long elapsed) {
        float step = Math.min(MAX_COAST_MS,elapsed)*rate;
        // Keep small timing differences until the next sample. Paying them
        // back immediately would make the next on-time update jump ahead.
        return step + lead - Math.min(Math.max(0,lead-POLL_JITTER_MS),step*.25f);
    }

    // Negative stops requests. Only a fast track or a reset needs every vsync.
    int straightDelay(long frame, float pixels) {
        if (rewinding()) return 0;
        if (duration<=0 || pixels<=0 || displayed>=1 || frame-changedAt>=MAX_COAST_MS) return -1;
        return Math.min(80,(int)(.2f*duration/(rate*pixels)));
    }

    void drawStraight(Canvas canvas, RectF track, float fraction, int color, boolean rtl) {
        if ((!rewinding() && duration<=0) || fraction<=target || track.width()<=track.height()) return;
        float half = track.height()/2;
        float width = track.width()-track.height();
        float start = rtl ? track.right-half : track.left+half;
        float from = start+(rtl ? -width : width)*target;
        float to = start+(rtl ? -width : width)*fraction;
        // Only fill the difference between the two round caps. Redrawing the
        // existing translucent segment makes it flash on each native update.
        float arc = rtl ? -180 : 180;
        // Two antialiased curves touching at the same pixel leave a dark seam.
        // Overlap just the cap's coverage fringe, not the rest of the track.
        float inner = Math.max(.01f,half-1f);
        path.rewind();
        path.moveTo(from,track.top);
        path.arcTo(to-half,track.top,to+half,track.bottom,-90,arc,false);
        path.lineTo(from,track.bottom);
        path.arcTo(from-inner,track.centerY()-inner,from+inner,track.centerY()+inner,90,-arc,false);
        path.close();
        line.setColor(color);
        line.setStyle(Paint.Style.FILL);
        canvas.drawPath(path,line);
        line.setStyle(Paint.Style.STROKE);
    }

    float advance(long frame, boolean playing) {
        // A freshly visible, already-playing card has no play-button transition.
        // A paused view can spend minutes without a drawing callback.
        if (last < 0) level = playing ? 1f : 0f;
        long elapsed = last < 0 || playing!=flowing ? 0 : Math.max(0, frame-last);
        flowing = playing;
        last = frame;
        level = Math.clamp(level + elapsed / (playing ? 230f : -155f),0f,1f);
        return level * level * (3-2*level);
    }

    // Phase is measured back from the playhead, so a change of width never restarts the wave.
    static float offset(float distance, float length, float wavelength, long frame) {
        float taper = Math.clamp(Math.min(distance,length-distance) / (.56f*wavelength),0f,1f);
        return taper * taper * (3-2*taper) *
                (float)Math.sin(TAU*(distance/wavelength - (frame%1200)/1200f));
    }

    // The OEM scales both parents to the same rectangle. Their children have
    // different insets, so match the centers of the two round caps in parent space.
    record Span(float left, float right, float center, float length) {
        static Span measure(RectF rect, float x, float y, int width, int height) {
            if (rect==null || rect.isEmpty() || rect.width()<=rect.height() || width<=0 || height<=0) return null;
            float half = rect.height()/2;
            return new Span((x+rect.left+half)/width, (x+rect.right-half)/width,
                    (y+rect.centerY())/height, rect.width()-rect.height());
        }

        // Apply before COUI draws so the glow and unplayed part travel with the wave.
        // Return a wavelength factor to keep the cycle count equal in the two layers.
        float align(Canvas canvas, Span other, float amount, float x, int width, int height) {
            if (amount<=0) return 1f;
            float start = left+(other.left-left)*amount;
            float end = right+(other.right-right)*amount;
            float scale = (end-start)/(right-left);
            canvas.translate(start*width-x, (other.center-center)*amount*height);
            canvas.scale(scale,1f);
            canvas.translate(x-left*width,0);
            return length/(length+(other.length-length)*amount);
        }
    }

    /** Called after native drawing into an isolated layer. Leave the track beyond
     * the playhead, including secondary progress, and the original thumb untouched. */
    void draw(Canvas canvas, RectF track, float fraction, float thumb, float density, int color,
              boolean rtl, long frame, float height, float wavelengthScale) {
        if (height<=0 || !Float.isFinite(fraction) || fraction<=0 || fraction>1
                || track==null || track.isEmpty() || track.width()<=track.height() || density<=0) return;
        float thin = Math.min(3.1f*density, track.height()*.78f);
        float stroke = track.height()+(thin-track.height())*height;
        float half = track.height()/2;
        // Draw the stroke itself at the interpolated width. Scaling only the
        // wavelength would stretch the brush at each bend on the narrower card.
        float start = half/wavelengthScale;
        float length = ((track.width()-2*half)*fraction-thumb)/wavelengthScale;
        float end = start+length;
        float wave = density*23f;
        if (length<=0 || thumb>0 && length<=stroke || stroke<=0) return;
        // Compensate only forward travel, not a change of track width. Otherwise
        // a short clip advancing one wavelength per cycle can freeze the crests.
        phase = (phase + forward*(track.width()-2*half)/(wavelengthScale*wave))%1f;
        forward = 0;
        frame += Math.round(1200*phase);
        // Retract the endpoint without sweeping every crest backwards at seek
        // speed. A whole number of cycles rejoins the live phase at the end.
        if (rewindAt>=0) {
            if (rewindCycles<0)
                rewindCycles = Math.round((origin-target)*(track.width()-2*half)/(wavelengthScale*wave));
            frame -= Math.round(1200*rewindMix*rewindCycles);
        }
        float amplitude = Math.min(2.35f*density, track.height()*.60f)*height;
        float cy = track.centerY();
        int save = canvas.save();
        try {
            canvas.translate(rtl ? track.right : track.left,cy);
            canvas.scale(rtl ? -wavelengthScale : wavelengthScale,1);
            float edge = thumb>0 ? end : end+start;
            line.setColor(color);
            line.setStrokeWidth(stroke);
            path.rewind();
            path.moveTo(stroke/2,0);
            path.lineTo(start,0);
            // Smooth quadratic segments, tapered to the centerline at both ends.
            int count = Math.clamp((int)Math.ceil(length*8/wave),2,512);
            float step = length/count;
            float previous = 0;
            for (int i=1;i<=count;i++) {
                float x = i*step;
                float y = amplitude*offset(length-x,length,wave,frame);
                float middle = amplitude*offset(length-x+step/2,length,wave,frame);
                path.quadTo(start+x-step/2,2*middle-(previous+y)/2,start+x,y);
                previous = y;
            }
            if (thumb<=0) path.lineTo(edge-stroke/2,0);
            // The detail player's conic light extends above and below its
            // original line. Cut the clearance along the same curve as the ink.
            int clip = canvas.save();
            canvas.clipRect(-track.height(),-2*track.height(),edge,2*track.height());
            erase.setStrokeWidth(track.height()+2*amplitude+2);
            canvas.drawPath(path,erase);
            canvas.restoreToCount(clip);
            canvas.drawPath(path,line);
        } finally { canvas.restoreToCount(save); }
    }
}
