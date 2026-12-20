package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Shared by the native voice-print drawable and its read-only keyguard presentation. */
final class MediaWaveBars {
    private MediaWaveBars() {}

    static float breath(MediaWaveOptions.Appearance look) { return look.spring() ? 1.145f : 1f; }
    static float settleGain(long elapsedMs) {
        float remaining = Math.clamp(1f - elapsedMs/300f,0f,1f);
        return remaining*remaining*(3 - 2*remaining);
    }
    static float width(MediaWaveOptions.Appearance look, int count, float density) {
        return count * (density * look.widthTenths() / 10) * breath(look)
                + (count-1) * (density * look.gapTenths() / 10);
    }

    static void paint(Canvas canvas, Paint paint, MediaWaveRedraw redraw, int count, float x, float y,
                      float tall, float barWidth, float gap, float breath, float scale,
                      MediaWaveLevels frozen, MediaWaveFeature live, float gain) {
        float step = barWidth * breath + gap;
        float first = x - step * (count - 1) / 2;
        float shortBar = Math.min(tall, barWidth);
        for (int i=0;i<count;i++) {
            float level = frozen != null ? frozen.at(i)*gain : live != null ? live.level(i) : 0;
            redraw.record(i, level);
            float width = barWidth * (1 + (breath - 1) * level);
            float height = shortBar + (tall - shortBar) * level;
            float center = first + i * step;
            float radius = Math.min(width, height) / 2;
            canvas.drawRoundRect(center - width/2, y - height/2, center + width/2, y + height/2, radius, radius, paint);
        }
        redraw.finish(count, (tall - shortBar) * scale, (breath - 1) * barWidth * scale);
    }
}
