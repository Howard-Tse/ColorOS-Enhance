package dev.howard.colorosenhance.controlcenter;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.PixelFormat;
import android.graphics.RenderNode;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import java.util.ArrayList;

/** A group or a single icon can float over both native pagers. Only cell changes relayout neighbours. */
final class FreeTileLift extends Drawable {
    private record Part(View frame,ViewGroup owner,float alpha,int x,int y) {}
    private final ViewGroup host;
    private ViewGroup overlay;
    private final ArrayList<Part> parts=new ArrayList<>(3);
    private FreeTileGroups.Face empty;
    private RenderNode shadow;
    private Bitmap iconImage;
    private int iconBase;
    private final Paint iconPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private ValueAnimator landing;
    private String id;
    private View icon,memberFrame,slotFrame;
    private float frameAlpha;
    private float startX,startY,x,y,scale;
    private int side;

    FreeTileLift(ViewGroup host) { this.host=host; }

    boolean active() { return id!=null; }

    int memberIndex(FreeTileGrid grid) { return memberFrame==null?-1:grid.indexOf(id); }

    void beginMember(FreeTileGrid grid,String key,float px,float py) {
        clear();
        int i=grid.indexOf(key);
        if (i<0 || !grid.grouped(i)) return;
        View frame=grid.items.get(i).view();
        View picture=FreeTileRow.icon(grid.memberFrame(i));
        if (picture==null || picture.getWidth()<=0 || picture.getHeight()<=0) return;
        icon=picture;
        slotFrame=grid.memberFrame(i);
        memberFrame=frame;
        frameAlpha=frame.getAlpha();
        id=key;
        overlay=layer(grid);
        side=Math.max(1,Math.round(grid.cell*.72f));
        startX=px-side*.5f;
        startY=py-side*.5f;
        // A RenderNode references the live icon children. The native 2x1 to
        // 1x1 rebind clears them while the finger is still outside the card.
        // Rasterize only the icon once, before releasing its compact holder.
        iconImage=freezeIcon(picture,side);
        if (iconImage==null) record();
        else if (FreeTileRow.find(picture,"oplus_qs_tile_icon_bg")!=null)
            iconBase=missingBase(iconImage);
        concealMember();
        move(0,0);
        overlay.getOverlay().add(this);
    }

    // The hardware glass layer may be transparent in a software snapshot.
    // Supply contrast behind the frozen glyph only for the duration of the drag.
    static int missingBase(Bitmap image) {
        int size=image.getWidth();
        if (Color.alpha(image.getPixel(size/2,size/10))!=0) return Color.TRANSPARENT;
        int step=Math.max(1,size/32);
        for (int y=size/5;y<4*size/5;y+=step) for (int x=size/5;x<4*size/5;x+=step) {
            int pixel=image.getPixel(x,y);
            if (Color.alpha(pixel)<160) continue;
            int r=Color.red(pixel),g=Color.green(pixel),b=Color.blue(pixel);
            if (Math.min(r,Math.min(g,b))<135) return Color.WHITE;
        }
        return 0xf035353a;
    }

    static Bitmap freezeIcon(View icon,int side) {
        if (icon.getWidth()<=0 || icon.getHeight()<=0 || side<=0) return null;
        try {
            Picture image=new Picture();
            Canvas c=image.beginRecording(side,side);
            try { drawIcon(icon,c,side); }
            finally { image.endRecording(); }
            return Bitmap.createBitmap(image,side,side,Bitmap.Config.ARGB_8888);
        } catch (RuntimeException unsupported) {
            return null;
        }
    }

    private static void drawIcon(View icon,Canvas canvas,int side) {
        int save=canvas.save();
        float factor=(float)side/Math.max(1,Math.max(icon.getWidth(),icon.getHeight()));
        canvas.translate((side-factor*icon.getWidth())/2,(side-factor*icon.getHeight())/2);
        canvas.scale(factor,factor);
        icon.draw(canvas);
        canvas.restoreToCount(save);
    }

