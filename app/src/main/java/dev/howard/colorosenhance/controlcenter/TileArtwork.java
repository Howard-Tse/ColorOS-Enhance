package dev.howard.colorosenhance.controlcenter;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.service.quicksettings.Tile;
import dev.howard.colorosenhance.icons.IconArtwork;
import java.io.IOException;
import java.util.zip.ZipFile;

/** Immutable artwork shared by previews and the live ImageView. Decode off the UI thread. */
public final class TileArtwork {
    private static final int CELL = 112;
    private final Bitmap bitmap;
    private final TileGlyph glyph;

    private TileArtwork(Bitmap bitmap, TileGlyph glyph) {
        this.bitmap = bitmap;
        this.glyph = glyph;
    }

    public static TileArtwork load(String apk, String source) throws IOException {
        if (source.startsWith("@")) {
            var imported = TileStyles.Style.image(source).withTint(false);
            var mark = new IconArtwork(null).imported(imported);
            if (mark == null) throw new IOException("Missing tile image");
            var image = Bitmap.createBitmap(192,192, Bitmap.Config.ARGB_8888);
            mark.draw(new Canvas(image), new RectF(0,0,192,192), Color.WHITE);
            return new TileArtwork(image, null);
        }
        var glyph = TileGlyph.valueOf(source);
        try (var file = new ZipFile(apk)) {
            var entry = file.getEntry("assets/tiles/" + glyph.name() + ".png");
            if (entry == null) throw new IOException("Missing tile asset");
            try (var input = file.getInputStream(entry)) {
                Bitmap image = BitmapFactory.decodeStream(input);
                int frames = 2 + glyph.forward + glyph.reverse + glyph.signalFrames();
                int columns = Math.min(10, frames);
                if (image == null || image.getWidth() != columns * CELL ||
                        image.getHeight() != ((frames + columns - 1) / columns) * CELL)
                    throw new IOException("Bad tile atlas");
                Bitmap mask = image.extractAlpha();
                image.recycle();
                return new TileArtwork(mask, glyph);
            }
        }
    }

    public Face face(String spec, TileStyles.Style style, boolean active, boolean night) {
        return tileFace(spec,style,active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE,night);
    }

    Face tileFace(String spec, TileStyles.Style style, int status, boolean night) {
        return tileFace(spec,style,status,night,-1,false);
    }

    Face tileFace(String spec, TileStyles.Style style, int status, boolean night, int level, boolean visible) {
        boolean active = status == Tile.STATE_ACTIVE;
        boolean selected = glyph == null ? active : glyph.selected(spec, active);
        // Let the host supply disabled contrast, including for user-colored artwork.
        String choice = status == Tile.STATE_UNAVAILABLE ? "system" : style.color(active);
        boolean original = glyph == null && "original".equals(choice);
        int ink = choice.startsWith("#") ? Color.parseColor(choice)
                : "ios".equals(choice) && glyph != null ? glyph.color(selected, night) : Color.WHITE;
        int strength = glyph == null || status == Tile.STATE_UNAVAILABLE ? -1 : glyph.signalLevel(spec,active,level);
        boolean pulse = glyph == TileGlyph.ReplayKit && active && style.motion() && visible
                && TileGlyph.match(spec) == TileGlyph.ReplayKit;
        return new Face(this, status, selected, style.scale(), ink, original, strength, pulse,
                "system".equals(choice) || "ios".equals(choice) && glyph == null);
    }

    public record Face(TileArtwork art, int status, boolean selected, int scale, int ink, boolean original, int level, boolean pulse, boolean system) {
        public Drawable drawable(Face previous) {
            return new Frames(this, previous, null).newDrawable();
        }
    }

    // SystemUI displays a ConstantState clone and can replace its tint before setIcon.
    // Remember the actual painted color per binding, without retaining old drawables.
    static final class Frames extends Drawable.ConstantState {
        private static final int CHANGE_MS = 250;
        // The active surface is still light in the first part of its fade.
        private static final int HOLD_MS = 100;
        final Face face, previous;
        final long start;
        final SignalTransition signal;
        final int count, duration;
        private final Integer offFrom;
        private int drawnInk;
        private boolean painted, stopped;

