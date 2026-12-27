package dev.howard.colorosenhance.controlcenter;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;

/** One physical target for a custom grid item. Its content never uses pager coordinates. */
final class FreeTileSurface {
    final FrameLayout target;
    final Content content;
    private final ViewGroup panel;
    private final FrameLayout.LayoutParams layout;
    private int left,top,inset,editStart,shownTop,bank;
    private ViewGroup pager;
    private View reference;
    private float rowY,rowScale=1,rowAlpha=1;
    private boolean following,projected,sameRow;

    static class Content extends FrameLayout {
        ViewGroup panel;
        int rowTop;
        Content(android.content.Context context) {
            super(context);
            setClipChildren(false);
            setClipToPadding(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
    }

    FreeTileSurface(FrameLayout target,Content content,ViewGroup panel) {
        this.target=target;
        this.content=content;
        this.panel=panel;
        content.panel=panel;
        layout=new FrameLayout.LayoutParams(0,0,Gravity.TOP|Gravity.START);
        target.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        target.addView(content,new FrameLayout.LayoutParams(-1,-1));
    }

    void place(FreeTileGrid grid,Tile tile) {
        if (!(panel.getParent() instanceof FrameLayout root)) throw new IllegalStateException("Missing card parent");
        bank=grid.bank(tile.cell()/4);
        left=grid.x(tile)+(tile.width()*grid.cell-grid.innerSide)/2;
        inset=grid.innerTop;
        content.rowTop=grid.placed.top(tile.cell()/4);
        top=content.rowTop+inset;
        bindRow(grid,tile.cell()/4);
        int side=grid.innerSide;
        boolean resize=layout.width!=side || layout.height!=side;
        layout.width=layout.height=side;
        if (target.getParent()==null) {
            editStart=top;
            root.addView(target,root.indexOfChild(panel)+1,layout);
        }
        if (target.getParent()!=root) throw new IllegalStateException("Changed card parent");
        position(0);
        if (resize || target.isLayoutRequested()) {
            int spec=View.MeasureSpec.makeMeasureSpec(side,View.MeasureSpec.EXACTLY);
            target.measure(spec,spec);
            target.layout(target.getLeft(),target.getTop(),target.getLeft()+side,target.getTop()+side);
        }
    }

    // The shade scrolls its root while browsing and the panel while editing.
    // Offsets avoid changing a pending spring or forcing a layout of SystemUI.
    void position(float remaining) {
        shownTop=top+Math.round((editStart-top)*remaining);
        int x=panel.getLeft()+left-panel.getScrollX();
        int y=panel.getTop()+shownTop-panel.getScrollY();
        if (!(panel.getParent() instanceof View root)) return;
        layout.leftMargin=x-root.getPaddingLeft();
        layout.topMargin=y-root.getPaddingTop();
        if (x!=target.getLeft()) target.offsetLeftAndRight(x-target.getLeft());
        if (y!=target.getTop()) target.offsetTopAndBottom(y-target.getTop());
    }

    // A tile moved across the old section boundary keeps its original pager.
    // Choose a real neighbour in the displayed row, including after a rebind.
    private void bindRow(FreeTileGrid grid,int row) {
        for (var host:grid.hosts.items) {
            if (host.group() || host.tile.cell()/4!=row) continue;
            var item=grid.items.get(host.index(0));
            pager=item.owner();
            reference=item.view();
            sameRow=true;
            return;
        }
        // Two cards can fill a row. Only seed the first frame from the pager.
        // Once available, the interpolated row in FreeTileMotion takes over.
        int sample=grid.hosts.sample(row);
        if (sample<0) sample=row<grid.topRows?0:grid.topCount;
        var item=grid.items.get(sample);
        pager=item.owner();
        reference=item.view();
        sameRow=false;
    }

    void pull(FreeTileGrid grid,float y,boolean scaling,float scale,float alpha) {
        rowY=y;
        if (scaling) {
            projected=true;
            rowScale=scale;
            rowAlpha=alpha;
        }
        compose(grid);
    }

    // The pager can move before the first row callback and after the last.
    // At rest leave the launch, horizontal and overscroll springs alone.
    void followPager(FreeTileGrid grid) {
        if (!following && pager.getTranslationY()==0 && pager.getScaleY()==1) return;
        if ((sameRow || !projected) && reference.getParent()==pager) {
            rowY=reference.getTranslationY();
            rowScale=reference.getScaleX();
            rowAlpha=reference.getTransitionAlpha();
        }
        compose(grid);
    }

    private void compose(FreeTileGrid grid) {
        float scale=pager.getScaleY(),dy=pager.getTranslationY();
        following=scale!=1 || dy!=0;
        if (!following) projected=false;
        // The surface is a sibling of the panel. Apply the pager's transform
        // around its own pivot to the translated row origin, exactly once.
        float origin=top-inset-pager.getTop()-pager.getPivotY();
        float y=rowY+dy+(origin+rowY)*(scale-1);
        if (target.getTranslationY()!=y) target.setTranslationY(y);
        FreeTileMotion.scale(target,bank+2f*grid.cell-left,-inset,rowScale*scale,rowAlpha);
    }

    void changeMode() {
        editStart=shownTop;
        following=projected=false;
        rowY=0;
        rowScale=rowAlpha=1;
        target.setTranslationY(0);
        FreeTileMotion.scale(target,0,0,1,1);
    }

    void detach() {
        if (target.getParent() instanceof ViewGroup parent) parent.removeView(target);
    }
}