    // Retain the background when the dragged row happens to own the material.
    // A standalone preview also has resize/delete controls, so hide its frame.
    void concealMember(FreeTileGrid grid) {
        if (memberFrame==null) return;
        int index=memberIndex(grid);
        View next=index>=0?grid.memberFrame(index):memberFrame;
        if (next!=slotFrame) {
            FreeTileRow.lift(slotFrame,false);
            slotFrame=next;
        }
        concealMember();
    }

    void concealMember() {
        if (memberFrame==null) return;
        boolean grouped=FreeTileRow.lift(slotFrame,true);
        memberFrame.setAlpha(grouped?frameAlpha:0);
    }

    private static int left(FreeTileGrid grid,FreeTileLayout.Tile tile) {
        return grid.left+tile.cell()%4*grid.cell+(2*grid.cell-grid.innerSide)/2;
    }

    private static int top(FreeTileGrid grid,FreeTileLayout.Tile tile) {
        return grid.upperStart+tile.cell()/4*grid.lowerHeight+grid.innerTop;
    }

    // Independent cards are siblings of the panel. Draw above both stacks,
    // but keep the gesture and settling coordinates in panel space.
    private ViewGroup layer(FreeTileGrid grid) {
        return !grid.surfaces.isEmpty() && host.getParent() instanceof ViewGroup root?root:host;
    }

    void begin(FreeTileGrid grid,String group,FreeTileGroups.Face face) {
        clear();
        int at=grid.board.index(group);
        if (at<0 || face==null) return;
        var card=grid.hosts.items.get(at);
        var tile=card.tile;
        side=grid.innerSide;
        startX=left(grid,tile);
        startY=top(grid,tile);
        var surface=grid.surface(card);
        if (surface!=null) {
            var outer=surface.target;
            parts.add(new Part(outer,(ViewGroup)outer.getParent(),outer.getAlpha(),0,0));
        } else for (int row=0;row<card.size();row++) {
            int index=card.index(row);
            if (index<0) continue;
            var item=grid.items.get(index);
            View frame=item.view();
            var part=new Part(frame,item.owner(),frame.getAlpha(),(side-frame.getWidth())/2,
                    FreeTileRow.offset(side,row));
            parts.add(FreeTileRow.surface(frame)==null?parts.size():0,part);
        }
        if (parts.isEmpty()) empty=face;
        id=group;
        overlay=layer(grid);
        record();
        if (empty!=null) empty.setVisible(false,false);
        for (var part:parts) part.frame.setAlpha(0);
        move(0,0);
        overlay.getOverlay().add(this);
    }

    private void record() {
        // Record before hiding the sources. Drawing an existing holder keeps its
        // native icon, material and text, without reparenting it or copying pixels.
        if (host.isHardwareAccelerated()) {
            shadow=new RenderNode("QS group drag");
            shadow.setPosition(0,0,side,side);
            Canvas recording=shadow.beginRecording();
            try { drawParts(recording); }
            finally { shadow.endRecording(); }
        }
    }

    void move(float dx,float dy) {
        if (id==null || landing!=null) return;
        position(startX+dx,startY+dy,ValueAnimator.areAnimatorsEnabled()?1.035f:1);
    }

    private void position(float px,float py,float size) {
        x=px;y=py;scale=size;
        int left=Math.round(x),top=Math.round(y);
        if (overlay!=host) {
            left+=host.getLeft()-host.getScrollX();
            top+=host.getTop()-host.getScrollY();
        }
        int margin=Math.max(1,side/16);
        setBounds(left-margin,top-margin,left+side+margin,top+side+margin);
        invalidateSelf();
    }

