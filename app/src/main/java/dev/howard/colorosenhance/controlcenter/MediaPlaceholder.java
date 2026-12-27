package dev.howard.colorosenhance.controlcenter;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;

/** The idle icon can sit over light and dark regions of the same wallpaper.
 * The small badge keeps its rim. The side cover supplies its own shaded plate. */
final class MediaPlaceholder {
    private final WideMediaCard.Parts p;
    private Drawable plate;
    private GradientDrawable smallPlate;
    private View host;
    private float density;
    private ColorStateList original, applied;
    private Drawable fallback;
    private boolean checked, showing;
    private int fallbackTint;

    MediaPlaceholder(WideMediaCard.Parts parts) { p=parts; }

    void sync(boolean idle, boolean nativeNote, boolean useFallback, int tint, Drawable sidePlate) {
        if (useFallback && !checked) loadFallback();
        boolean show=useFallback && fallback!=null;
        // The native overlay is also the small badge in full-art mode. Follow
        // its transforms rather than drawing a frame around the entire cover.
        View next=idle ? (nativeNote ? p.overlay() : show ? p.content() : null) : null;
        if (next!=null && sidePlate==null && smallPlate==null) {
            smallPlate=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x3d4a4a4a,0x534a4a4a});
        }
        Drawable nextPlate=sidePlate!=null ? sidePlate : smallPlate;
        if (host!=next || host!=null && plate!=nextPlate) clear();
        int ink=0x78000000 | (tint & 0xffffff);
        if (next!=null) {
            plate=nextPlate;
            frame(next);
            if (nativeNote && next instanceof ImageView note) {
                var current=note.getImageTintList();
                if (current!=applied || applied==null || applied.getDefaultColor()!=ink) {
                    if (current!=applied) original=current;
                    applied=ColorStateList.valueOf(ink);
                    note.setImageTintList(applied);
                }
            }
        }
        if (show) {
            int color=idle ? ink : tint;
            if (color!=fallbackTint) {
                fallbackTint=color;
                fallback.setTint(color);
            }
            var cover=p.cover();
            fallback.setBounds(cover.getLeft(),cover.getTop(),cover.getRight(),cover.getBottom());
        }
        if (show==showing) return;
        showing=show;
        if (show) p.content().getOverlay().add(fallback);
        else p.content().getOverlay().remove(fallback);
    }

    private void frame(View view) {
        var bounds=view==p.content() ? p.cover() : view;
        int x=view==p.content() ? bounds.getLeft() : 0;
        int y=view==p.content() ? bounds.getTop() : 0;
        int side=Math.min(bounds.getWidth(),bounds.getHeight());
        float unit=view.getResources().getDisplayMetrics().density;
        if (plate==smallPlate && (density!=unit || smallPlate.getBounds().width()!=side)) {
            density=unit;
            smallPlate.setStroke(Math.max(1,Math.round(.55f*unit)),0x38ffffff);
            smallPlate.setCornerRadius(Math.min(14f*unit,side*.32f));
        }
        plate.setBounds(x,y,x+side,y+side);
        if (host==null) {
            host=view;
            // Keep the wash below the glyph, even over a nearly white surface.
            // A theme that supplies its own note background keeps ownership.
            if (host==p.content()) host.getOverlay().add(plate);
            else if (host.getBackground()==null) host.setBackground(plate);
        }
    }

    void clear() {
        if (host!=null) {
            if (host==p.content()) host.getOverlay().remove(plate);
            else if (host.getBackground()==plate) host.setBackground(null);
            if (applied!=null && host instanceof ImageView note && note.getImageTintList()==applied)
                note.setImageTintList(original);
            applied=original=null;
            host=null;
        }
        if (showing) {
            p.content().getOverlay().remove(fallback);
            showing=false;
        }
    }

    @SuppressLint({"DiscouragedApi", "UseCompatLoadingForDrawables"})
    private void loadFallback() {
        checked=true;
        var context=p.content().getContext();
        int id=context.getResources().getIdentifier("ic_oplus_media_panel_cover_icon_base",
                "drawable",context.getPackageName());
        if (id!=0) {
            try { fallback=context.getDrawable(id).mutate(); }
            catch (RuntimeException ignored) { /* Optional on older firmware. */ }
        }
    }
}
