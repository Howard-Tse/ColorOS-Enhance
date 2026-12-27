package dev.howard.colorosenhance.controlcenter;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;

import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.*;

/** Album art rendered behind the native content. Keep a single, small blurred layer per active card. */
final class MediaBackdrop extends Drawable {
    static final float CORNER = .224f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private final RectF area = new RectF();
    private final RectF crop = new RectF();
    private final ColorMatrixColorFilter vivid;
    private Bitmap album;
    private Bitmap swatches;
    private RenderNode blur;
    private Shader shade;
    private int style = -1;
    private boolean softwareFallback, nativeOutline;
    private MediaBackdrop outgoing;
    private GlassOptics.Art glass;
    private ValueAnimator fade;
    private int mix = 255;

    void useNativeOutline(boolean enabled) {
        if (nativeOutline == enabled) return;
        nativeOutline = enabled;
        if (outgoing != null) outgoing.useNativeOutline(enabled);
        invalidateSelf();
    }

    MediaBackdrop() {
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(1.55f);
        vivid = new ColorMatrixColorFilter(matrix);
    }

    static Bitmap bitmap(Drawable artwork) {
        if (artwork instanceof BitmapDrawable image) return image.getBitmap();
        if (artwork instanceof LayerDrawable layers && layers.getNumberOfLayers() > 0)
            return bitmap(layers.getDrawable(layers.getNumberOfLayers() - 1));
        return null;
    }

    void update(Bitmap bitmap, int mode) {
        update(bitmap, mode, false);
    }

    boolean hasCover() { return album != null && !album.isRecycled(); }

