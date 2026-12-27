package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import java.util.IdentityHashMap;

/** A touch hint on holders whose original pager suppresses the corner grip. */
final class FreeTileHandles {
    private final IdentityHashMap<View,Grip> added = new IdentityHashMap<>();

    void clear() {
        added.forEach((v,d) -> v.getOverlay().remove(d));
        added.clear();
    }

    void sync(FreeTileGrid grid) {
        added.entrySet().removeIf(entry -> {
            for (var item : grid.items) if (item.view()==entry.getKey()) return false;
            entry.getKey().getOverlay().remove(entry.getValue());
            return true;
        });
        for (int i=0;i<grid.items.size();i++) {
            var v=grid.items.get(i).view();
            if (grid.masked(i) || grid.grouped(i) || grid.choices(i).size()<2 || nativeGrip(v)) {
                var old=added.remove(v);
                if (old!=null) v.getOverlay().remove(old);
                continue;
            }
            Grip grip=added.get(v);
            if (grip==null) {
                grip=new Grip();
                added.put(v,grip);
                v.getOverlay().add(grip);
            }
            grip.unit=grid.cell;
            grip.setBounds(0,0,v.getWidth(),v.getHeight());
        }
    }

    private static boolean nativeGrip(View v) {
        if (v.getVisibility()!=View.VISIBLE || v.getAlpha()<.1f) return false;
        if ("DragBarView".equals(v.getClass().getSimpleName()) && v.getWidth()>0) return true;
        if (v instanceof ViewGroup g) for (int i=0;i<g.getChildCount();i++)
            if (nativeGrip(g.getChildAt(i))) return true;
        return false;
    }

    private static final class Grip extends Drawable {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF arc=new RectF();
        int unit;
        Grip() {
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override public void draw(Canvas canvas) {
            float x=getBounds().right-unit*.092f, y=getBounds().bottom-unit*.092f;
            arc.set(x-unit*.68f,y-unit*.68f,x,y);
            pen.setStrokeWidth(unit*.082f);
            pen.setColor(0x46000000);
            canvas.drawArc(arc,9,72,false,pen);
            pen.setStrokeWidth(unit*.05f);
            pen.setColor(0xfaffffff);
            canvas.drawArc(arc,9,72,false,pen);
        }
        @Override public void setAlpha(int alpha) { pen.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { pen.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
