package dev.howard.colorosenhance.controlcenter;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;
import android.widget.TextView;

/** A single-line overlay for tile and media labels. Keep the native text and its actions intact. */
final class FreeTileMarquee extends Drawable {
    private final TextView title;
    private View host;
    private final TextPaint paint = new TextPaint();
    private StaticLayout line;
    private String text;
    private CharSequence measured;
    private Layout layout;
    private float distance, originalAlpha, offset;
    private int width,color;
    private final Matrix placement=new Matrix();
    private LinearGradient gradient;
    private int leftColor,rightColor;
    private static final float HOLD=2.4f;
    private static final long STEP_MS=33;
    private final Runnable tick=this::advance;
    private float travel,phase;
    private long lastTick;

    FreeTileMarquee(TextView title) { this.title=title; }

    boolean active() { return host!=null; }

    static float position(float time,float travel) {
        // One pass in each direction, with time to read both ends.
        float end=2*(travel+HOLD);
        float t=Math.clamp(time,0f,end);
        return Math.clamp(Math.min(t-HOLD,end-t),0f,travel);
    }

    static long delay(float time,float travel,float scale) {
        float half=HOLD+travel;
        float local=time<half?time:time-half;
        return STEP_MS+Math.round(Math.max(0,HOLD-local)*1000*scale);
    }

    static float edge(float hidden,float fade) {
        return fade<=0?1:1-Math.clamp(hidden/fade,0f,1f);
    }

    void sync(boolean reading,boolean relayout) {
        // Most labels fit. A frame of the shade spring, a sibling's marquee
        // or media playback doesn't change the TextView's layout or text.
        var label=title.getText();
        int w=title.getWidth()-title.getCompoundPaddingLeft()-title.getCompoundPaddingRight();
        if (host!=null) alignBounds();
        boolean unchanged=!relayout && measured!=null && measured==label && layout==title.getLayout()
                && width==w
                && (label instanceof String || text.contentEquals(label));
        if (unchanged && line==null) return;
        // The scheduled update already checks ancestor visibility and focus.
        if (host!=null && reading && unchanged && color==title.getCurrentTextColor() && ValueAnimator.areAnimatorsEnabled()) {
            if (title.getAlpha()!=0) title.setAlpha(0);
            return;
        }
        if (!reading || !title.isShown() || !title.hasWindowFocus() || title.getWindowVisibility()!=View.VISIBLE
                || !ValueAnimator.areAnimatorsEnabled()) { stop(); return; }
        if (w<=0 || label==null || label.length()==0) { stop(); return; }
        if (text!=null && width==w && text.contentEquals(label) && paint.equalsForTextMeasurement(title.getPaint())
                && color==title.getCurrentTextColor()) {
            measured=label;
            layout=title.getLayout();
            if (line!=null && host==null) attach();
            else if (host!=null && title.getAlpha()!=0) title.setAlpha(0);
            return;
        }
        stop();
        width=w;
        measured=label;
        layout=title.getLayout();
        text=label.toString();
        String content=text.replace('\n',' ').replace('\r',' ');
        paint.set(title.getPaint());
        color=title.getCurrentTextColor();
        paint.setColor(color);
        paint.setShader(null);
        float length=Layout.getDesiredWidth(content,paint);
        if (length<=w+1 || !Float.isFinite(length) || length>32768) return;
        line=StaticLayout.Builder.obtain(content,0,content.length(),paint,Math.max(2*w,(int)Math.ceil(length)+2))
                .setMaxLines(1).setIncludePad(false).build();
        distance=line.getLineWidth(0)-width;
        if (distance<=1) { line=null; return; }
        travel=Math.max(.8f,distance/(title.getTextSize()*1.55f));
        attach();
    }

    private void attach() {
        if (!(title.getParent() instanceof View parent)) return;
        alignBounds();
        originalAlpha=title.getAlpha();
        title.setAlpha(0);
        host=parent;
        host.getOverlay().add(this);
        lastTick=SystemClock.uptimeMillis();
        host.postDelayed(tick,delay(phase,travel,ValueAnimator.getDurationScale()));
    }

    private void alignBounds() {
        // ViewOverlay invalidates in the parent's coordinates, including the right column of a media card.
        setBounds(title.getLeft(),title.getTop(),title.getRight(),title.getBottom());
    }

    // Don't subscribe the whole shade to display-rate animation callbacks.
    // Sleep through both holds, and use elapsed time so slow frames don't
    // accumulate extra delay or change the text's scrolling speed.
    private void advance() {
        if (host==null) return;
        float scale=ValueAnimator.getDurationScale();
        if (!(scale>0) || !ValueAnimator.areAnimatorsEnabled() || title.getParent()!=host
                || !title.isShown() || !title.hasWindowFocus() || !title.isAttachedToWindow()
                || title.getWindowVisibility()!=View.VISIBLE) { stop(); return; }
        float previous=offset;
        updatePosition(scale);
        if (offset!=previous) invalidateSelf();
        host.postDelayed(tick,delay(phase,travel,scale));
    }

    private void updatePosition(float scale) {
        long now=SystemClock.uptimeMillis();
        phase=(phase+(now-lastTick)/(1000f*scale))%(2*(travel+HOLD));
        lastTick=now;
        offset=distance*position(phase,travel)/travel;
    }

    // No delayed wakeup after the shade closes. Keep short labels measured.
    void pause() { if (host!=null) stop(); }

    // A media layout may temporarily hide both rows more often than the first
    // tick runs. Count the visible interval even when it ends inside a hold.
    void suspend() {
        if (host==null) return;
        float scale=ValueAnimator.getDurationScale();
        if (!(scale>0) || !ValueAnimator.areAnimatorsEnabled()) { stop(); return; }
        updatePosition(scale);
        detach();
    }

    private void detach() {
        if (host==null) return;
        host.removeCallbacks(tick);
        host.getOverlay().remove(this);
        host=null;
        if (title.getAlpha()==0) title.setAlpha(originalAlpha);
    }

    void stop() {
        detach();
        measured=null;
        layout=null;
        gradient=null;
        line=null;
        text=null;
        phase=offset=0;
    }

    @Override public void draw(Canvas canvas) {
        if (line==null) return;
        int save=canvas.save();
        try {
            canvas.translate(title.getLeft()+title.getCompoundPaddingLeft(),title.getTop());
            canvas.clipRect(0,0,width,title.getHeight());
            float x=line.getParagraphDirection(0)<0?distance-offset:offset;
            float fade=Math.min(width*.17f,title.getTextSize()*.65f);
            int color=alpha(title.getCurrentTextColor(),originalAlpha);
            float origin=line.getLineLeft(0)+x;
            int first=alpha(color,edge(x,fade)),last=alpha(color,edge(distance-x,fade));
            if (gradient==null || first!=leftColor || last!=rightColor) {
                leftColor=first;rightColor=last;
                gradient=new LinearGradient(0,0,width,0,new int[]{first,color,color,last},
                        new float[]{0,fade/width,1-fade/width,1},Shader.TileMode.CLAMP);
                paint.setShader(gradient);
                paint.setAlpha(255);
            }
            placement.setTranslate(origin,0);
            gradient.setLocalMatrix(placement);
            canvas.translate(-origin,title.getBaseline()-line.getLineBaseline(0));
            line.draw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    private static int alpha(int color,float factor) {
        return (color&0x00ffffff) | (Math.round((color>>>24)*factor)<<24);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
