package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import java.util.HashMap;

/** A populated card's decorations live on the material itself. The ROM owns
 * the transforms for expansion, overscroll, and the change to edit mode. */
final class FreeTileGroups {
    record Hit(String group,int slot,String id,boolean remove,boolean grip) {}
    private final ViewGroup host;
    private final View viewport;
    private final HashMap<String,Face> faces=new HashMap<>();
    private final int[] location=new int[2];
    private Face[] bound=new Face[0];
    private FreeTileRows lit;
    private boolean pending,paused;
    private boolean independent,tracking,down,lastReading;
    private int lastStart,lastHeight;

    FreeTileGroups(ViewGroup host,View viewport) {
        this.host=host;
        this.viewport=viewport;
    }

    void show(FreeTileGrid grid,boolean edit,int target) {
        if (edit) cancelLight();
        for (var face:faces.values()) face.used=false;
        for (var card:grid.hosts.groups) {
            var t=card.tile;
            var face=faces.computeIfAbsent(t.id(),key->new Face());
            int first=card.firstSlot;
            var container=grid.surface(card);
            View surface=null;
            face.leader=-1;
            int filled=0;
            for (int row=0;row<3;row++) {
                int index=card.index(row);
                if (index<0) { face.member(row,null); continue; }
                filled|=1<<row;
                if (container!=null) {
                    // A physical slot can rebind during a local layout, without
                    // another grid render. Only legacy pagers pin row styles.
                    face.member(row,null);
                    if (face.leader<0) face.leader=row;
                    continue;
                }
                View frame=grid.memberFrame(index);
                face.member(row,FreeTileRow.get(frame));
                if (surface==null) {
                    surface=FreeTileRow.surface(frame);
                    if (surface!=null) face.leader=row;
                }
            }
            int x=grid.left+t.cell()%4*grid.cell+(2*grid.cell-grid.innerSide)/2;
            int y=grid.upperStart+t.cell()/4*grid.lowerHeight+grid.innerTop;
            face.top=y;
            face.rowsView=container==null?null:(FreeTileRows)container.content;
            if (face.rowsView!=null) {
                surface=face.rowsView;
                if (edit) {
                    face.pressed=null;
                    face.scaling=false;
                    face.tintAlpha=0;
                    face.tintRow=-1;
                }
            }
            face.bind(surface==null?host:surface,surface==null?x:0,surface==null?y:0,
                    grid.innerSide,filled,edit,target>=first && target<first+3?target-first:-1);
        }
        faces.values().removeIf(face->{
            if (face.used) return false;
            if (lit!=null && lit==face.rowsView) cancelLight();
            face.detach();
            return true;
        });
        if (bound.length!=faces.size()) bound=new Face[faces.size()];
        faces.values().toArray(bound);
        independent=!grid.surfaces.isEmpty() && grid.surfaces.size()==bound.length;
        pending=true;
    }

    Face face(String id) { return faces.get(id); }

    void press(float x,float y) {
        cancelLight();
        down=true;
        for (var face:bound) {
            if (face.editing || face.offscreen) continue;
            for (int i=0;i<face.rows.length;i++) {
                var row=face.rowsView==null?face.rows[i]:FreeTileRow.get(face.rowsView.frame(i));
                if (row==null || !row.bound() || !row.tile.isShown()) continue;
                View tile=row.tile;
                tile.getLocationOnScreen(location);
                float dx=x-location[0],dy=y-location[1];
                if (dx>=0 && dy>=0 && dx<tile.getWidth() && dy<tile.getHeight()) {
                    face.pressed=tile;
                    face.labelPress=row.pressLabel(x,y,location);
                    if (face.rowsView!=null && face.labelPress) {
                        lit=face.rowsView;
                        lit.light(i);
                    }
                    tracking=true;
                    return;
                }
            }
        }
    }

    void releasePress() {
        down=false;
        if (lit!=null) lit.releaseLight();
    }

    void cancelLight() {
        if (lit!=null) lit.clearLight();
        lit=null;
    }

    void pause() {
        cancelLight();
        if (paused || bound.length==0) return;
        paused=true;
        down=false;
        for (var face:bound) {
            if (face.rowsView!=null) face.rowsView.reading(false);
            else for (var row:face.rows) if (row!=null) row.pause();
        }
    }

