package dev.howard.colorosenhance.controlcenter;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.method.TransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.AbsSeekBar;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.*;

/** Reflow a bound 4x2 card in place. No second media session, player, timer or touch listener. */
final class WideMediaCard implements View.OnLayoutChangeListener, View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
    record Parts(ViewGroup content, ImageView cover, View overlay, View output, TextView title, TextView artist,
                 LinearLayout timeline, AbsSeekBar seek, TextView elapsed, TextView total,
                 View previous, View play, View next, View loading) {
        boolean compatible() {
            return timeline.getParent() == content && timeline.getOrientation() == LinearLayout.HORIZONTAL
                    && timeline.getChildCount() == 3 && seek.getParent() == timeline
                    && elapsed.getParent() == timeline && total.getParent() == timeline
                    && cover.getParent() == content && output.getParent() == content
                    && (overlay == null || overlay.getParent() == content)
                    && title.getParent() == content && artist.getParent() == content
                    && previous.getParent() == content && play.getParent() == content
                    && next.getParent() == content && (loading == null || loading.getParent() == content);
        }
    }

    private final Parts p;
    private final TextView idleTitle;
    private final Runnable visible;
    private final Consumer<Throwable> failure;
    private final RemainingTime remaining;
    private final MediaBackdrop backdrop = new MediaBackdrop();
    private final MediaSymbols symbols;
    private MediaSeekGesture seekGesture;
    private final TextView[] labels;
    private final FreeTileMarquee titleScroll, artistScroll;
    private final ColorStateList[] colors;
    private final float[] alpha;
    private final Drawable background;
    private final View bg;
    private final LaunchAnchors anchors;
    private View surface;
    private Drawable savedForeground;
    private ViewOutlineProvider savedOutline, cardOutline;
    private boolean savedClip;
    private final List<SourceBounds> sources = new ArrayList<>();
    private int sourceWidth, sourceHeight;
    private int style, coverAlpha;
    private boolean styled, hiddenCover, transitioning, systemBackground, customText;
    private ValueAnimator fade;
    private Drawable artwork;
    private final MediaPlaceholder placeholder;
    private MediaCoverFrame coverFrame;
    private boolean closed, placed, placedIdle, relayout;
    private long missingSince;

    @SuppressLint("DiscouragedApi")
    private static View child(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
        return id == 0 ? null : root.findViewById(id);
    }

    static WideMediaCard attach(ViewGroup panel, Runnable visible, Consumer<Throwable> failure) {
        LinearLayout timeline = (LinearLayout) child(panel, "ll_container");
        if (timeline == null || !(timeline.getParent() instanceof ViewGroup content))
            throw new IllegalStateException("QS media timeline");
        return new WideMediaCard(new Parts(content, (ImageView) child(content, "oplus_media_cover_image"),
                child(content, "oplus_media_cover_image_overlay"), child(content, "oplus_media_output_switch_btn"),
                (TextView) child(content, "oplus_media_panel_title"), (TextView) child(content, "oplus_media_panel_text"),
                timeline, (AbsSeekBar) child(timeline, "oplus_media_panel_container_progress"),
                (TextView) child(timeline, "oplus_media_panel_container_time"),
                (TextView) child(timeline, "oplus_media_panel_container_all_time"),
                child(content, "oplus_media_panel_action_pre"), child(content, "oplus_media_panel_action_play_or_pause"),
                child(content, "oplus_media_panel_action_next"), child(content, "oplus_dot_animation")), visible, failure,
                child(panel,"bg"), new LaunchAnchors(content),
                child(content, "oplus_media_panel_defaulttip") instanceof TextView tip ? tip : null);
    }

    WideMediaCard(Parts parts, Runnable visible, Consumer<Throwable> failure) {
        this(parts,visible,failure,null,new LaunchAnchors(parts.content));
    }

    WideMediaCard(Parts parts, Runnable visible, Consumer<Throwable> failure, View backgroundView, LaunchAnchors anchors) {
        this(parts, visible, failure, backgroundView, anchors, null);
    }

    WideMediaCard(Parts parts, Runnable visible, Consumer<Throwable> failure, View backgroundView, LaunchAnchors anchors,
                  TextView idleTitle) {
        if (!parts.compatible()) throw new IllegalStateException("QS media hierarchy");
        this.p = parts;
        this.idleTitle = idleTitle != null && idleTitle.getParent() == parts.content ? idleTitle : null;
        this.visible = visible;
        this.failure = failure;
        background = p.content.getBackground();
        bg = backgroundView;
        this.anchors = anchors;
        symbols = new MediaSymbols(parts);
        placeholder = new MediaPlaceholder(parts);
        titleScroll = new FreeTileMarquee(p.title);
        artistScroll = new FreeTileMarquee(p.artist);
        labels = this.idleTitle == null ? new TextView[]{p.title,p.artist,p.elapsed,p.total}
                : new TextView[]{p.title,p.artist,p.elapsed,p.total,this.idleTitle};
        colors = new ColorStateList[labels.length];
        alpha = new float[labels.length];
        remaining = new RemainingTime(p);
        p.content.addOnLayoutChangeListener(this);
        p.content.addOnAttachStateChangeListener(this);
        p.timeline.addOnLayoutChangeListener(this);
        if (p.content.isAttachedToWindow()) onViewAttachedToWindow(p.content);
        p.content.requestLayout();
    }

    void registerTrack(MediaWaves waves, ViewGroup panel) {
        waves.register(p.seek,panel,this);
    }

    boolean ownsTrack(AbsSeekBar bar) {
        return !closed && styled && !placedIdle && p.seek == bar
                && (transitioning || p.timeline.getVisibility() == View.VISIBLE);
    }

    void seekDown(ViewGroup panel, AbsSeekBar seek) throws ReflectiveOperationException {
        if (closed || !styled || transitioning || seek != p.seek) return;
        if (seekGesture == null) seekGesture = new MediaSeekGesture(panel.getClass(), seek);
        seekGesture.down(panel);
    }

    void setStyle(int next) {
        setStyle(next, systemBackground);
    }

    void setStyle(int next, boolean useSystemBackground) {
        if (closed || (next == style && useSystemBackground == systemBackground)) return;
        style = next;
        systemBackground = useSystemBackground;
        relayout = true;
        finishFade();
        backdrop.finish();
        if (!transitioning) p.content.requestLayout();
    }

    // OplusMediaPanelAnimator reads the simple panel's geometry before creating GhostViews.
    // The animator owns their visibility, outlines and alpha until it hands the panel back.
    void transition(boolean running) {
        if (closed || transitioning==running) return;
        transitioning=running;
        sources.clear();
        if (running) {
            stopText();
            if (coverFrame!=null) coverFrame.hideShadow();
            finishFade();
            backdrop.finish();
            if (!styled) return;
            sourceWidth = p.content.getWidth();
            sourceHeight = p.content.getHeight();
            for (int i = 0; i < p.content.getChildCount(); i++) {
                View child = p.content.getChildAt(i);
                if (child.getVisibility() != View.GONE && child.getWidth() > 0 && child.getHeight() > 0)
                    sources.add(new SourceBounds(child,child.getLeft(),child.getTop(),child.getWidth(),child.getHeight()));
            }
        } else {
            if (!systemBackground) ensureOutline();
            relayout = true;
            p.content.requestLayout();
        }
    }

    // An OEM measure pass can reset the source to XML sizes while GhostViews still use the
    // pre-launch coordinates. Keep those bounds without touching the animator's transforms.
    private record SourceBounds(View view, int x, int y, int width, int height) {
        void restore() { fit(view, x, y, width, height); }
    }

    View animationSource(View placeholder) {
        if (!transitioning || !styled || placeholder == null) return placeholder;
        if (placeholder == anchors.seek && p.timeline.getVisibility() == View.VISIBLE) return p.timeline;
        return placeholder;
    }

    @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                         int oldLeft, int oldTop, int oldRight, int oldBottom) {
        if (closed) return;
        try {
            if (transitioning) {
                if (!sources.isEmpty() && p.content.getWidth()==sourceWidth && p.content.getHeight()==sourceHeight) {
                    if (view == p.content) {
                        for (SourceBounds source : sources) source.restore();
                    } else layoutTimeline();
                }
                return;
            }
            if (view == p.content) {
                placed = layoutCard(right - left, bottom - top);
                if (placed && view.isShown()) visible.run();
                syncStyle();
            } else if (placed && p.timeline.getVisibility() == View.VISIBLE) layoutTimeline();
        } catch (RuntimeException | LinkageError error) {
            close();
            failure.accept(error);
        }
    }

    private boolean idle() {
        return idleTitle != null && idleTitle.getVisibility() == View.VISIBLE
                && p.title.getVisibility() != View.VISIBLE;
    }

    private boolean hasMediaRow() {
        // The resumption panel can keep a title but clear both artwork views.
        return idle() || p.title.getVisibility() == View.VISIBLE && p.timeline.getVisibility() == View.VISIBLE
                && (p.cover.getVisibility() == View.VISIBLE
                || idleTitle != null && p.cover.getVisibility() == View.INVISIBLE);
    }

    private boolean layoutCard(int w, int h) {
        relayout = false;
        placedIdle = idle();
        TextView heading = placedIdle ? idleTitle : p.title;
        boolean track = p.timeline.getVisibility() == View.VISIBLE;
        if (h < 1 || w < 1.5f*h || !hasMediaRow()) return false;
        int rowHeight = track ? p.timeline.getMeasuredHeight() : 0;
        int titleHeight = heading.getMeasuredHeight();
        int artistHeight = !placedIdle && p.artist.getVisibility() == View.VISIBLE ? p.artist.getMeasuredHeight() : 0;
        int labelHeight = Math.max(p.total.getMeasuredHeight(), p.elapsed.getMeasuredHeight());
        if (titleHeight == 0 || track && rowHeight < labelHeight + 4 || !placedIdle && p.cover.getMeasuredHeight() == 0) return false;
        boolean large = style == SIDE_ART;
        boolean full = style == FULL_ART;
        // Equal top, bottom and outer insets give the cover 81% of the card height.
        // On narrow grids keep enough width for the controls before sizing the square.
        int side = Math.round(large ? Math.min(h*.095f,w*.05f) : w*.066f);
        int gap = Math.round(h * (large ? .07f : .079f));
        int art = large ? Math.min(h-2*side, w-2*side-gap-Math.round(h*.9f)) : Math.round(h*.285f);
        int outputWidth = Math.round(h*.235f);
        int headerHeight = Math.max(large || full ? 0 : art, titleHeight + artistHeight);
        boolean bottomTrack = large && track;
        int headerY = Math.max(Math.round(h * (!track ? .32f : bottomTrack ? .225f : .243f)),
                headerHeight/2 + Math.round(h*.045f));
        int rowTop, available;
        if (bottomTrack) {
            // Keep the entire native seek hit area below the three transport buttons.
            rowTop = h - Math.round(h*.06f) - rowHeight;
            available = rowTop - headerY - (Math.max(headerHeight,outputWidth)+1)/2;
        } else {
            rowTop = Math.max(headerY+headerHeight/2, Math.round(h*.51f - rowHeight*.425f));
            available = h - rowTop - rowHeight - Math.round(h*.035f);
        }
        int hit = Math.min(Math.round(h*.294f),available) & ~1;
        if (hit < h*.17f) return false;
        boolean rtl = p.content.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int artLeft = rtl ? w - side - art : side;
        boolean badge = full && p.overlay != null && p.overlay.getVisibility() == View.VISIBLE;
        int reserve = full && !badge ? 0 : art+gap;
        int start = side + (rtl ? outputWidth+gap/2 : reserve);
        int end = w - side - (rtl ? reserve : outputWidth+gap/2);
        int left = side + (large && !rtl ? reserve : 0);
        int right = w - side - (large && rtl ? reserve : 0);
        if (end-start < h*.42f || right-left < hit*3) return false;
        int artTop = (large ? h/2 : headerY)-art/2;
        if (large) {
            if (coverFrame==null) coverFrame=new MediaCoverFrame();
            boolean smooth = bg!=null && bg.getBackground()!=null
                    && "OplusQsMediaBackgroundDrawable".equals(bg.getBackground().getClass().getSimpleName());
            coverFrame.size(art,h,smooth);
        }
        fit(p.cover, full ? 0 : artLeft, full ? 0 : artTop, full ? w : art, full ? h : art);
        if (badge) fit(p.overlay, artLeft, artTop, art, art);
        else if (p.overlay != null) match(p.overlay,p.cover);
        fit(p.output, rtl ? side : w-side-outputWidth, headerY-outputWidth/2, outputWidth, outputWidth);
        int textTop = headerY - (titleHeight + artistHeight)/2;
        fit(heading, start, textTop, end - start, titleHeight);
        if (!placedIdle) fit(p.artist, start, textTop + titleHeight, end - start, artistHeight);
        if (track) {
            fit(p.timeline, left, rowTop, right-left, rowHeight);
            layoutTimeline();
        }
        int buttonHeight = bottomTrack ? Math.min(hit, Math.round(h*.25f) & ~1) : hit;
        int y = bottomTrack ? Math.min(rowTop - buttonHeight/2, Math.round(h*.55f))
                : Math.max(rowTop + rowHeight + hit/2, Math.round(h*.79f));
        int buttonTop = y-buttonHeight/2;
        int mid = (left+right)/2;
        int spread = large ? Math.min((right-left-hit)/2,Math.round((right-left)*.31f)) : Math.round((right-left)*.23f);
        spread = Math.max(hit,spread) * (rtl ? -1 : 1);
        fit(p.previous, mid-spread-hit/2, buttonTop, hit, buttonHeight);
        fit(p.play, mid-hit/2, buttonTop, hit, buttonHeight);
        fit(p.next, mid+spread-hit/2, buttonTop, hit, buttonHeight);
        if (p.loading != null) center(p.loading, mid, y);
        anchors.align(p, mid-Math.abs(spread)-hit/2, mid+Math.abs(spread)+hit/2, buttonTop, buttonHeight);
        return true;
    }

    // ColorOS animates these invisible siblings instead of the output button and seek bar.
    record LaunchAnchors(View route, View seek, View track, View volume, View favorite, View lyric, View blur) {
        LaunchAnchors(ViewGroup content) {
            this(child(content,"oplus_media_output_placeholder"),
                    child(content,"oplus_media_container_seekbar_placeholder"),
                    child(content,"oplus_media_container_couiseekbar_placeholder"),
                    child(content,"oplus_media_volume_seekbar_placeholder"),
                    child(content,"oplus_media_favorite_placeholder"),
                    child(content,"oplus_media_lyric_placeholder"),
                    child(content,"oplus_media_blur_overlay_placeholder"));
        }

        void align(Parts p, int actionLeft, int actionRight, int top, int height) {
            match(route, p.output);
            int left = p.timeline.getLeft() + p.seek.getLeft();
            int y = p.timeline.getTop() + p.seek.getTop();
            int width = p.seek.getWidth();
            if (seek != null) fit(seek, left, y, width, p.seek.getHeight());
            if (track != null) {
                int thickness = Math.max(1, track.getMeasuredHeight());
                fit(track, left, y+(p.seek.getHeight()-thickness)/2, width, thickness);
            }
            int w = p.content.getWidth();
            boolean rtl = p.content.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            if (volume != null) fit(volume, actionLeft, top, actionRight-actionLeft, height);
            if (favorite != null) fit(favorite, rtl ? actionRight : 0, top, rtl ? w-actionRight : actionLeft, height);
            if (lyric != null) fit(lyric, rtl ? 0 : actionRight, top, rtl ? actionLeft : w-actionRight, height);
            if (blur != null) {
                if (p.timeline.getVisibility() == View.VISIBLE) {
                    int start = Math.min(top, p.timeline.getTop());
                    fit(blur, left, start, width, Math.max(top+height, p.timeline.getBottom())-start);
                } else fit(blur, actionLeft, top, actionRight-actionLeft, height);
            }
        }
    }

    private static void match(View anchor, View view) {
        if (anchor!=null) fit(anchor,view.getLeft(),view.getTop(),view.getWidth(),view.getHeight());
    }

    private void layoutTimeline() {
        int w = p.timeline.getWidth(), h = p.timeline.getHeight();
        if (w == 0 || h == 0) return;
        int labels = Math.max(p.elapsed.getMeasuredHeight(), p.total.getMeasuredHeight());
        int hitHeight = Math.min(h, p.seek.getMeasuredHeight());
        int trackY = Math.max(hitHeight/2, h - labels - h/6);
        fit(p.seek, 0, trackY - hitHeight/2, w, hitHeight);
        int bottom = style == SIDE_ART ? h - Math.max(0,h-labels-trackY)/3 : h;
        boolean rtl = p.timeline.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        for (TextView label : new TextView[]{p.elapsed, p.total}) {
            int width = label.getMeasuredWidth(), height = label.getMeasuredHeight();
            int x = (label == p.elapsed) == rtl ? w - width : 0;
            fit(label, x, bottom - height, width, height);
        }
    }

    private static void center(View v, int x, int y) {
        int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
        fit(v, x - w/2, y - h/2, w, h);
    }

    private static void fit(View v, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0 || v.getVisibility() == View.GONE) return;
        if (v.getMeasuredWidth() != w || v.getMeasuredHeight() != h) {
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        }
        if (v.isLayoutRequested() || v.getLeft() != x || v.getTop() != y || v.getWidth() != w || v.getHeight() != h)
            v.layout(x, y, x + w, y + h);
    }

    private void syncStyle() {
        boolean active = placed && hasMediaRow();
        boolean side = active && style==SIDE_ART && coverFrame!=null;
        // The full-bleed style installs the card outline on this same ImageView.
        if (!side && coverFrame!=null) coverFrame.clear();
        if (active != styled) {
            styled = active;
            if (active) {
                coverAlpha = p.cover.getImageAlpha();
            } else {
                finishFade();
                moveSurface(null);
                if (hiddenCover) p.cover.setImageAlpha(coverAlpha);
                hiddenCover = false;
                backdrop.update(null,GRADIENT);
                artwork = null;
                missingSince = 0;
            }
        }
        boolean nativeNote = p.overlay != null && p.overlay.getVisibility() == View.VISIBLE;
        if (active) {
            updateArtwork();
            syncBackdrop(nativeNote);
        }
        boolean custom = surface != null;
        boolean ready = !closed && !placedIdle && p.content.hasWindowFocus()
                && p.content.getWindowVisibility() == View.VISIBLE;
        boolean reading = ready && active && p.content.isShown();
        if (!ready) stopText();
        else if (!reading || custom != customText) suspendText();
        syncText(custom);
        if (reading) {
            titleScroll.sync(true,false);
            if (p.artist.getVisibility() == View.VISIBLE) artistScroll.sync(true,false);
            else artistScroll.suspend();
        }
        int tint = custom ? 0xffffffff : (idle() ? idleTitle : p.title).getCurrentTextColor();
        symbols.sync(active, tint);
        boolean fallback = active && style != FULL_ART && !nativeNote && idleTitle != null
                && (p.cover.getVisibility() == View.INVISIBLE || placedIdle && p.cover.getDrawable() == null);
        if (side) {
            boolean visible = p.cover.getVisibility()==View.VISIBLE && p.cover.getDrawable()!=null
                    && (!placedIdle || nativeNote);
            coverFrame.bind(visible ? p.cover : null);
        }
        placeholder.sync(active && placedIdle, nativeNote, fallback, tint, side ? coverFrame.plate : null);
        if (side) coverFrame.light(nativeNote ? p.overlay : p.cover,placedIdle);
        if (!active) return;
        boolean hide = style == FULL_ART;
        if (hide != hiddenCover || (hide && p.cover.getImageAlpha()!=0)) {
            finishFade();
            p.cover.setImageAlpha(hide ? 0 : coverAlpha);
            hiddenCover = hide;
        }
    }

    private void syncBackdrop(boolean nativeNote) {
        // The idle tip can appear before the previous bitmap is cleared. Pausing a track
        // keeps its title and artwork, so it should not switch the material.
        boolean useArt = !systemBackground && !placedIdle;
        boolean visibleCover = p.cover.getVisibility() == View.VISIBLE;
        var image = useArt && visibleCover && !nativeNote ? MediaBackdrop.bitmap(artwork) : null;
        // Hidden layout passes can bind a new cover before the first visible frame.
        boolean animate = useArt && p.content.isAttachedToWindow() && !transitioning;
        if (animate && image == null && backdrop.hasCover()) {
            // ColorOS retries artwork after 200 ms. Keep the old cover only during that gap.
            long now = android.os.SystemClock.uptimeMillis();
            if (missingSince == 0) {
                missingSince = now;
                p.content.postInvalidateDelayed(330);
            }
            if (now - missingSince >= 320) backdrop.update(null, style);
        } else {
            missingSince = 0;
            backdrop.update(image, style, animate);
        }
        if (!backdrop.hasCover()) moveSurface(null);
        else moveSurface(style == FULL_ART && visibleCover ? p.cover : bg == null ? p.content : bg);
    }

    private void suspendText() {
        titleScroll.suspend();
        artistScroll.suspend();
    }

    private void stopText() {
        titleScroll.stop();
        artistScroll.stop();
    }

    private void syncText(boolean custom) {
        if (custom != customText) {
            for (int i=0;i<labels.length;i++) {
                if (custom) {
                    colors[i] = labels[i].getTextColors();
                    alpha[i] = labels[i].getAlpha();
                } else {
                    labels[i].setTextColor(colors[i]);
                    labels[i].setAlpha(alpha[i]);
                }
            }
            customText = custom;
        }
        if (!custom) return;
        for (int i=0;i<labels.length;i++) {
            int color = i == 0 || labels[i] == idleTitle ? 0xffffffff : i == 1 ? 0xd6ffffff : 0xc9ffffff;
            if (labels[i].getCurrentTextColor()!=color) labels[i].setTextColor(color);
            // The marquee draws in the parent while the original text node stays in place.
            if (i==0 && titleScroll.active() || i==1 && artistScroll.active()) continue;
            if (labels[i].getAlpha()!=1f) labels[i].setAlpha(1f);
        }
    }

    // The OEM background uses a weighted smooth corner. A round rect with the same radius leaves
    // visible crescents. Use the exact provider already used by the tile and restore it on exit.
    private ViewOutlineProvider nativeOutline() {
        if (bg == null || bg.getBackground() == null) return null;
        try {
            Drawable drawable = bg.getBackground();
            Object outline = drawable.getClass().getMethod("getPathProvider").invoke(drawable);
            if (outline instanceof ViewOutlineProvider provider) return provider;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Older backgrounds have no outline API.
        }
        return null;
    }

    private void moveSurface(View target) {
        if (target==surface) {
            ensureOutline();
            return;
        }
        if (surface==p.content) {
            if (p.content.getBackground()==backdrop) p.content.setBackground(background);
        } else if (surface!=null) {
            if (surface.getForeground()==backdrop) surface.setForeground(savedForeground);
            if (cardOutline!=null && surface.getOutlineProvider()==cardOutline) {
                surface.setOutlineProvider(savedOutline);
                surface.setClipToOutline(savedClip);
            }
        }
        surface=target;
        cardOutline = target==null || target==p.content ? null : nativeOutline();
        backdrop.useNativeOutline(cardOutline!=null);
        if (target==p.content) p.content.setBackground(backdrop);
        else if (target!=null) {
            savedOutline = target.getOutlineProvider();
            savedClip = target.getClipToOutline();
            ensureOutline();
            savedForeground=target.getForeground();
            target.setForeground(backdrop);
        }
    }

    // finishExpand resets the cover to a thumbnail outline without replacing the ImageView.
    // Keep that newest OEM outline for the next time the full-bleed style is turned off.
    private void ensureOutline() {
        if (surface == null || cardOutline == null || transitioning) return;
        ViewOutlineProvider current = surface.getOutlineProvider();
        if (current != cardOutline) {
            savedOutline = current;
            savedClip = surface.getClipToOutline();
            surface.setOutlineProvider(cardOutline);
        }
        if (!surface.getClipToOutline()) surface.setClipToOutline(true);
    }

    @Override public boolean onPreDraw() {
        try {
            if (!closed && !transitioning && p.content.isShown()) {
                if (relayout || placedIdle != idle()) {
                    placed = layoutCard(p.content.getWidth(), p.content.getHeight());
                }
                if (placed || styled) syncStyle();
            } else suspendText();
        } catch (RuntimeException | LinkageError error) {
            close();
            failure.accept(error);
        }
        return true;
    }

    private void updateArtwork() {
        Drawable next = p.cover.getDrawable();
        if (next == artwork || closed) return;
        boolean animate = style != FULL_ART && artwork != null && next != null && p.cover.isShown() && !p.cover.isPressed();
        artwork = next;
        finishFade();
        if (!animate || p.cover.getImageAlpha() != 255 || !ValueAnimator.areAnimatorsEnabled()) return;
        fade = ValueAnimator.ofInt(110, 255);
        fade.setDuration(200);
        fade.addUpdateListener(animation -> p.cover.setImageAlpha((int) animation.getAnimatedValue()));
        fade.start();
    }

    private void finishFade() {
        if (fade != null) {
            if (fade.isRunning()) fade.end();
            fade = null;
        }
    }

    @Override public void onViewAttachedToWindow(View v) {
        v.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(View v) {
        if (closed) stopText();
        else suspendText();
        if (coverFrame!=null) coverFrame.clear();
        placeholder.clear();
        if (v.getViewTreeObserver().isAlive()) v.getViewTreeObserver().removeOnPreDrawListener(this);
        if (seekGesture != null) seekGesture.close();
        finishFade();
        backdrop.update(null, GRADIENT);
        missingSince = 0;
        artwork = null;
    }

    void close() {
        if (closed) return;
        closed = true;
        p.content.removeOnLayoutChangeListener(this);
        p.content.removeOnAttachStateChangeListener(this);
        p.timeline.removeOnLayoutChangeListener(this);
        onViewDetachedFromWindow(p.content);
        placed = false;
        syncStyle();
        remaining.close();
        p.timeline.forceLayout();
        p.content.requestLayout();
    }

    /** Preserve ColorOS's duration text and media cache. Transform only its visible representation. */
    static final class RemainingTime implements TransformationMethod, TextWatcher {
        private final Parts p;
        private int seconds = -1;
        RemainingTime(Parts parts) {
            p = parts;
            if (p.total.getTransformationMethod() == null) {
                p.total.setTransformationMethod(this);
                if (p.elapsed.getTransformationMethod()==null) p.elapsed.setTransformationMethod(this);
                p.elapsed.addTextChangedListener(this);
            }
        }
        void close() {
            p.elapsed.removeTextChangedListener(this);
            if (p.elapsed.getTransformationMethod() == this) p.elapsed.setTransformationMethod(null);
            if (p.total.getTransformationMethod() == this) p.total.setTransformationMethod(null);
        }
        private int secondsLeft() {
            return Math.max(0, p.seek.getMax() - p.seek.getProgress()) / 1000;
        }
        @Override public CharSequence getTransformation(CharSequence source, View view) {
            if (view == p.elapsed) return compact(source);
            if (p.seek.getMax() <= 0 || source == null || source.length() == 0
                    || !Character.isDigit(source.charAt(0))) return source;
            seconds = secondsLeft();
            return "−" + compact(DateUtils.formatElapsedTime(seconds));
        }
        private static CharSequence compact(CharSequence value) {
            return value != null && value.length()==5 && value.charAt(0)=='0' && value.charAt(2)==':'
                    ? value.subSequence(1,5) : value;
        }
        @Override public void afterTextChanged(Editable text) {
            if (p.total.getTransformationMethod() == this && seconds != secondsLeft())
                p.total.setText(p.total.getText());
        }
        @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
        @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
        @Override public void onFocusChanged(View v,CharSequence text,boolean focused,int direction,Rect rect) {}
    }
}
