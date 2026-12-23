package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;

import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;

/** Never replace shortcuts or change their model/grid coordinates. Only undo properties we still own. */
final class DockIcons {
    record Layout(int count,boolean adaptive) {}
    // One-based gaps in physical order. OplusHotseat supports up to two separators.
    record Dividers(int first,int second) {
        static final Dividers NONE=new Dividers(0,0);
    }
    private Dividers dividers=Dividers.NONE;
    Dividers dividers() {return dividers;}

    private final IdentityHashMap<View,Slot> slots=new IdentityHashMap<>();
    private final ArrayList<View> ordered=new ArrayList<>();
    private final ViewGroup row;
    private final DockDevice device;
    private final Class<?> divider;
    private final Method bounds, label, dot, iconVisible;
    private final Method getSize, getIcon, setIcon;
    private final Field textAlpha;
    private boolean clips, padding, active;

    DockIcons(ViewGroup row,Class<?> bubble) {
        this(row,bubble,DockDevice.PHONE,null);
    }

    DockIcons(ViewGroup row,Class<?> bubble,DockDevice device,Class<?> divider) {
        this.row=row;
        this.device=device;
        this.divider=divider;
        bounds=find(bubble,"getIconBounds",Rect.class);
        getSize=find(bubble,"getIconSize");
        getIcon=find(bubble,"getIcon");
        setIcon=find(bubble,"setIcon",Drawable.class);
        label=find(bubble,"setTextAlpha",float.class);
        dot=find(bubble,"hasDot");
        Method visible=find(bubble,"getIconVisible");
        if (visible==null) visible=find(bubble,"getMBackgroundIsVisible");
        iconVisible=visible!=null && visible.getReturnType()==boolean.class ? visible : null;
        Field text=null;
        try { if (bubble!=null) text=bubble.getField("mTextAlpha"); }
        catch (ReflectiveOperationException ignored) {}
        textAlpha=text;
    }

