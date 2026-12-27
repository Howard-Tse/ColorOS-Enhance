package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.content.res.Resources;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.ViewAnimator;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.call;

/** The original holder remains in its recycler, including both click targets and listeners. */
final class FreeTileRow implements View.OnAttachStateChangeListener {
    private static final WeakHashMap<View,WeakReference<FreeTileRow>> active=new WeakHashMap<>();
    final ViewGroup frame,tile;
    final View start,label;
    private final View icon,background;
    private final int leftWidth,padding;
    private final int[] insets;
    private final float sx,sy,alpha;
    private final float tx,ty;
    private final boolean clipFrame,clipTile;
    private final ArrayList<Line> lines=new ArrayList<>();
    private final View name,description;
    private final WeakHashMap<View,Float> editControls=new WeakHashMap<>();
    private final Drawable material;
    private final FreeTileSquare.Corners corners;
    private Object original,path;
    private int side;
    int rowOffset;
    private int inset;
    private int slot;
    private boolean iconPress;
    private boolean lifted;
    private boolean pressing;
    private boolean closed;
    private float startAlpha,labelAlpha;
    private boolean backing;
    private String group;
    private int children=-1, descriptions=-1;

    private static final class Line {
        final TextView view;
        final int max;
        final TextUtils.TruncateAt ellipsis;
        final FreeTileMarquee title;
        float normal,compact;
        Line(TextView text,boolean primary) {
            view=text;
            max=text.getMaxLines();
            ellipsis=text.getEllipsize();
            title=primary?new FreeTileMarquee(text):null;
        }
        void sync(boolean reading) {
            if (view.getTextSize()!=compact) {
                normal=view.getTextSize();
                compact=normal*.9f;
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX,compact);
            }
            if (view.getMaxLines()!=1) view.setMaxLines(1);
            if (view.getEllipsize()!=TextUtils.TruncateAt.END) view.setEllipsize(TextUtils.TruncateAt.END);
            if (title!=null) title.sync(reading,true);
        }
        void restore() {
            if (title!=null) title.stop();
            if (view.getTextSize()==compact) view.setTextSize(TypedValue.COMPLEX_UNIT_PX,normal);
            view.setMaxLines(max<0?Integer.MAX_VALUE:max);
            view.setEllipsize(ellipsis);
        }
    }

    static boolean ordinary(View frame) {
        return find(frame,"OplusQSResizeableThreeStageView")==null;
    }

    static View find(View view,String name) {
        if (view.getClass().getSimpleName().equals(name)) return view;
        if (view.getId()!=View.NO_ID) try {
            if (name.equals(view.getResources().getResourceEntryName(view.getId()))) return view;
        } catch (Resources.NotFoundException ignored) {}
        if (view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            var child=find(group.getChildAt(i),name);
            if (child!=null) return child;
        }
        return null;
    }

    private FreeTileRow(ViewGroup frame,ViewGroup tile,View left,View icon,View label,View bg) {
        this.frame=frame; this.tile=tile; start=left; this.icon=icon; this.label=label; background=bg;
        padding=left.getPaddingStart();
        leftWidth=left.getLayoutParams().width;
        sx=icon.getScaleX(); sy=icon.getScaleY(); alpha=bg.getAlpha();
        tx=icon.getTranslationX();ty=icon.getTranslationY();
        insets=new int[]{label.getPaddingStart(),label.getPaddingTop(),label.getPaddingEnd(),label.getPaddingBottom()};
        clipFrame=frame.getClipChildren();clipTile=tile.getClipChildren();
        material=bg.getBackground();
        corners=FreeTileSquare.Corners.resolve(material);
        name=find(label,"tile_label");
        description=find(label,"tile_label_desc");
        collect(name,true);
        collect(description,false);
        tile.addOnAttachStateChangeListener(this);
        active.put(frame,new WeakReference<>(this));
    }

    private void collect(View v,boolean primary) {
        if (v instanceof TextView text) {
            for (var line:lines) if (line.view==text) return;
            lines.add(new Line(text,primary));
        }
        else if (v instanceof ViewGroup g) for(int i=0;i<g.getChildCount();i++) collect(g.getChildAt(i),primary);
    }

    static FreeTileRow get(View frame) {
        var ref=active.get(frame);
        return ref==null?null:ref.get();
    }

    static View surface(View frame) {
        FreeTileRow row=get(frame);
        return row!=null && row.backing ? row.background:null;
    }

    static View icon(View frame) {
        var row=get(frame);
        return row==null?null:row.icon;
    }

    boolean bound() { return !closed && !lifted && tile.getParent()==frame; }

    // The native left_view includes padding around the glyph. Use that entire
    // hit target so a tap on its edge still behaves like a switch press.
    boolean pressLabel(float x,float y,int[] location) {
        iconPress=contains(start,x,y,location);
        return !iconPress && contains(label,x,y,location);
    }

    private static boolean contains(View view,float x,float y,int[] location) {
        if (!view.isShown()) return false;
        view.getLocationOnScreen(location);
        return x>=location[0] && x<location[0]+view.getWidth()
                && y>=location[1] && y<location[1]+view.getHeight();
    }

    boolean matches(String id,int row,boolean leader,int top) {
        return row==slot && backing==leader && id.equals(group) && inset==top;
    }

    // A slot is indented inside its logical grid item. Removing both offsets
    // also puts a partially filled card on the same spring as its neighbours.
    static int outerInset(View frame) {
        var row=get(frame);
        return row!=null && row.bound()?row.inset+row.rowOffset:0;
    }

    boolean placed(int x,int y,int cell,int size) {
        int w=Math.round(size*.95f),h=Math.round(size*.30f);
        return bound() && side==size && tile.getVisibility()!=View.GONE
                && material==background.getBackground() && !frame.getClipChildren() && !tile.getClipChildren()
                && frame.getLeft()==x+(2*cell-w)/2 && frame.getTop()==y+rowOffset
                && frame.getWidth()==w && frame.getHeight()==h && tile.getWidth()==w && tile.getHeight()==h
                && (!backing || background.getWidth()==side && background.getHeight()==side
                && background.getTop()==-rowOffset && background.getLeft()==(w-side)/2);
    }

    // The ROM moves only one tile into its temporary animation layer. Include
    // the two native content subtrees in that layer without their backgrounds,
    // edit affordances, or the parent tile's own overlay.
    void drawContent(Canvas canvas,int origin) {
        if (!bound() || tile.getVisibility()!=View.VISIBLE) return;
        int dy=rowOffset-origin;
        drawChild(canvas,start,dy);
        if (lines.isEmpty()) drawChild(canvas,label,dy);
        else for (int i=0;i<lines.size();i++) drawText(canvas,lines.get(i).view,dy);
    }

    // The label container and its switchers can be suppressed during the
    // native dialog transition. Record glyphs directly from the current
    // TextView layout, keeping the ROM's spans, ellipsis, baseline and colors.
    private void drawText(Canvas canvas,TextView text,int dy) {
        var layout=text.getLayout();
        if (layout==null || layout.getLineCount()==0 || text.length()==0) return;
        int x=text.getCompoundPaddingLeft()-text.getScrollX();
        int y=dy+text.getBaseline()-layout.getLineBaseline(0)-text.getScrollY();
        for (View v=text;v!=tile;) {
            if (!(v.getParent() instanceof View p) || v.getVisibility()==View.GONE) return;
            if (p instanceof ViewAnimator switcher && switcher.getCurrentView()!=v) return;
            x+=v.getLeft()-p.getScrollX();
            y+=v.getTop()-p.getScrollY();
            v=p;
        }
        int save=canvas.save();
        var paint=layout.getPaint();
        int color=paint.getColor();
        try {
            canvas.translate(x,y);
            paint.setColor(text.getCurrentTextColor());
            layout.draw(canvas);
        } finally {
            paint.setColor(color);
            canvas.restoreToCount(save);
        }
    }

    private void drawChild(Canvas canvas,View child,int dy) {
        if (child.getVisibility()!=View.VISIBLE || child.getAlpha()<=0) return;
        int save=canvas.save();
        try {
            canvas.translate(0,dy);
            for (View v=child;v!=tile;) {
                if (!(v.getParent() instanceof View p)) return;
                canvas.translate(v.getLeft()-p.getScrollX(),v.getTop()-p.getScrollY());
                v=p;
            }
            if (!child.getMatrix().isIdentity()) canvas.concat(child.getMatrix());
            child.draw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    // Copy the native spring from the touched tile. Using a different local
    // pivot in each row puts all three origins at the centre of the material.
    void followPress(float x,float y) {
        if (!bound() || x==1 && y==1) {
            resetPress();
            return;
        }
        pressing=true;
        float px=tile.getWidth()*.5f,py=side*.5f-rowOffset;
        if (tile.getPivotX()!=px) tile.setPivotX(px);
        if (tile.getPivotY()!=py) tile.setPivotY(py);
        if (tile.getScaleX()!=x) tile.setScaleX(x);
        if (tile.getScaleY()!=y) tile.setScaleY(y);
    }

    private void resetPress() {
        if (!pressing) return;
        pressing=false;
        tile.setScaleX(1);
        tile.setScaleY(1);
        tile.resetPivot();
    }

    void alignContent(int top) {
        if (closed || backing || tile.getParent()!=frame) return;
        int delta=top-tile.getTop();
        if (delta!=0) tile.offsetTopAndBottom(delta);
    }

    static boolean lift(View frame,boolean hidden) {
        var row=get(frame);
        if (row==null) return false;
        if (row.lifted==hidden) return true;
        if (hidden) {
            row.resetPress();
            row.startAlpha=row.start.getAlpha();
            row.labelAlpha=row.label.getAlpha();
        }
        row.lifted=hidden;
        row.start.setAlpha(hidden?0:row.startAlpha);
        row.label.setAlpha(hidden?0:row.labelAlpha);
        return true;
    }

    private static FreeTileRow sourceRow(Object source) {
        if (!(source instanceof View tile) || !(tile.getParent() instanceof View frame)) return null;
        var row=get(frame);
        return row!=null && row.tile==tile && row.side>0 && !row.lifted?row:null;
    }

    static android.graphics.Rect boundsForDetail(Object source) {
        var row=sourceRow(source);
        // A physical card already supplies its complete launch geometry.
        if (row==null || row.frame.getParent() instanceof FreeTileSurface.Content) return null;
        View tile=row.tile;
        int x=(row.side-tile.getWidth())/2;
        return new android.graphics.Rect(-x,-row.rowOffset,row.side-tile.getWidth()-x,
                row.side-tile.getHeight()-row.rowOffset);
    }

    static float edge(int row) {
        return row==0?0:row==3?1:(center(row-1)+center(row))*.5f;
    }

    // Clip in card coordinates, then offset into the native tile's draw space.
    // The two interior edges are straight and meet the actual separators.
    static void rowPath(Path out,int row,float x,float y,float side) {
        float top=row==0?RADIUS*side:0, bottom=row==2?RADIUS*side:0;
        out.rewind();
        out.addRoundRect(x,y+edge(row)*side,x+side,y+edge(row+1)*side,
                new float[]{top,top,top,top,bottom,bottom,bottom,bottom},Path.Direction.CW);
    }

    static boolean spotlight(Object source,Path out) {
        var row=sourceRow(source);
        if (row==null) return false;
        float x=(row.tile.getWidth()-row.side)/2f;
        if (row.iconPress) {
            out.rewind();
            out.addCircle(x+row.side*RADIUS,row.side*center(row.slot)-row.rowOffset,
                    row.side*ICON_SIZE*.5f,Path.Direction.CW);
        } else rowPath(out,row.slot,x,-row.rowOffset,row.side);
        return true;
    }

    static int offset(int side,int row) {
        return Math.round(side*center(row)-Math.round(side*.30f)*.5f);
    }

    static boolean apply(View view,int x,int y,int cell,int inset,int side,int row,boolean backing,String group) {
        if (!(view instanceof ViewGroup frame)) return false;
        FreeTileRow style=get(view);
        if (style!=null && (style.tile.getParent()!=frame || style.tile.getVisibility()==View.GONE ||
                !group.equals(style.group) ||
                style.material!=style.background.getBackground())) {style.close();style=null;}
        if (style==null) {
            if (!(find(frame,"OplusQSResizeableTileViewTwoXOne") instanceof ViewGroup tile)) return false;
            var label=find(tile,"label_container");
            var left=find(tile,"left_view");
            var icon=find(tile,"qs_tile_icon_view");
            var bg=find(tile,"qs_tile_bg");
            if (label==null || left==null || icon==null || bg==null || left.getLayoutParams()==null) return false;
            style=new FreeTileRow(frame,tile,left,icon,label,bg);
        }
        style.group=group;
        style.layout(x,y,cell,inset,side,row,backing);
        return true;
    }

    private void layout(int x,int y,int cell,int inset,int side,int row,boolean backing) {
        int w=Math.round(side*.95f),h=Math.round(side*.30f);
        int offset=offset(side,row);
        slot=row;
        rowOffset=offset;
        this.inset=inset;
        int ox=x+(2*cell-w)/2, oy=y+inset+offset;
        frame.setClipChildren(false);tile.setClipChildren(false);
        start.getLayoutParams().width=Math.round(side*.30f);
        if (start.getPaddingStart()!=side/20 || start.getPaddingEnd()!=0) start.setPaddingRelative(side/20,0,0,0);
        if (label.getPaddingStart()!=side/36 || label.getPaddingEnd()!=side/30)
            label.setPaddingRelative(side/36,0,side/30,0);
        for (var line:lines) if (line.compact==0) line.sync(false);
        exact(frame,w,h,ox,oy);
        exact(tile,w,h,0,0);
        // Insets are measured from the visible icon, not its larger native hit target.
        // The first and last icon centres share the outer corner's circle centre.
        if (icon.getWidth()>0 && icon.getHeight()>0) {
            float scale=side*ICON_SIZE/Math.max(icon.getWidth(),icon.getHeight());
            icon.setScaleX(scale);icon.setScaleY(scale);
            icon.setTranslationX(side*RADIUS-(side-w)/2f-start.getLeft()-icon.getLeft()-icon.getWidth()*.5f);
            icon.setTranslationY(side*center(row)-offset-start.getTop()-icon.getTop()-icon.getHeight()*.5f);
        }
        this.backing=backing;
        background.setAlpha(backing?alpha:0f);
        if (backing) {
            exact(background,side,side,(w-side)/2,-offset);
            if (corners!=null && (path==null || this.side!=side || call(corners.get(),material)!=path)) {
                if (path==null || call(corners.get(),material)!=path) original=call(corners.get(),material);
                path=call(corners.create(),null,tile.getContext(),side*RADIUS);
                call(corners.set(),material,path);
                material.invalidateSelf();
            }
        }
        this.side=side;
    }

    // The local area receiving the material must match the scaled icon, not
    // the unscaled hit box. Use the same card coordinates as layout and spotlight.
    GlassOptics.Circle glassDisk(GlassOptics.Circle prior) {
        if(!bound() || side<=0 || slot<0 || slot>2)return GlassOptics.Circle.EMPTY;
        float x=side*RADIUS,y=side*center(slot),r=glassRadius(side);
        return prior.x()==x && prior.y()==y && prior.r()==r?prior:new GlassOptics.Circle(x,y,r);
    }
    static float glassRadius(int side){return side*ICON_SIZE*.5f;}

    static final float RADIUS=.20f;
    private static final float ICON_SIZE=.218f;
    static float center(int row) { return RADIUS+row*(.5f-RADIUS); }

    private static void exact(View view,int width,int height,int x,int y) {
        if (!view.isLayoutRequested() && view.getWidth()==width && view.getHeight()==height) {
            if (view.getLeft()!=x) view.offsetLeftAndRight(x-view.getLeft());
            if (view.getTop()!=y) view.offsetTopAndBottom(y-view.getTop());
            return;
        }
        view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        view.layout(x,y,x+width,y+height);
    }

    void pause() {
        for (var line:lines) if (line.title!=null) line.title.pause();
    }

    void sync(boolean reading,boolean layout) {
        if (closed) return;
        if (!backing && background.getAlpha()!=0) background.setAlpha(0);
        if (!layout) {
            if (reading) for (int i=0;i<lines.size();i++) {
                var title=lines.get(i).title;
                if (title!=null) title.sync(true,false);
            }
            return;
        }
        if (name instanceof ViewGroup names && children!=names.getChildCount()) {
            children=names.getChildCount();
            collect(names,true);
        }
        if (description instanceof ViewGroup states && descriptions!=states.getChildCount()) {
            descriptions=states.getChildCount();
            collect(states,false);
        }
        for (int i=0;i<lines.size();i++) lines.get(i).sync(reading);
        for (int i=0;i<frame.getChildCount();i++) {
            View other=frame.getChildAt(i);
            if (other!=tile && other.getVisibility()==View.VISIBLE && other.getAlpha()!=0) {
                editControls.putIfAbsent(other,other.getAlpha());
                other.setAlpha(0);
            }
        }
    }

    static boolean release(View frame) {
        var style=get(frame);
        if (style==null) return false;
        style.close();
        return true;
    }

    private void close() {
        resetPress();
        closed=true;
        if (lifted) lift(frame,false);
        if (tile.getParent()==frame && tile.getTop()!=0) tile.offsetTopAndBottom(-tile.getTop());
        active.remove(frame);
        tile.removeOnAttachStateChangeListener(this);
        for (var line:lines) line.restore();
        editControls.forEach(View::setAlpha);
        frame.setClipChildren(clipFrame);tile.setClipChildren(clipTile);
        start.getLayoutParams().width=leftWidth;
        start.setPaddingRelative(padding,0,0,0);
        label.setPaddingRelative(insets[0],insets[1],insets[2],insets[3]);
        icon.setScaleX(sx);icon.setScaleY(sy);background.setAlpha(alpha);
        icon.setTranslationX(tx);icon.setTranslationY(ty);
        if (path!=null && material==background.getBackground()) try {
            if (call(corners.get(),material)==path) call(corners.set(),material,original);
        } catch (RuntimeException | LinkageError ignored) {}
        tile.requestLayout();
    }

    @Override public void onViewDetachedFromWindow(View view) { close(); }
    @Override public void onViewAttachedToWindow(View view) {}
}