    void settle(FreeTileGrid grid) {
        if (id==null) return;
        var tile=grid==null?null:grid.board.owner(id);
        if (tile==null || !ValueAnimator.areAnimatorsEnabled()) { clear();return; }
        float endX,endY,endScale;
        if (memberFrame==null) {
            endX=left(grid,tile);endY=top(grid,tile);endScale=1;
        } else if (grid.board.members().containsKey(id)) {
            int row=grid.board.members().get(id).slot()%3;
            endX=left(grid,tile)+grid.innerSide*FreeTileRow.RADIUS-side*.5f;
            endY=top(grid,tile)+grid.innerSide*FreeTileRow.center(row)-side*.5f;
            endScale=grid.innerSide*.218f/side;
        } else {
            endX=grid.left+(tile.cell()%4+.5f)*grid.cell-side*.5f;
            endY=grid.upperStart+(tile.cell()/4+.5f)*grid.lowerHeight-side*.5f;
            endScale=1;
        }
        float fromX=x,fromY=y,fromScale=scale;
        landing=ValueAnimator.ofFloat(0,1);
        landing.setDuration(175);
        landing.setInterpolator(new PathInterpolator(.2f,.72f,.24f,1));
        landing.addUpdateListener(a->{
            float t=(float)a.getAnimatedValue();
            position(fromX+(endX-fromX)*t,fromY+(endY-fromY)*t,fromScale+(endScale-fromScale)*t);
        });
        landing.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animator) { if (landing==animator) clear(); }
        });
        landing.start();
    }

    void clear() {
        if (landing!=null) {
            landing.removeAllUpdateListeners();
            landing.removeAllListeners();
            landing.cancel();
            landing=null;
        }
        if (overlay!=null) overlay.getOverlay().remove(this);
        overlay=null;
        if (shadow!=null) shadow.discardDisplayList();
        shadow=null;
        iconImage=null;
        iconBase=Color.TRANSPARENT;
        if (memberFrame!=null) {
            FreeTileRow.lift(slotFrame,false);
            slotFrame=null;
            if (memberFrame.getAlpha()==0) memberFrame.setAlpha(frameAlpha);
            memberFrame=null;
            icon=null;
        }
        for (var part:parts) if (part.frame.getAlpha()==0) part.frame.setAlpha(part.alpha);
        if (empty!=null) empty.setVisible(true,false);
        empty=null;
        parts.clear();
        id=null;
    }

    private void drawParts(Canvas canvas) {
        if (icon!=null) {
            if (iconImage!=null) {
                if (iconBase!=Color.TRANSPARENT) {
                    iconPaint.setColor(iconBase);
                    canvas.drawCircle(side*.5f,side*.5f,side*.5f,iconPaint);
                    iconPaint.setColor(Color.WHITE);
                }
                canvas.drawBitmap(iconImage,0,0,iconPaint);
            }
            else drawIcon(icon,canvas,side);
            return;
        }
        if (empty!=null) empty.drawAtOrigin(canvas);
        for (var part:parts) {
            int save=canvas.save();
            canvas.translate(part.x,part.y);
            part.frame.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    boolean bound(FreeTileGrid grid) {
        if (id==null) return true;
        if (memberFrame!=null) {
            int i=memberIndex(grid);
            return i>=0 && grid.items.get(i).view()==memberFrame && memberFrame.getParent()==grid.items.get(i).owner();
        }
        int at=grid.board.index(id);
        if (side!=grid.innerSide || at<0) return false;
        var group=grid.hosts.items.get(at);
        for (var part:parts) {
            if (part.frame.getParent()!=part.owner) return false;
            if (part.frame instanceof ViewGroup v && v.getChildAt(0) instanceof FreeTileSurface.Content) continue;
            boolean found=false;
            for (int slot=0;slot<group.size();slot++) {
                int i=group.index(slot);
                if (i>=0 && grid.items.get(i).view()==part.frame) { found=true;break; }
            }
            if (!found) return false;
        }
        return true;
    }

    @Override public void draw(Canvas canvas) {
        if (id==null) return;
        int save=canvas.save();
        if (overlay!=host) canvas.translate(host.getLeft()-host.getScrollX(),host.getTop()-host.getScrollY());
        canvas.translate(x,y);
        canvas.scale(scale,scale,side*.5f,side*.5f);
        if (shadow!=null && canvas.isHardwareAccelerated() && shadow.hasDisplayList()) canvas.drawRenderNode(shadow);
        else drawParts(canvas);
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
