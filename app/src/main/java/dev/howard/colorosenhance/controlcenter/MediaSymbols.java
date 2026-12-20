package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Replace only the visible glyphs. The transport controls keep their listeners and accessibility nodes. */
final class MediaSymbols {
    private final List<Symbol> icons = new ArrayList<>();
    private final Field state;
    private final View play;

    MediaSymbols(WideMediaCard.Parts parts) {
        play = parts.play();
        Field playback = null;
        try {
            Field candidate = NativeControlCenter.field(play.getClass(), "state");
            if (candidate.getType() == int.class) playback = candidate;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Older controls without a known playing state keep their own play/pause graphic.
        }
        state = playback;
        add(parts.output(), Kind.OUTPUT);
        add(parts.previous(), Kind.PREVIOUS);
        add(parts.next(), Kind.NEXT);
        if (state != null) add(play, Kind.PLAY);
    }

    private void add(View host, Kind kind) {
        if (host instanceof ImageView || host instanceof ViewGroup) icons.add(new Symbol(host,kind));
    }

    void sync(boolean active, int tint) {
        int playback = 0;
        if (active && state != null) {
            try { playback = state.getInt(play); } catch (IllegalAccessException ignored) {}
        }
        for (Symbol icon : icons) {
            if (icon.host == play) {
                icon.sync(active && (playback == 2 || playback == 3), playback == 3, tint);
            } else icon.sync(active,false,tint);
        }
    }

    enum Kind { OUTPUT, PREVIOUS, PLAY, NEXT }

    static final class Symbol extends Drawable {
        final View host;
        private final Kind kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final List<ImageView> images = new ArrayList<>();
        private Drawable original;
        private int[] alphas;
        private boolean applied, pause, pressed;
        private int color = 0xffffffff;

        Symbol(View host, Kind kind) {
            this.host = host;
            this.kind = kind;
            if (host instanceof ImageView image) images.add(image);
            else if (host instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (group.getChildAt(i) instanceof ImageView image) images.add(image);
                }
            }
        }

        void sync(boolean active, boolean playing, int tint) {
            if (images.isEmpty()) return;
            if (active != applied) {
                if (active) {
                    alphas = new int[images.size()];
                    for (int i = 0; i < images.size(); i++) {
                        ImageView image = images.get(i);
                        alphas[i] = image.getImageAlpha();
                        image.setImageAlpha(0);
                    }
                    original = host.getForeground();
                    host.setForeground(this);
                } else {
                    if (host.getForeground() == this) host.setForeground(original);
                    original = null;
                    for (int i = 0; i < images.size(); i++) images.get(i).setImageAlpha(alphas[i]);
                }
                applied = active;
            }
            if (!active) return;
            setBounds(0,0,host.getWidth(),host.getHeight());
            if (pause != playing || pressed != host.isPressed() || color != tint) {
                color = tint;
                pause = playing;
                pressed = host.isPressed();
                invalidateSelf();
            }
        }

        @Override public void draw(Canvas canvas) {
            float w = getBounds().width(), h = getBounds().height();
            int save = canvas.save();
            canvas.translate(w/2f,h/2f);
            float unit = Math.min(w,h) / 100f * (pressed ? .88f : 1f);
            canvas.scale(unit,unit);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            switch (kind) {
                case OUTPUT -> {
                    paint.setColor((color & 0xffffff) | 0x33000000);
                    canvas.drawCircle(0,0,48,paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3.8f);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setColor((color & 0xffffff) | 0x48000000);
                    paint.setStrokeWidth(1.25f);
                    canvas.drawCircle(0,0,47.5f,paint);
                    paint.setColor(color);
                    paint.setStrokeWidth(4.2f);
                    for (int r = 16; r <= 26; r += 10)
                        canvas.drawArc(-r,-r-3,r,r-3,136,268,false,paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(0,-3,4,paint);
                    canvas.save();
                    canvas.translate(0,17);
                    canvas.rotate(-90);
                    triangle(canvas, 0,0,20,32);
                    canvas.restore();
                }
                case PLAY -> {
                    if (pause) {
                        canvas.drawRoundRect(-17,-25,-4,25,3,3,paint);
                        canvas.drawRoundRect(4,-25,17,25,3,3,paint);
                    } else triangle(canvas,4,0,43,52);
                }
                case PREVIOUS, NEXT -> {
                    if ((kind == Kind.PREVIOUS) != (host.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL))
                        canvas.scale(-1,1);
                    triangle(canvas,-14,0,34,42);
                    triangle(canvas,14,0,34,42);
                }
            }
            canvas.restoreToCount(save);
        }

        private void triangle(Canvas canvas, float cx, float cy, float w, float h) {
            float l = cx-w/2, r = cx+w/2, t = cy-h/2, b = cy+h/2, k = w*.14f;
            path.rewind();
            path.moveTo(l,t+k);
            path.quadTo(l,t-k*.28f,l+k,t+k*.38f);
            path.lineTo(r-k,cy-k*.8f);
            path.quadTo(r+k*.27f,cy,r-k,cy+k*.8f);
            path.lineTo(l+k,b-k*.38f);
            path.quadTo(l,b+k*.28f,l,b-k);
            path.close();
            canvas.drawPath(path,paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
