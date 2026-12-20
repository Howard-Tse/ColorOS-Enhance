package dev.lsposed.fluidcloud;

import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.session.PlaybackState;

/** Compatibility fallback when the current media slot cannot be safely projected. */
final class LockMediaFace {
    final String player;
    final LockMediaTemplate template;
    final MediaWaveRedraw redraw = new MediaWaveRedraw();
    private final MediaWaveFeature waves;
    private final MediaWaveOptions.Appearance look;
    private final MediaWaveLevels still;
    private final long settleStart;
    private final Drawable cover;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path circle = new Path();
    private final boolean border;
    private final boolean dozing;
    private final BitmapShader tint;
    private final int textureSize;
    private float center, tall, scale;
    private int height;

    LockMediaFace(LockCapsuleContent content, Drawable cover, CloudConfig config, float density,
                  MediaWaveFeature waves, LockMediaTemplate template, boolean ambient) {
        player = content.mediaPlayer();
        this.cover = cover;
        this.template = template;
        this.density = density;
        this.waves = waves;
        dozing = ambient;
        border = !config.hideCapsuleStroke();
        boolean custom = config.realtimeMediaWave();
        look = custom ? config.extras().waveOptions().appearance()
                : new MediaWaveOptions.Appearance(MediaWaveLevels.COUNT,18,12,false,false,325,83);
        var texture = look.albumTint() && cover instanceof BitmapDrawable art
                ? MediaWaveArtwork.prepare(art.getBitmap()) : null;
        tint = texture == null ? null : new BitmapShader(texture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        textureSize = texture == null ? 0 : texture.getWidth();
        if (tint != null) tint.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        boolean playing = content.revision() == PlaybackState.STATE_PLAYING;
        MediaWaveLevels last = waves == null ? null : waves.stillFor(player, look.count());
        settleStart = ambient && last != null && !last.isSilent() && android.animation.ValueAnimator.areAnimatorsEnabled()
                ? waves.startSettling() : 0;
        if (ambient) still = last != null ? last : MediaWaveLevels.silent(look.count());
        else if (custom && waves != null && waves.ownsPlayer(player)) still = null;
        else if (last != null && (playing || config.extras().waveOptions().holdPaused())) still = last;
        else {
            float[] levels = new float[look.count()];
            if (playing) {
                // The stock appearance when the realtime visualizer has not been enabled.
                float[] profile = {.31f,.60f,.85f,.43f,.74f,.36f};
                for (int i=0;i<levels.length;i++) levels[i] = profile[i%profile.length];
            }
            still = new MediaWaveLevels(levels);
        }
    }

    boolean live() { return still == null; }

    int naturalWidth(int hole) {
        if (template != null) return template.width();
        float cluster = MediaWaveBars.width(look, look.count(), density);
        return Math.round(hole + 2 * (23.75f * density + Math.max(20 * density, cluster)));
    }

    void place(int width, int height, Rect camera, int x) {
        this.height = height;
        float left = width/2f, right = width/2f;
        if (!camera.isEmpty()) {
            left = Math.min(left, camera.left - x - 2*density);
            right = Math.max(right, camera.right - x + 2*density);
        }
        float size = Math.max(0, Math.min(Math.min(20*density, height*.67f), left - 6*density));
        float start = Math.min((height-size)/2, Math.max(0, left-size-2*density));
        circle.rewind();
        if (cover != null && size > 0) {
            circle.addCircle(start+size/2, height/2f, size/2, Path.Direction.CW);
            cover.setBounds(Math.round(start), Math.round((height-size)/2), Math.round(start+size), Math.round((height+size)/2));
        }
        float bars = MediaWaveBars.width(look, look.count(), density);
        float end = width - Math.min(height/2f, 5*density);
        scale = Math.max(0, Math.min(template == null ? 1f : template.waveScale(), (end-right)/bars));
        float half = bars * scale / 2;
        float inset = template == null ? 10*density+half : template.waveCenterFromEnd();
        center = Math.max(right+half, Math.min(end-half, width-inset));
        tall = Math.min(height*.76f, template == null ? 12*density : template.waveHeight());
        if (tint != null) {
            float side = MediaWaveArtwork.textureSide((look.count()*look.widthTenths()
                    +(look.count()-1)*look.gapTenths()) * density * scale / 10f, tall);
            var matrix = new Matrix();
            matrix.setScale(side/textureSize,side/textureSize);
            matrix.postTranslate(center-side/2,(height-side)/2);
            tint.setLocalMatrix(matrix);
        }
        if (template != null) {
            if (template.background() != null) template.background().setBounds(0,0,width,height);
            if (template.foreground() != null) template.foreground().setBounds(0,0,width,height);
        }
    }

    boolean draw(Canvas canvas, Path shell) {
        if (template != null && template.background() != null) template.background().draw(canvas);
        if (cover != null && !circle.isEmpty()) {
            int save = canvas.save();
            canvas.clipPath(circle);
            cover.draw(canvas);
            canvas.restoreToCount(save);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setShader(tint);
        float gain = still == null ? 1 : settleStart == 0 ? (dozing ? 0 : 1)
                : MediaWaveBars.settleGain(android.os.SystemClock.elapsedRealtime()-settleStart);
        MediaWaveBars.paint(canvas, paint, redraw, look.count(), center, height/2f, tall,
                density*look.widthTenths()/10 * scale, density*look.gapTenths()/10 * scale,
                MediaWaveBars.breath(look), 1f, still, waves, gain);
        paint.setShader(null);
        if (border && template != null && template.foreground() != null) template.foreground().draw(canvas);
        else if (border) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xff202020);
            paint.setStrokeWidth(2.8f * density);
            canvas.drawPath(shell,paint);
        }
        return settleStart != 0 && gain > 0;
    }
}
