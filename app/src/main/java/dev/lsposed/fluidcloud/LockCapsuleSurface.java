package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.SystemClock;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;
import android.content.Context;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;

/** A non-touchable child of the stock keyguard overlay. No window or independent display. */
final class LockCapsuleSurface extends View {
    private final float density;
    private final Paint shell = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF(), viewport = new RectF();
    private final Rect hole = new Rect();
    private final RenderNode nativeFrame = new RenderNode("LockscreenMiniCard");
    private final Runnable redraw = this::invalidate;
    private StaticLayout layout;
    private CapsuleMarqueeTrack track;
    private CapsuleMarqueeTrack.Units glyphs;
    private CapsuleMarqueeOptions marquee;
    private Drawable icon;
    private LockMediaFace media;
    private LockNativeLayer nativeLayer;
    private int nativeTop, nativeCenter;
    private int progress, desiredWidth, desiredHeight, imageSize;
    private boolean ambient;
    private long start;
    private CloudConfig config;
    Runnable failure;

    LockCapsuleSurface(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        paint.setColor(Color.WHITE);
        paint.setTextSize(13 * density);
        paint.setFakeBoldText(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        setClickable(false);
    }

    void clear() {
        removeCallbacks(redraw);
        if (failure != null) removeCallbacks(failure);
        box.setEmpty();
        layout = null;
        icon = null;
        media = null;
        nativeLayer = null;
        glyphs = null;
        track = null;
        nativeFrame.discardDisplayList();
    }

    boolean bind(LockCapsuleContent content, CloudConfig next, boolean dozing, int opacity, int width, int height, Rect cutout) {
        return bind(content,next,dozing,opacity,width,height,cutout,null,null);
    }

    boolean bind(LockCapsuleContent content, CloudConfig next, boolean dozing, int opacity, int width, int height,
                 Rect cutout, MediaWaveFeature waves, LockMediaTemplate template) {
        return bind(content,next,dozing,opacity,width,height,cutout,waves,template,false);
    }
    boolean bind(LockCapsuleContent content, CloudConfig next, boolean dozing, int opacity, int width, int height,
                 Rect cutout, MediaWaveFeature waves, LockMediaTemplate template, boolean indicators) {
        clear();
        config = next;
        ambient = dozing;
        setAlpha(dozing ? opacity / 100f : 1f);
        marquee = config.capsuleMarquee();
        progress = content.progress();
        hole.set(cutout);
        nativeTop = nativeCenter = -1;
        desiredHeight = config.capsuleSize().heightPx(Math.round(30 * density), density, height);
        imageSize = Math.min(Math.round(20 * density), Math.round(desiredHeight * .76f));
        int natural;
        if (content.nativePill()) {
            View view = content.pill().view();
            natural = view.getWidth();
            desiredHeight = view.getHeight();
            if (natural <= 0 || natural > width || desiredHeight <= 0 || desiredHeight > height) return false;
            NativeMediaWave.LockSlot slot = null;
            if (content.mediaPlayer() != null && (dozing || config.realtimeMediaWave())) {
                slot = content.wave();
                if (slot == null) return false;
            }
            nativeLayer = new LockNativeLayer(content.pill(),slot,indicators);
            natural = nativeLayer.width();
            if (!nativeLayer.prepare(dozing)) return false;
        } else if (content.mediaPlayer() != null) {
            if (template != null && config.realtimeMediaWave()
                    && !template.accommodates(hole.width(), density, config.extras().waveOptions().appearance()))
                template = null;
            media = new LockMediaFace(content, load(content.icon()), config, density, waves, template, dozing);
            natural = media.naturalWidth(hole.width());
            if (template != null) {
                desiredHeight = template.height();
                nativeTop = template.top();
            }
        } else if (content.nativeMini() != null) {
            View mini = content.nativeMini();
            // Only a detached lock template may be measured here. Never relayout the list.
            if (mini.getParent() == null) {
                mini.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
                mini.layout(0, 0, mini.getMeasuredWidth(), mini.getMeasuredHeight());
            }
            if (mini.getWidth() <= 0 || mini.getHeight() <= 0 || mini.getHeight() > height * 2) return false;
            nativeFrame.setPosition(0, 0, mini.getWidth(), mini.getHeight());
            Canvas recording = nativeFrame.beginRecording();
            try { mini.draw(recording); } finally { nativeFrame.endRecording(); }
            natural = Math.round((float) mini.getWidth() * desiredHeight / mini.getHeight() + 8 * density) + hole.width();
        } else {
            String caption = content.caption().replace('\n', ' ').replace('\r', ' ').strip();
            if (caption.isEmpty()) return false;
            if (caption.length() > 256) caption = caption.substring(0, caption.offsetByCodePoints(0, 128));
            layout = NativeCapsuleMarquee.completeSingleLine(caption, paint, false, false);
            if (layout == null) return false;
            icon = load(content.icon());
            glyphs = CapsuleMarqueeTrack.Units.measure(layout, false, 0, density);
            natural = CapsuleMarqueeTrack.fittedWidth(desiredHeight, density, icon == null ? 0 : imageSize,
                    layout.getLineWidth(0), hole.width(), 6 * density);
        }
        desiredWidth = nativeLayer != null || media != null && template != null ? Math.min(natural, width)
                : config.capsuleSize().widthPx(Math.max(Math.round(64 * density), natural), density, width);
        start = SystemClock.uptimeMillis();
        invalidate();
        return true;
    }

    private Drawable load(Icon source) {
        if (source != null && (source.getType() == Icon.TYPE_RESOURCE || source.getType() == Icon.TYPE_BITMAP
                || source.getType() == Icon.TYPE_ADAPTIVE_BITMAP)) {
            try { return source.loadDrawable(getContext()); }
            catch (RuntimeException unavailable) { return null; }
        }
        return null;
    }
    void nativePlacement(Rect bounds) {
        if (nativeLayer == null || bounds == null) return;
        nativeCenter = bounds.centerX();
        nativeTop = bounds.top;
    }
    boolean nativeReady() { return nativeLayer == null || nativeLayer.ready(); }
    private String livePlayer() {
        return nativeLayer != null ? nativeLayer.player() : media != null && media.live() ? media.player : null;
    }
    boolean liveWave() { return !ambient && getVisibility()==VISIBLE && livePlayer() != null; }
    boolean acceptsWave(String id) { return liveWave() && livePlayer().equals(id); }
    void waveFrame(MediaWaveEnvelope envelope, boolean settled) {
        if (liveWave() && (nativeLayer != null ? nativeLayer.needsFrame(envelope,settled)
                : media.redraw.needed(envelope,settled))) invalidate();
    }
    boolean place(int width, int height, int leftGuard, int rightGuard, int shift) {
        var position = config.capsulePosition(getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE);
        int center = nativeCenter >= 0 ? nativeCenter
                : (hole.isEmpty() ? width/2 : hole.centerX()) + Math.round(position.horizontalDp() * density);
        int w = Math.min(desiredWidth, rightGuard - leftGuard);
        int h = Math.min(desiredHeight, height);
        float minimum = Math.max(44 * density, hole.width() + 24 * density);
        if (w < minimum || h <= 0) return false;
        // Preserve the camera anchor when an asymmetric icon row needs extra room.
        int centered = 2 * Math.min(center - leftGuard, rightGuard - center);
        if (centered < minimum) return false;
        w = Math.min(w, centered);
        int x = Math.clamp(center - w/2 + shift, leftGuard, rightGuard - w);
        int baseline = nativeTop >= 0 ? nativeTop : Math.round((height-h)/2f
                + (3.75f + position.verticalDp())*density);
        int y = Math.clamp(baseline + shift, 0, height - h);
        if (getLeft() == x && getTop() == y && getWidth() == w && getHeight() == h && !box.isEmpty()
                && (layout == null || track != null)) return true;
        layout(x, y, x+w, y+h);
        box.set(0, 0, w, h);
        if (nativeLayer != null) {
            invalidate();
            return true;
        }
        var style = config.corners().capsule();
        path.rewind();
        CloudCorners.path(path, box, style.enabled() ? style.radius(density, w, h) : h/2f, style.continuous());
        if (media != null) media.place(w, h, hole, x);
        float pad = CapsuleMarqueeTrack.inset(density);
        RectF camera = null;
        if (Rect.intersects(hole, new Rect(x,y,x+w,y+h))) {
            camera = new RectF(hole);
            camera.offset(-x,-y);
            camera.inset(-2 * density,0);
        }
        if (icon != null) {
            int ix = Math.round(pad);
            if (camera != null && camera.left < ix + imageSize && camera.right > ix) ix = Math.round(camera.right);
            icon.setBounds(ix, (h-imageSize)/2, ix+imageSize, (h+imageSize)/2);
            if (ix + imageSize + pad < w) pad = ix + imageSize + CapsuleMarqueeTrack.captionGap(density);
            else icon.setBounds(0,0,0,0);
        }
        viewport.set(pad,0,w - CapsuleMarqueeTrack.inset(density),h);
        if (layout != null) track = CapsuleMarqueeTrack.create(viewport.left, viewport.right, camera, glyphs, density);
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (box.isEmpty() || nativeLayer == null && media == null && layout == null && !nativeFrame.hasDisplayList()) return;
        try {
            if (nativeLayer != null) {
                if (!nativeLayer.ready()) return;
                if (nativeLayer.draw(canvas,getWidth(),getHeight())) postInvalidateOnAnimation();
                (ambient ? DiagnosticPoint.AOD_CAPSULE : DiagnosticPoint.LOCK_CAPSULE).observed();
                return;
            }
            shell.setColor(Color.BLACK);
            canvas.drawPath(path, shell);
            int save = canvas.save();
            try {
                canvas.clipPath(path);
                if (media != null) {
                    if (media.draw(canvas, path)) postInvalidateOnAnimation();
                }
                else if (layout != null && track != null) drawCaption(canvas);
                else if (nativeFrame.hasDisplayList() && canvas.isHardwareAccelerated()) drawNative(canvas);
                if (progress >= 0) {
                    shell.setColor(0xff75c8ff);
                    canvas.drawRect(0, getHeight()-2*density, getWidth() * progress/100f, getHeight(), shell);
                }
            } finally { canvas.restoreToCount(save); }
            (ambient ? DiagnosticPoint.AOD_CAPSULE : DiagnosticPoint.LOCK_CAPSULE).observed();
        } catch (RuntimeException | LinkageError error) { if (failure != null) post(failure); }
    }

    private void drawNative(Canvas canvas) {
        float gap = Math.max(0, Math.min(getRight(),hole.right) - Math.max(getLeft(),hole.left));
        float scale = Math.min((getWidth()-gap-6*density)/nativeFrame.getWidth(), (float)getHeight()/nativeFrame.getHeight());
        if (scale <= 0) return;
        float left = (getWidth()-gap-scale*nativeFrame.getWidth())/2;
        float top = (getHeight()-scale*nativeFrame.getHeight())/2;
        float split = Math.max(0, hole.left-getLeft());
        for (int side=0;side < (gap > 0 ? 2 : 1);side++) {
            int save = canvas.save();
            if (gap > 0) canvas.clipRect(side == 0 ? 0 : split+gap, 0, side == 0 ? split : getWidth(), getHeight());
            canvas.translate(left + side*gap, top);
            canvas.scale(scale,scale);
            canvas.drawRenderNode(nativeFrame);
            canvas.restoreToCount(save);
        }
    }

    private void drawCaption(Canvas canvas) {
        if (icon != null) icon.draw(canvas);
        float width = layout.getLineWidth(0);
        float distance = Math.max(0, width - track.width());
        float period = width + density*20;
        float x = track.left();
        removeCallbacks(redraw);
        boolean scrolling = !ambient && marquee.enabled() && distance > 0 && getVisibility() == VISIBLE;
        if (scrolling) {
            var frame = marquee.frame(distance, period, density, SystemClock.uptimeMillis()-start);
            x -= frame.offset();
            if (frame.delay() >= 0) postOnAnimationDelayed(redraw, Math.max(0,frame.delay()-16));
        }
        CapsuleMarqueeTrack.Strip copy = (first,limit) -> {
            if (glyphs.glyphs() == null) layout.draw(canvas);
            else glyphs.glyphs().draw(canvas, first, limit);
        };
        float y = (getHeight()-layout.getHeight())/2f;
        track.draw(canvas, viewport, x, y, glyphs, copy);
        if (scrolling && x + period < track.end()) track.draw(canvas, viewport, x + period, y, glyphs, copy);
    }
}
