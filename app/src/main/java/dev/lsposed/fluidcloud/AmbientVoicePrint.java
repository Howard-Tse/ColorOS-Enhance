package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** When the sampler is off, only the verified OEM voice-print knows its current bar heights. */
final class AmbientVoicePrint {
    private final MediaWaveStyle style;
    private final float[] heights;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    AmbientVoicePrint(MediaWaveStyle style, Drawable drawable, boolean settle) {
        this.style = style;
        heights = new float[style.bars().size()];
        Rect bounds = drawable.getBounds();
        if (!settle || bounds.isEmpty() || bounds.width() > 512 || bounds.height() > 512) return;
        // Render only the known vector drawable once. Never read from a window or the album art.
        Bitmap mask = Bitmap.createBitmap(bounds.width(),bounds.height(),Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(mask);
            canvas.translate(-bounds.left,-bounds.top);
            drawable.draw(canvas);
            for (int i=0; i<heights.length; i++) {
                var bar = style.bars().get(i);
                int x = Math.clamp((int)(bar.x()*mask.getWidth()/style.width()),0,mask.getWidth()-1);
                int rows = 0;
                for (int y=0; y<mask.getHeight(); y++) if ((mask.getPixel(x,y) >>> 24) > 16) rows++;
                heights[i] = Math.min(bar.max(),rows*style.height()/mask.getHeight());
            }
        } catch (RuntimeException | LinkageError unsupported) {
            // Some hardware-only vector implementations cannot draw onto a software canvas.
            java.util.Arrays.fill(heights,0);
        } finally { mask.recycle(); }
    }

    void draw(Canvas canvas, Drawable drawable, float gain) {
        Rect bounds = drawable.getBounds();
        int save = canvas.save();
        try {
            canvas.translate(bounds.left,bounds.top);
            canvas.scale(bounds.width()/style.width(),bounds.height()/style.height());
            paint.setColorFilter(drawable.getColorFilter());
            for (int i=0; i<heights.length; i++) {
                var bar = style.bars().get(i);
                float r = bar.width()/2;
                float half = r + Math.max(0,heights[i]/2-r)*gain;
                paint.setColor(bar.color());
                paint.setAlpha(Math.round(paint.getAlpha()*drawable.getAlpha()/255f));
                canvas.drawRoundRect(bar.x()-r,bar.y()-half,bar.x()+r,bar.y()+half,r,r,paint);
            }
        } finally { canvas.restoreToCount(save); }
    }
}