        void stop() { stopped = true; }
        int pulseFrame(long elapsed) {
            return !stopped && face.pulse ? 2 + (int)((elapsed % 1000) * 30 / 1000) : -1;
        }

        static Frames update(Face face, Frames last, boolean animate) {
            if (last != null && last.stopped) last = null;
            if (last != null && last.face.equals(face)) return last;
            if (animate && last != null && face.art == last.face.art && face.status == last.face.status
                    && face.level != last.face.level && face.scale == last.face.scale
                    && face.ink == last.face.ink && face.system == last.face.system) {
                return new Frames(face,last,SystemClock.uptimeMillis());
            }
            // Losing availability is not an off animation. Never carry its tint across that boundary.
            boolean play = animate && last != null && last.face.status != face.status
                    && last.face.status != Tile.STATE_UNAVAILABLE && face.status != Tile.STATE_UNAVAILABLE;
            return bind(face,play ? last : null,face.status == Tile.STATE_ACTIVE);
        }

        static Frames bind(Face face, Frames last, boolean active) {
            boolean fade = !active && last != null && last.painted && !last.face.original && !face.original;
            return new Frames(face, last == null ? null : last.face, fade ? last.drawnInk : null);
        }

        private Frames(Face face, Face previous, Integer offFrom) {
            this.face = face;
            start = SystemClock.uptimeMillis();
            signal = null;
            this.previous = previous;
            this.offFrom = offFrom;
            count = previous != null && previous.art == face.art && previous.selected != face.selected
                    && face.art.glyph != null ? face.art.glyph.frames(face.selected) : 0;
            duration = previous == null ? 0 : count == 0 ? CHANGE_MS : Math.round(1000f * count / 30);
        }

        private Frames(Face face, Frames last, long now) {
            this.face = face;
            // A callback may arrive mid-toggle. Preserve the switch and its tint clock.
            start = last.start;
            previous = last.previous;
            offFrom = last.offFrom;
            count = last.count;
            duration = last.duration;
            signal = last.face.level < 0 || face.level < 0 ? null
                    : new SignalTransition(face.art.glyph.signalFrames(), last.face.level,
                            face.level, last.signal, now);
        }

        private int tint(int target, long elapsed) {
            if (offFrom == null || elapsed >= CHANGE_MS) return target;
            if (elapsed <= HOLD_MS) return offFrom;
            float t = (elapsed - HOLD_MS) / (float)(CHANGE_MS - HOLD_MS);
            return androidx.core.graphics.ColorUtils.blendARGB(offFrom,target,t*t*(3f-2f*t));
        }

        @Override public int getChangingConfigurations() { return 0; }
        @Override public Drawable newDrawable() { return new Icon(this); }
    }

    private static final class Icon extends Drawable {
        final Frames sequence;
        final Runnable nextPulse = this::invalidateSelf;
        final Rect src = new Rect();
        final RectF dst = new RectF();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        ColorStateList tint;
        int opacity = 255, systemColor = Color.WHITE;
        ColorFilter filter;
        android.graphics.PorterDuffColorFilter bitmapTint;
        int bitmapInk;