    void prepare(boolean reading,boolean layout,boolean align) {
        if (bound.length==0) return;
        layout|=pending || paused;
        paused=false;
        pending=false;
        // Grid coordinates are local to the panel. In browsing mode its direct
        // parent scrolls. Keep one row of overscan for the pull and rebound.
        int height=viewport.getHeight();
        int start=viewport.getScrollY();
        boolean cull=reading && height>0 && (viewport==host || host.getParent()==viewport);
        if (viewport!=host) start+=host.getScrollY()-host.getTop();
        // A clock or media tick must not walk the cards. Their content gets
        // its own layout and focus callbacks, independently of this observer.
        if (independent && !tracking && !layout && start==lastStart
                && height==lastHeight && reading==lastReading) return;
        lastStart=start;
        lastHeight=height;
        lastReading=reading;
        tracking=false;
        for (var face:bound) {
            if (face.leader<0) continue;
            int side=face.getBounds().height();
            boolean outside=cull && !face.scaling && face.detail.source==null
                    && (face.top+side+side/2<start || face.top-side/2>start+height);
            boolean changed=face.offscreen!=outside;
            face.offscreen=outside;
            if (outside && lit!=null && face.rowsView==lit) cancelLight();
            if (outside) face.pressed=null;
            if (outside && !changed && !layout) continue;
            if (face.rowsView!=null) {
                // Row content already shares the physical host. Its own layout
                // handles state changes without sampling other rows each frame.
                face.rowsView.reading(reading && !outside);
                if (!outside && (face.pressed!=null || face.scaling)) {
                    face.syncContent();
                    if (!down && !face.scaling) face.pressed=null;
                    tracking|=face.pressed!=null || face.scaling;
                }
                continue;
            }
            for (var row:face.rows) if (row!=null) row.sync(reading && !outside,layout || changed);
            if (outside) continue;
            if (align) face.align();
        }
    }

    void clear() {
        cancelLight();
        for (var face:faces.values()) face.detach();
        faces.clear();
        pending=paused=tracking=down=independent=false;
        bound=new Face[0];
    }

    static Hit hit(FreeTileGrid g,float x,float y) {
        for (var card:g.hosts.groups) {
            var t=card.tile;
            float u=(x-g.left)/g.cell-t.cell()%4;
            float v=(y-g.upperStart-g.innerTop-g.innerSide/2f+g.lowerHeight)/g.lowerHeight-t.cell()/4;
            if (u<0 || u>=2 || y<g.upperStart+t.cell()/4*g.lowerHeight || v>=2) continue;
            int row=Math.clamp(Math.round((v-1)*g.lowerHeight/(g.innerSide*.3f))+1,0,2);
            int slot=card.firstSlot+row;
            boolean all=u<.33f && v<.33f;
            String id=card.index(row)<0?null:g.original.get(card.index(row)).id();
            boolean grip=all || v<.22f && u>.57f && u<1.43f;
            return new Hit(t.id(),slot,id,all || !grip && id!=null && u>1.63f,grip);
        }
        return null;
    }

    static final class Face extends Drawable {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        private View anchor;
        private View pressed;
        private FreeTileRows rowsView;
        private final DetailContent detail=new DetailContent();
        private boolean scaling,labelPress;
        private final Path tint=new Path();
        private int tintRow=-1,tintAlpha;
        private final FreeTileRow[] rows=new FreeTileRow[3];
        private int leader=-1;
        private int top;
        private boolean offscreen;
        private int filled,highlight;
        private boolean used,editing;

        Face() { pen.setStrokeCap(Paint.Cap.ROUND); }

        // Both pagers share a parent. Stay in that space so the common shade
        // translation and stretch cannot be applied to the followers twice.
        private final Matrix local=new Matrix(),inverse=new Matrix();
        private final float[] values=new float[9];

        void member(int slot,FreeTileRow row) {
            if (rows[slot]==row) return;
            detail.attach(null);
            if (rows[slot]!=null) rows[slot].followPress(1,1);
            rows[slot]=row;
        }

        // Render only while the original dialog owns this tile. The source
        // supplies the transform and alpha, so there is no second timeline.
        private final class DetailContent extends Drawable implements View.OnAttachStateChangeListener {
            private FreeTileRow source;

            void attach(FreeTileRow next) {
                if (next==source) return;
                if (source!=null) {
                    source.tile.removeOnAttachStateChangeListener(this);
                    source.tile.getOverlay().remove(this);
                }
                source=next;
                if (next==null) return;
                int side=Face.this.getBounds().width();
                int x=(next.tile.getWidth()-side)/2;
                setBounds(x,-next.rowOffset,x+side,side-next.rowOffset);
                next.tile.addOnAttachStateChangeListener(this);
                next.tile.getOverlay().add(this);
            }