    static Method find(Class<?> type,String name,Class<?>... args) {
        try { return type==null?null:type.getMethod(name,args); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
    }

    private boolean isDivider(View child) {
        return divider!=null && divider.isInstance(child);
    }

    // A foldable can rebind the same row on both displays. The divider class
    // is in the APK on both, but the views themselves belong to the expanded row.
    Layout measure() {
        int count=row.getChildCount();
        boolean tablet=device.profile(row)==DockDevice.TABLET;
        if (!tablet && divider==null) return new Layout(count,false);
        int icons=0,hiddenDividers=0;
        boolean adaptive=tablet;
        for (int i=0;i<count;i++) {
            View child=row.getChildAt(i);
            if (isDivider(child)) {
                if (child.getVisibility()==View.GONE) hiddenDividers++;
                else adaptive=true;
            } else if (child.getVisibility()!=View.GONE) icons++;
        }
        return new Layout(adaptive?icons:count-hiddenDividers,adaptive);
    }

    // Never feed our own previous percentage back into the next layout.
    int systemSize() {
        if (bounds==null) return 0;
        for (int i=0;i<row.getChildCount();i++) {
            View child=row.getChildAt(i);
            if (child.getVisibility()==View.GONE || !bounds.getDeclaringClass().isInstance(child)) continue;
            try {
                if (getSize!=null && getSize.invoke(child) instanceof Integer px && px>0) {
                    Slot slot=slots.get(child);
                    return slot!=null && slot.writtenSize==px ? slot.originalSize : px;
                }
                Rect area=new Rect();
                bounds.invoke(child,area);
                if (!area.isEmpty() && area.width()==area.height()) return area.width();
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
        }
        return 0;
    }

    void restore() {
        for (Slot slot:slots.values()) slot.restore();
        slots.clear();
        ordered.clear();
        dividers=Dividers.NONE;
        if (active) {
            row.setClipChildren(clips);
            row.setClipToPadding(padding);
            active=false;
        }
    }

    void apply(DockGeometry g,DockConfig c,float dp) {
        apply(g,c,dp,measure());
    }

    void apply(DockGeometry g,DockConfig c,float dp,Layout layout) {
        if (!active) {
            active=true;
            clips=row.getClipChildren();
            padding=row.getClipToPadding();
            row.setClipChildren(false);
            row.setClipToPadding(false);
        }
        ordered.clear();
        for(int i=0;i<row.getChildCount();i++) {
            View child=row.getChildAt(i);
            if(child.getVisibility()!=View.GONE && child.getWidth()>0 && child.getHeight()>0) ordered.add(child);
        }
        ordered.sort(Comparator.comparingInt(View::getLeft));
        slots.entrySet().removeIf(e->{
            if (ordered.contains(e.getKey())) return false;
            e.getValue().restore();
            return true;
        });
        // Compact to physical app order so launch targets and the glass mask share the same indices.
        int index=0,firstDivider=0,secondDivider=0;
        float first=g.first()-row.getLeft(), cy=g.centerY()-row.getTop();
        for (int i=0;i<ordered.size();i++) {
            View v=ordered.get(i);
            Slot slot=slots.computeIfAbsent(v,Slot::new);
            if (isDivider(v)) {
                if (firstDivider==0) firstDivider=index;
                else secondDivider=index;
                slot.placeDivider(c,first+(index-.5f)*g.spacing(),cy,dp);
            } else {
                if (i!=index) ordered.set(index,v);
                slot.place(c,g.first()+index*g.spacing()-row.getLeft(),cy,g.icon(),dp,layout.adaptive());
                index++;
            }
        }
        while (ordered.size()>index) ordered.remove(ordered.size()-1);
        dividers=firstDivider==0?Dividers.NONE:new Dividers(firstDivider,secondDivider);
    }

    // The closing animation requests untransformed bounds in DragLayer space.
    // Use the same resting slot as place(), ignoring temporary workspace zoom.
    void returnTarget(View icon,ViewGroup dragLayer,DockGeometry g,RectF out) {
        if (!active || dragLayer==null || out.isEmpty() || icon.getParent()!=row ||
                icon.getVisibility()==View.GONE || bounds==null || !bounds.getDeclaringClass().isInstance(icon) ||
                !(row.getParent() instanceof View seat)) return;
        int index=ordered.indexOf(icon);
        if (index<0) return;
        float x=g.first()+index*g.spacing(), y=g.centerY(), half=g.icon()*.5f;
        for (View child=seat;child!=dragLayer;) {
            if (!(child.getParent() instanceof View parent)) return;
            x+=child.getLeft()-parent.getScrollX();
            y+=child.getTop()-parent.getScrollY();
            child=parent;
        }
        if (half>0 && Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(half))
            out.set(x-half,y-half,x+half,y+half);
    }

    // ColorOS may move the app icon into a separate animation surface. The
    // original BubbleTextView can remain VISIBLE with only its drawable hidden.
    boolean occupies(View v,int slot) {
        return slot>=0 && slot<ordered.size() && ordered.get(slot)==v && v.getParent()==row;
    }

    int departingSlot() {
        for (int i=0;i<ordered.size();i++) {
            View v=ordered.get(i);
            if (v.getVisibility()==View.INVISIBLE || v.getAlpha()<=0) return i;
            if (iconVisible!=null && iconVisible.getDeclaringClass().isInstance(v)) try {
                if (Boolean.FALSE.equals(iconVisible.invoke(v))) return i;
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
        }
        return -1;
    }

    // A child can be repositioned or reset after Hotseat.onLayout and the last
    // spring callback. Check actual properties, without requesting a traversal.
    boolean displaced() {
        boolean adaptive=device.profile(row)==DockDevice.TABLET || dividers!=Dividers.NONE;
        int visible=0;
        for (int i=0;i<row.getChildCount();i++) {
            View v=row.getChildAt(i);
            if (v.getVisibility()==View.GONE || v.getWidth()==0 || v.getHeight()==0) continue;
            visible++;
            if (v.getVisibility()!=View.VISIBLE) continue;
            Slot slot=slots.get(v);
            if (slot==null || slot.left!=v.getLeft() || slot.top!=v.getTop() ||
                    (adaptive && (slot.width!=v.getWidth() || slot.height!=v.getHeight())) ||
                    slot.lastX!=v.getTranslationX() || slot.lastY!=v.getTranslationY() ||
                    slot.lastSX!=v.getScaleX() || slot.lastSY!=v.getScaleY()) return true;
        }
        return adaptive && visible!=slots.size();
    }

    private final class Slot extends ViewOutlineProvider {
        final View v;
        final Rect icon=new Rect();
        final Method setSize;
        int originalSize,writtenSize;
        int left,top,width,height;
        float x,y,sx,sy,elevation,alpha;
        float lastX,lastY,lastSX,lastSY,lastElevation,lastAlpha=Float.NaN;
        float radius;
        ViewOutlineProvider outline;
        boolean clip;
        Slot(View v) {
            this.v=v;
            setSize=find(v.getClass(),"setIconSize",int.class);
            lastX=v.getTranslationX(); lastY=v.getTranslationY();
            lastSX=v.getScaleX(); lastSY=v.getScaleY();
            lastElevation=v.getElevation();
            x=lastX; y=lastY; sx=lastSX; sy=lastSY; elevation=lastElevation;
        }

        // OplusHotseat updates the glyph size and rebinds the existing drawable.
        // Do not write to global launcher settings or scale the label and badge.
        private boolean resize(int requested) {
            if (setSize==null || getSize==null || getIcon==null || setIcon==null ||
                    setSize.getReturnType()!=void.class || setIcon.getReturnType()!=void.class) return false;
            try {
                if (!(getSize.invoke(v) instanceof Integer px) || px<=0) return false;
                if (px!=writtenSize) {
                    originalSize=px;
                    writtenSize=0;
                }
                int target=requested>0 ? requested : originalSize;
                if (target==px) return true;
                if (!(getIcon.invoke(v) instanceof Drawable drawable)) return false;
                setSize.invoke(v,target);
                writtenSize=target;
                try {
                    setIcon.invoke(v,drawable);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    setSize.invoke(v,px);
                    writtenSize=px;
                    setIcon.invoke(v,drawable);
                    return false;
                }
                if (target==originalSize) writtenSize=0;
                return true;
            } catch (ReflectiveOperationException | RuntimeException ignored) {return false;}
        }

        // The launcher centers a thin, animated stroke in this container. Own only its position.
        void placeDivider(DockConfig c,float cx,float cy,float dp) {
            left=v.getLeft();
            top=v.getTop();
            width=v.getWidth();
            height=v.getHeight();
            if (v.getTranslationX()!=lastX) x=v.getTranslationX();
            if (v.getTranslationY()!=lastY) y=v.getTranslationY();
            lastSX=v.getScaleX();
            lastSY=v.getScaleY();
            boolean stock=c.get(ICON_LAYOUT)==1;
            lastX=stock?x:cx-left-v.getPivotX()-(width*.5f-v.getPivotX())*lastSX;
            lastY=stock?y+c.dp(ICON_Y)*dp:cy-top-v.getPivotY()-(height*.5f-v.getPivotY())*lastSY;
            v.setTranslationX(lastX);
            v.setTranslationY(lastY);
        }

        void place(DockConfig c,float cx,float cy,float size,float dp,boolean adaptive) {
            left=v.getLeft();
            top=v.getTop();
            width=v.getWidth();
            height=v.getHeight();
            if (v.getTranslationX()!=lastX) x=v.getTranslationX();
            if (v.getTranslationY()!=lastY) y=v.getTranslationY();
            if (v.getScaleX()!=lastSX) sx=v.getScaleX();
            if (v.getScaleY()!=lastSY) sy=v.getScaleY();
            if (v.getElevation()!=lastElevation) elevation=v.getElevation();
            boolean bubble=bounds!=null && bounds.getDeclaringClass().isInstance(v);
            boolean nativeSize=false;
            boolean canClip=false;
            icon.setEmpty();
            try {
                if (bubble) {
                    bounds.invoke(v,icon);
                    if (!icon.isEmpty() && icon.width()==icon.height()) {
                        int desired=c.get(SIZE)==100 ? 0 : Math.round(size);
                        // Oversized drawables are clipped by the native text view.
                        if (desired==0 && writtenSize==0) {
                            originalSize=icon.width();
                            nativeSize=getSize!=null;
                        } else if (desired<=Math.min(v.getWidth(),v.getHeight()))
                            nativeSize=resize(desired);
                        else if (writtenSize!=0) resize(0);
                        if (desired>0 || originalSize!=icon.width()) bounds.invoke(v,icon);
                    }
                    if (textAlpha!=null && label!=null) {
                        float current=textAlpha.getFloat(v);
                        if (current!=lastAlpha) alpha=current;
                        lastAlpha=switch(c.get(LABEL)) {case 0->0;case 2->1;default->alpha;};
                        if(current!=lastAlpha) label.invoke(v,lastAlpha);
                    }
                    canClip=c.on(ICON_CLIP) && lastAlpha==0 && dot!=null && Boolean.FALSE.equals(dot.invoke(v));
                }
            } catch (ReflectiveOperationException ignored) { canClip=false; }
            if (icon.isEmpty()) {
                int side=Math.min(v.getWidth(),v.getHeight());
                int l=(v.getWidth()-side)/2, t=(v.getHeight()-side)/2;
                icon.set(l,t,l+side,t+side);
            }
            boolean stock=c.get(ICON_LAYOUT)==1;
            float scale=nativeSize?1:stock?c.ratio(SIZE):size/icon.width();
            // Fit a stale native drawable during rotation without overwriting Launcher’s size.
            if (adaptive && nativeSize && !stock && size<icon.width()) scale=size/icon.width();
            lastSX=stock?sx*scale:scale;
            lastSY=stock?sy*scale:scale;
            lastX=stock?x:cx-v.getLeft()-v.getPivotX()-(icon.exactCenterX()-v.getPivotX())*lastSX;
            float centerOffset=nativeSize ? (originalSize-icon.height())*.5f : 0;
            lastY=stock?y+c.dp(ICON_Y)*dp+centerOffset:cy-v.getTop()-v.getPivotY()-(icon.exactCenterY()-v.getPivotY())*lastSY;
            v.setScaleX(lastSX); v.setScaleY(lastSY);
            v.setTranslationX(lastX); v.setTranslationY(lastY);
            lastElevation=elevation+dp*10*c.ratio(ICON_SHADOW);
            v.setElevation(lastElevation);
            if (canClip) {
                radius=c.dp(ICON_RADIUS)*dp/scale;
                if (v.getOutlineProvider()!=this) {
                    outline=v.getOutlineProvider(); clip=v.getClipToOutline();
                    v.setOutlineProvider(this); v.setClipToOutline(true);
                }
                v.invalidateOutline();
            } else clearOutline();
        }

        @Override public void getOutline(View view, Outline out) {
            out.setRoundRect(icon,Math.min(radius,icon.width()/2f));
        }
        void clearOutline() {
            if (v.getOutlineProvider()==this) {v.setOutlineProvider(outline);v.setClipToOutline(clip);}
        }
        void restore() {
            if (writtenSize!=0) resize(0);
            if(v.getTranslationX()==lastX) v.setTranslationX(x);
            if(v.getTranslationY()==lastY) v.setTranslationY(y);
            if (isDivider(v)) return;
            if(v.getScaleX()==lastSX) v.setScaleX(sx);
            if(v.getScaleY()==lastSY) v.setScaleY(sy);
            if(v.getElevation()==lastElevation) v.setElevation(elevation);
            clearOutline();
            try {
                if (!Float.isNaN(lastAlpha) && textAlpha.getFloat(v)==lastAlpha) label.invoke(v,alpha);
            } catch (ReflectiveOperationException ignored) {}
        }
    }
}