        Icon(Frames sequence) { this.sequence = sequence; }
        @Override public ConstantState getConstantState() { return sequence; }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getAlpha() { return opacity; }
        @Override public void setAlpha(int alpha) { opacity = alpha; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter colorFilter) { filter = colorFilter; invalidateSelf(); }
        @Override public ColorFilter getColorFilter() { return filter; }
        @Override public boolean isStateful() { return tint != null && tint.isStateful(); }
        @Override public void setTintList(ColorStateList colors) {
            tint = colors;
            if (onStateChange(getState())) invalidateSelf();
        }
        @Override protected boolean onStateChange(int[] state) {
            int next = tint == null ? Color.WHITE : tint.getColorForState(state,tint.getDefaultColor());
            if (systemColor == next) return false;
            systemColor = next;
            return true;
        }
        @Override public void draw(Canvas canvas) {
            if (getBounds().isEmpty()) return;
            long now = SystemClock.uptimeMillis();
            long elapsed = now - sequence.start;
            float progress = sequence.duration == 0 ? 1f : Math.min(1f, (float)elapsed / sequence.duration);
            boolean changing = !sequence.stopped && sequence.signal != null && sequence.signal.running(now)
                    && android.animation.ValueAnimator.areAnimatorsEnabled();
            if (!sequence.stopped && (progress < 1f || changing)) invalidateSelf();
            Face current = sequence.face;
            int color = sequence.tint(ink(current), elapsed);
            if (progress < 1f && sequence.count == 0) {
                float f = progress * progress * (3f - 2f * progress);
                if (current.art == sequence.previous.art && current.art.glyph != null
                        && current.art.glyph.sameShape()) {
                    if (sequence.offFrom == null)
                        color = androidx.core.graphics.ColorUtils.blendARGB(ink(sequence.previous), color, f);
                    render(canvas, current, 1f, 1f, color, now, changing);
                } else {
                    int outgoing = sequence.offFrom == null ? ink(sequence.previous) : color;
                    render(canvas, sequence.previous, 1f, 1f - f, outgoing, now, false);
                    render(canvas, current, 1f, f, color, now, changing);
                }
            } else render(canvas, current, progress, 1f, color, now, changing);
            sequence.drawnInk = color;
            sequence.painted = true;
        }

        private int ink(Face f) { return f.system ? systemColor : f.ink; }

        private void render(Canvas c, Face face, float progress, float weight, int color, long now, boolean changing) {
            var b = getBounds();
            float half = Math.min(b.width(),b.height()) * face.scale / 200f;
            dst.set(b.exactCenterX()-half,b.exactCenterY()-half,b.exactCenterX()+half,b.exactCenterY()+half);
            var art = face.art;
            Bitmap image = art.bitmap;
            ColorFilter effect = face.system ? filter : null;
            if (art.glyph == null) {
                src.set(0,0,image.getWidth(),image.getHeight());
                if (!face.original && effect == null) {
                    if (bitmapTint == null || bitmapInk != color) {
                        bitmapInk = color;
                        bitmapTint = new android.graphics.PorterDuffColorFilter(color | 0xff000000, android.graphics.PorterDuff.Mode.SRC_IN);
                    }
                    effect = bitmapTint;
                }
            } else {
                int bands = art.glyph.signalFrames();
                if (face.level >= 0 && (changing || face.level < bands)) {
                    // The first two slots are intact switch endpoints. Subsequent masks are disjoint.
                    paint.setColor(color);
                    paint.setColorFilter(effect);
                    float alpha = opacity * weight * Color.alpha(color) / 255f;
                    for (int i = 0; i < bands; i++) {
                        float coverage = changing ? sequence.signal.opacityAt(i,now)
                                : SignalTransition.opacity(face.level,i);
                        src.set((i+2)*CELL,0,(i+3)*CELL,CELL);
                        paint.setAlpha(Math.round(alpha * coverage));
                        c.drawBitmap(image,src,dst,paint);
                    }
                    return;
                }
                int frame = art.glyph.frame(face.selected, progress);
                if (face == sequence.face && face.pulse && isVisible() && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    int next = sequence.pulseFrame(now-sequence.start);
                    if (next >= 0) {
                        frame = next;
                        if (progress >= 1f)
                            scheduleSelf(nextPulse, now + 33);
                    }
                }
                int x = frame % 10 * CELL, y = frame / 10 * CELL;
                src.set(x, y, x+CELL, y+CELL);
            }
            paint.setColor(color);
            paint.setAlpha(Math.round(opacity * weight * Color.alpha(color) / 255f));
            paint.setColorFilter(effect);
            c.drawBitmap(image,src,dst,paint);
        }
    }
}