    void update(Bitmap bitmap, int mode, boolean animate) {
        if (bitmap != null && bitmap.isRecycled()) bitmap = null;
        if (album == bitmap && style == mode) {
            if (!animate) finish();
            return;
        }
        boolean blend = animate && bitmap != null && hasCover() && style == mode
                && !getBounds().isEmpty() && ValueAnimator.areAnimatorsEnabled();
        // ColorOS can bind a preview and then another bitmap for the same cover
        // within one transition. Keep the outgoing pixels and the current clock.
        if (blend && fade!=null && outgoing!=null) {
            album = bitmap;
            softwareFallback = false;
            reset();
            invalidateSelf();
            return;
        }
        finish();
        if (blend) {
            outgoing = new MediaBackdrop();
            outgoing.setBounds(getBounds());
            outgoing.useNativeOutline(nativeOutline);
            outgoing.update(album, style);
            outgoing.blur = blur;
            outgoing.swatches = swatches;
            blur = null;
        }
        album = bitmap;
        style = mode;
        softwareFallback = false;
        reset();
        if (blend) {
            mix = 0;
            fade = ValueAnimator.ofInt(0, 255);
            fade.setDuration(380);
            fade.setInterpolator(new android.view.animation.PathInterpolator(.32f, 0f, .2f, 1f));
            fade.addUpdateListener(animation -> {
                mix = (int) animation.getAnimatedValue();
                invalidateSelf();
            });
            fade.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (animation == fade) finish();
                }
            });
            fade.start();
        }
        invalidateSelf();
    }

    void finish() {
        if (fade == null) return;
        ValueAnimator old = fade;
        fade = null;
        old.removeAllListeners();
        old.removeAllUpdateListeners();
        old.cancel();
        mix = 255;
        outgoing = null;
        invalidateSelf();
    }

    @Override protected void onBoundsChange(Rect bounds) {
        if (outgoing != null) outgoing.setBounds(bounds);
        reset();
    }

    private void reset() {
        if (glass!=null) glass.clear();
        if (blur != null) blur.discardDisplayList();
        blur = null;
        swatches = null;
        area.set(getBounds());
        if (area.isEmpty() || !hasCover()) {
            shade = null;
            return;
        }
        float w = area.width(), h = area.height();
        clip.reset();
        float radius = CORNER * h;
        clip.addRoundRect(area, radius, radius, Path.Direction.CW);
        boolean full = style == FULL_ART;
        int[] colors = full ? new int[]{0x73060911,0x52060911,0x9c070911,0xc4080911}
                : style == SIDE_ART ? new int[]{0x45232a37,0x5d11131c,0x79131824,0x94141926}
                : new int[]{0x47303b51,0x53282a3d,0x711b2032,0x8620253a};
        shade = new LinearGradient(0, 0, full ? 0 : .23f*w, h, colors,
                new float[]{0f,.32f,.68f,1f},Shader.TileMode.CLAMP);
    }

    private void drawCover(Canvas canvas, float w, float h, boolean saturate) {
        float scale = Math.max(w/album.getWidth(), h/album.getHeight());
        float dx = (w-album.getWidth()*scale)/2, dy = (h-album.getHeight()*scale)/2;
        crop.set(dx,dy,w-dx,h-dy);
        paint.setColorFilter(saturate ? vivid : null);
        canvas.drawBitmap(album,null,crop,paint);
        paint.setColorFilter(null);
    }

    private void drawBlur(Canvas canvas, float w, float h) {
        if (blur == null) {
            int rw = Math.max(1,Math.round(w/6)), rh = Math.max(1,Math.round(h/6));
            blur = new RenderNode("Media artwork");
            blur.setPosition(0,0,rw,rh);
            float radius = Math.max(1f,rh*.32f);
            blur.setRenderEffect(RenderEffect.createBlurEffect(radius,radius,Shader.TileMode.CLAMP));
        }
        if (!blur.hasDisplayList()) {
            Canvas recording = blur.beginRecording();
            try { drawCover(recording,blur.getWidth(),blur.getHeight(),true); }
            finally { blur.endRecording(); }
        }
        int save = canvas.save();
        try {
            canvas.scale(w/blur.getWidth(),h/blur.getHeight());
            canvas.drawRenderNode(blur);
        } finally { canvas.restoreToCount(save); }
    }

    @Override public void draw(Canvas canvas) {
        var output=ControlCenterGlass.output();
        if (output!=null && hasCover()) {
            if (glass==null) glass=new GlassOptics.Art();
            if (glass.draw(canvas,this,output)) return;
        } else if (glass!=null) {
            glass.clear();
            glass=null;
        }
        drawPlain(canvas);
    }

    void drawPlain(Canvas canvas) {
        if (area.isEmpty() || shade == null) return;
        if (outgoing == null || mix == 255) {
            drawLayer(canvas);
            return;
        }
        outgoing.drawLayer(canvas);
        if (mix == 0) return;
        int layer = canvas.saveLayerAlpha(area, mix);
        try { drawLayer(canvas); }
        finally { canvas.restoreToCount(layer); }
    }

    private void drawLayer(Canvas canvas) {
        int save = canvas.save();
        try {
            if (!nativeOutline) canvas.clipPath(clip);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xb42c3444);
            canvas.drawRect(area,paint);
            paint.setColor(0xffffffff);
            if (album != null && !album.isRecycled() && !softwareFallback) {
                try {
                    if (style == FULL_ART && (canvas.isHardwareAccelerated() || album.getConfig()!=Bitmap.Config.HARDWARE))
                        drawCover(canvas,area.width(),area.height(),false);
                    else if (canvas.isHardwareAccelerated()) drawBlur(canvas,area.width(),area.height());
                    else if (album.getConfig()!=Bitmap.Config.HARDWARE) {
                        if (swatches == null) {
                            Bitmap small = Bitmap.createBitmap(18,9,Bitmap.Config.ARGB_8888);
                            drawCover(new Canvas(small),18,9,true);
                            swatches = Bitmap.createScaledBitmap(small,3,2,true);
                        }
                        canvas.drawBitmap(swatches,null,area,paint);
                    }
                } catch (RuntimeException | LinkageError unsupported) {
                    softwareFallback = true;
                }
            }
            paint.setColorFilter(null);
            paint.setColor(0xffffffff);
            paint.setShader(shade);
            canvas.drawRect(area,paint);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