            @Override public void draw(Canvas canvas) {
                // The native transition can temporarily mark the source visible
                // to record its display list. Ownership is decided at pre-draw.
                if (source==null || !source.bound()) return;
                if (leader>=0 && source!=rows[leader]) {
                    int save=canvas.save();
                    canvas.translate(getBounds().left,getBounds().top);
                    drawAtOrigin(canvas);
                    canvas.restoreToCount(save);
                }
                for (var row:rows) if (row!=null && row!=source) row.drawContent(canvas,source.rowOffset);
            }

            @Override public void onViewDetachedFromWindow(View view) { attach(null); }
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        }

        private void syncContent() {
            FreeTileRow hidden=null;
            View driver=null;
            int index=-1;
            if (rowsView!=null) {
                if (!editing && pressed!=null && pressed.getParent() instanceof View frame
                        && frame.getParent()==rowsView) {
                    var current=FreeTileRow.get(frame);
                    if (current!=null && current.tile==pressed && current.bound()) driver=pressed;
                }
            } else {
                if (!editing) for (int i=0;i<rows.length;i++) {
                    var row=rows[i];
                    if (row==null || !row.bound()) continue;
                    if (row.tile==pressed) { driver=pressed; index=i; }
                    if (row.tile.getVisibility()==View.INVISIBLE) hidden=row;
                }
                detail.attach(hidden);
            }
            if (driver==null) pressed=null;
            if (driver==null && !scaling) return;
            float x=driver==null?1:driver.getScaleX(),y=driver==null?1:driver.getScaleY();
            if (!(x>.75f && x<1.2f && y>.75f && y<1.2f)) return;
            if (x==1 && y==1) {
                if (!scaling) return;
                pressed=null;
                scaling=false;
            } else scaling=true;
            int alpha=labelPress?Math.clamp(Math.round((1-x)*320),0,18):0;
            if (rowsView==null && (alpha!=tintAlpha || index!=tintRow)) {
                if (index>=0 && tintRow!=index) FreeTileRow.rowPath(tint,index,0,0,1);
                tintRow=index;
                tintAlpha=alpha;
                invalidateSelf();
            }
            if (rowsView!=null) rowsView.press(scaling?driver:null,x,y);
            else for (var row:rows) if (row!=null) row.followPress(x,y);
        }

        void align() {
            if (leader<0) return;
            syncContent();
            View source=rows[leader].frame;
            if (!(source.getParent() instanceof View owner)) return;
            int side=getBounds().height();
            int first=FreeTileRow.offset(side,leader);
            boolean identity=source.getMatrix().isIdentity();
            float alpha=source.getTransitionAlpha();
            for (int i=0;i<3;i++) {
                var row=rows[i];
                if (i==leader || row==null || !(row.frame.getParent() instanceof View parent)) continue;
                View peer=row.frame;
                if (alpha!=peer.getTransitionAlpha()) peer.setTransitionAlpha(alpha);
                // Scroll and ordinary redraws leave both local coordinate systems
                // parallel. Do not invert or concatenate matrices for these frames.
                if (identity && peer.getMatrix().isIdentity()
                        && (owner==parent || owner.getParent()==parent.getParent()
                        && owner.getMatrix().isIdentity() && parent.getMatrix().isIdentity())) {
                    int x=source.getLeft()-peer.getLeft(),y=source.getTop()-peer.getTop();
                    if (owner!=parent) {
                        x+=owner.getLeft()-parent.getLeft()+parent.getScrollX()-owner.getScrollX();
                        y+=owner.getTop()-parent.getTop()+parent.getScrollY()-owner.getScrollY();
                    }
                    if (x!=0) peer.setTranslationX(x);
                    row.alignContent(y+row.rowOffset-first);
                    continue;
                }
                local.set(source.getMatrix());
                local.preTranslate(0,FreeTileRow.offset(side,i)-first);
                if (owner==parent) {
                    local.postTranslate(source.getLeft()-peer.getLeft(),source.getTop()-peer.getTop());
                } else {
                    if (parent.getParent()!=owner.getParent() || !parent.getMatrix().invert(inverse)) continue;
                    local.postTranslate(source.getLeft()-owner.getScrollX(),source.getTop()-owner.getScrollY());
                    local.postConcat(owner.getMatrix());
                    local.postTranslate(owner.getLeft()-parent.getLeft(),owner.getTop()-parent.getTop());
                    local.postConcat(inverse);
                    local.postTranslate(parent.getScrollX()-peer.getLeft(),parent.getScrollY()-peer.getTop());
                }
                local.getValues(values);
                float sx=values[Matrix.MSCALE_X], sy=values[Matrix.MSCALE_Y];
                if (!(sx>0 && sy>0 && sx<4 && sy<4)) continue;
                if (Math.abs(sx-peer.getScaleX())>.0001f) peer.setScaleX(sx);
                if (Math.abs(sy-peer.getScaleY())>.0001f) peer.setScaleY(sy);
                // Read the actual pivot-adjusted translation after scaling.
                float x=values[Matrix.MTRANS_X], y=values[Matrix.MTRANS_Y];
                peer.getMatrix().getValues(values);
                float dx=x-values[Matrix.MTRANS_X], dy=y-values[Matrix.MTRANS_Y];
                if (Math.abs(dx)>.01f) peer.setTranslationX(peer.getTranslationX()+dx);
                // ColorOS reapplies each holder's spring between pre-draw and draw.
                // Leave it alone. Convert the remaining screen-space error into
                // an absolute offset of the content inside that holder.
                row.alignContent(Math.round(dy/sy));
            }
        }

