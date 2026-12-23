package dev.howard.colorosenhance.controlcenter;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.MarginLayoutParams;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Presentation of an ordinary 2x2 holder. The ROM owns its content, state and material. */
final class FreeTileSquare implements View.OnAttachStateChangeListener {
    private static final WeakHashMap<View,WeakReference<FreeTileSquare>> active = new WeakHashMap<>();
    private final View frame, tile, label, background;
    private final int width, end;
    private final Corners corners;
    private Object original, installed;
    private int side;

    private FreeTileSquare(View frame, View tile, View label, View background, Corners corners) {
        this.frame = frame;
        this.tile = tile;
        this.label = label;
        this.background = background;
        this.corners = corners;
        var params = (MarginLayoutParams) label.getLayoutParams();
        width = params.width;
        end = params.getMarginEnd();
    }

    static boolean apply(View frame) {
        var ref = active.get(frame);
        var current = ref == null ? null : ref.get();
        if (current != null && current.tile.getParent() == frame) return current.update();
        if (current != null) current.close();
        if (!(frame instanceof ViewGroup group)) return false;
        for (int i=0; i<group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!(child instanceof ViewGroup tile) || child.getVisibility() != View.VISIBLE ||
                    !"OplusQSResizeableTileViewTwoXTwo".equals(child.getClass().getSimpleName())) continue;
            View label = find(tile,"label_container_two_x_two");
            View bg = find(tile,"qs_tile_bg");
            if (label == null || bg == null || label.getParent() != bg.getParent()
                    || !(label.getLayoutParams() instanceof MarginLayoutParams)) return false;
            return attach(frame,tile,label,bg,Corners.resolve(bg.getBackground()));
        }
        return false;
    }

    private static View find(ViewGroup parent, String name) {
        for (int i=0; i<parent.getChildCount(); i++) {
            var child = parent.getChildAt(i);
            if (child.getId() != View.NO_ID) {
                try {
                    if (name.equals(child.getResources().getResourceEntryName(child.getId()))) return child;
                } catch (Resources.NotFoundException ignored) { /* Generated view ID. */ }
            }
            if (child instanceof ViewGroup nested) {
                var found = find(nested,name);
                if (found != null) return found;
            }
        }
        return null;
    }

    static boolean attach(View frame, View tile, View label, View bg, Corners corners) {
        var style = new FreeTileSquare(frame,tile,label,bg,corners);
        active.put(frame,new WeakReference<>(style));
        tile.addOnAttachStateChangeListener(style);
        return style.update();
    }

    private boolean update() {
        // The title fills a wrap-content column whose only intrinsic width comes
        // from the optional subtitle. An inactive tile can therefore measure zero.
        var params = (MarginLayoutParams) label.getLayoutParams();
        int inset = params.getMarginStart();
        boolean changed = params.width != MATCH_PARENT || params.getMarginEnd() != inset;
        if (changed) {
            params.width = MATCH_PARENT;
            params.setMarginEnd(inset);
            label.setLayoutParams(params);
        }
        var size = tile.getLayoutParams();
        if (corners != null && size != null) {
            try { round(Math.min(size.width,size.height)); }
            catch (RuntimeException | LinkageError ignored) { /* Keep the native outline. */ }
        }
        return changed;
    }

    // Use the local drawable's provider, never the shared full-corner resource.
    private void round(int pixels) {
        Drawable drawable = background.getBackground();
        if (pixels <= 0 || drawable == null) return;
        Object path = call(corners.get,drawable);
        if (path == null || path == installed && pixels == side) return;
        Object next = call(corners.create,null,tile.getContext(),pixels*.20f);
        if (next == null) return;
        if (path != installed) original = path;
        call(corners.set,drawable,next);
        installed = next;
        side = pixels;
        drawable.invalidateSelf();
    }

    static void release(View frame) {
        var ref = active.remove(frame);
        var current = ref == null ? null : ref.get();
        if (current != null) current.close();
    }

    private void close() {
        active.remove(frame);
        tile.removeOnAttachStateChangeListener(this);
        if (label.getLayoutParams() instanceof MarginLayoutParams params && params.width == MATCH_PARENT) {
            params.width = width;
            params.setMarginEnd(end);
            label.setLayoutParams(params);
        }
        Drawable drawable = background.getBackground();
        if (installed == null || drawable == null) return;
        try {
            if (call(corners.get,drawable) == installed) {
                call(corners.set,drawable,original);
                drawable.invalidateSelf();
            }
        } catch (RuntimeException | LinkageError ignored) { /* A theme may have replaced the drawable. */ }
    }

    @Override public void onViewDetachedFromWindow(View view) { close(); }
    @Override public void onViewAttachedToWindow(View view) {}

    record Corners(Method get, Method set, Method create) {
        static Corners resolve(Drawable drawable) {
            if (drawable == null || !"TileTransitionDrawable".equals(drawable.getClass().getSimpleName())) return null;
            try {
                var type = drawable.getClass();
                var getter = method(type,"getPathProvider");
                var provider = getter.getReturnType();
                var setter = method(type,"setPathProvider",provider);
                var factory = Class.forName("com.oplus.systemui.qs.base.res.util.QSConstant",false,type.getClassLoader());
                var create = method(factory,"getSmoothRoundRectOutlineProvider",Context.class,float.class);
                if (!provider.isAssignableFrom(create.getReturnType()) || setter.getReturnType() != void.class) return null;
                return new Corners(getter,setter,create);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
                return null;
            }
        }
    }
}
