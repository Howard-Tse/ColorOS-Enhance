package dev.lsposed.fluidcloud;

import android.graphics.Insets;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import dev.howard.colorosenhance.notifications.NotificationFolders.Sidebar;

/** Host coordinates. Only the column can occupy the gutter. Labels are transient overlays. */
record NotificationFolderLayout(int left, int top, int width, int row, int rows, int peek,
                                int safeTop, int safeBottom, int safeRight, boolean pinned) {
    int height() { return (rows+(peek>0?1:0))*row; }
    int detailTop(int center, int height) {
        return clamp(center-height/2,safeTop,safeBottom-height);
    }
    private static int clamp(int x,int lo,int hi) { return Math.max(lo,Math.min(x,hi)); }

    static NotificationFolderLayout measure(int width,int height,Insets safe,int column,
                                            float scale,int total,Sidebar sidebar) {
        boolean landscape=width>height;
        var offset=landscape ? sidebar.landscape() : sidebar.portrait();
        int row=Math.round((sidebar.liquid()?44:46)*scale);
        int widthPx=sidebar.liquid()?row:Math.round(54*scale);
        int minTop=Math.max(safe.top,Math.round(8*scale));
        int floor=height-Math.max(safe.bottom,Math.round(8*scale));
        int room=floor-minTop;
        int right=width-safe.right;
        if (total<1 || row<1 || room<2*row || safe.left+row>width/2 || right-safe.left<row*4) return null;
        // A negative offset may reach the physical edge, but never consume the camera clearance.
        int minX=landscape && safe.left>0 ? safe.left+Math.round(12*scale) : safe.left;
        int start=landscape ? Math.max(Math.round(18*scale),minX) : minX;
        int maxX=Math.min(width/2-widthPx,right-widthPx-row*2);
        if (minX>maxX) return null;
        int x=clamp(start+Math.round(offset.x()*scale),minX,maxX);
        boolean pinned=landscape && x+widthPx<=column && column<=width/2;
        // Neighbours share one row inside the cap. Crossing it never grows the column.
        int slots=landscape ? room/row : Math.min(room/row,sidebar.portraitRows());
        int peek=total>slots ? row/2 : 0;
        int rows=total>slots ? slots-1 : total;
        if (rows<1) return null;
        int h=Math.min(total,slots)*row;
        int y=clamp((height-h)/2+Math.round(offset.y()*scale),minTop,floor-h);
        return new NotificationFolderLayout(x,y,widthPx,row,rows,peek,minTop,floor,right,pinned);
    }

    static Insets safeArea(View root) {
        WindowInsets window=root.getRootWindowInsets();
        if (window==null) return Insets.NONE;
        var safe=window.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout()|WindowInsets.Type.systemBars());
        var cutout=window.getDisplayCutout();
        if (cutout==null || root.getWidth()<=root.getHeight()) return safe;
        int left=Math.max(cutout.getSafeInsetLeft(),cutout.getBoundingRectLeft().right);
        return left>safe.left ? Insets.of(left,safe.top,safe.right,safe.bottom) : safe;
    }

    // Ignore row swipe translations and shade-page transformations when measuring the resting gutter.
    static int columnLeft(ViewGroup list,View root) {
        int x=0;
        for (View v=list;v!=root;) {
            if (!(v.getParent() instanceof View parent)) return 0;
            x+=v.getLeft()-parent.getScrollX();
            v=parent;
        }
        int margin=Integer.MAX_VALUE;
        for (int i=0;i<list.getChildCount();i++) {
            View child=list.getChildAt(i);
            if (child.getVisibility()!=View.VISIBLE || child.getWidth()<=0) continue;
            if (child.getClass().getName().endsWith("ExpandableNotificationRow"))
                margin=Math.min(margin,child.getLeft());
        }
        return x+(margin==Integer.MAX_VALUE ? list.getPaddingLeft() : margin);
    }
}