        void detach() {
            if (rowsView!=null) rowsView.clearLight();
            detail.attach(null);
            if (rowsView!=null) rowsView.press(null,1,1);
            else if (scaling) for (var row:rows) if (row!=null) row.followPress(1,1);
            scaling=false;
            pressed=null;
            tintRow=-1;
            tintAlpha=0;
            if (anchor!=null) anchor.getOverlay().remove(this);
            anchor=null;
        }

        void bind(View view,int x,int y,int side,int rows,boolean edit,int target) {
            used=true;
            boolean moved=anchor!=view;
            if (moved) detach();
            var old=getBounds();
            if (edit || old.width()!=side) detail.attach(null);
            if (!moved && filled==rows && editing==edit && highlight==target
                    && old.left==x && old.top==y && old.width()==side) return;
            setBounds(x,y,x+side,y+side);
            filled=rows;
            editing=edit;
            highlight=target;
            if (moved) {
                anchor=view;
                anchor.getOverlay().add(this);
            }
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            if (!isVisible()) return;
            int save=canvas.save();
            canvas.translate(getBounds().left,getBounds().top);
            drawAtOrigin(canvas);
            canvas.restoreToCount(save);
        }

        void drawAtOrigin(Canvas c) {
            int save=c.save();
            c.scale(getBounds().width(),getBounds().height());
            if (!editing && tintAlpha>0) {
                pen.setColor((tintAlpha<<24)|0xffffff);
                c.drawPath(tint,pen);
            }
            if (filled==0) {
                pen.setColor(0x26ffffff);
                c.drawRoundRect(0,0,1,1,FreeTileRow.RADIUS,FreeTileRow.RADIUS,pen);
            }
            for (int row=0;row<3;row++) {
                float y=FreeTileRow.center(row);
                if (row>0) {
                    pen.setStrokeWidth(.0028f);
                    pen.setColor(0x28ffffff);
                    float line=FreeTileRow.edge(row);
                    c.drawLine(.08f,line,.92f,line,pen);
                }
                if (!editing) continue;
                if (row==highlight) {
                    pen.setColor(0x45ffffff);
                    c.drawRoundRect(.026f,y-.15f,.974f,y+.15f,.12f,.12f,pen);
                }
                if ((filled & (1<<row))==0) {
                    pen.setColor(0xbdffffff);
                    pen.setStrokeWidth(.013f);
                    c.drawLine(.459f,y,.541f,y,pen);
                    c.drawLine(.5f,y-.041f,.5f,y+.041f,pen);
                } else minus(c,.91f,y,.046f);
            }
            if (editing) {
                minus(c,.073f,.073f,.071f);
                pen.setStrokeWidth(.017f);
                pen.setColor(0xacffffff);
                c.drawLine(.427f,.024f,.573f,.024f,pen);
            }
            c.restoreToCount(save);
        }

        private void minus(Canvas c,float x,float y,float r) {
            pen.setColor(0xe6eeeeee);c.drawCircle(x,y,r,pen);
            pen.setColor(0xff626262);pen.setStrokeWidth(r*.18f);c.drawLine(x-r*.45f,y,x+r*.45f,y,pen);
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
