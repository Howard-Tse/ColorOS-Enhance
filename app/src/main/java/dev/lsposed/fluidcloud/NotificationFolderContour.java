package dev.lsposed.fluidcloud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/** A single shade material from the compact strip through the label and expanded details. */
final class NotificationFolderContour extends FrameLayout {
    private final Path path=new Path();
    private final float density;
    final NotificationFolderDetail detail;
    private int column, top, bottom, center, height;
    private float extent;
    private boolean floating;

    NotificationFolderContour(Context context) {
        super(context);
        density=getResources().getDisplayMetrics().density;
        setPivotX(0f);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        NotificationFolderSurface.background(this,true);
        detail=new NotificationFolderDetail(context,false);
        detail.setVisibility(INVISIBLE);
        addView(detail,new LayoutParams(1,1));
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) { return false; }

    @Override protected void dispatchDraw(Canvas canvas) {
        int save=canvas.save();
        try {
            canvas.clipPath(path);
            super.dispatchDraw(canvas);
        } finally { canvas.restoreToCount(save); }
    }

    // Keep the blur view at a stable size. Only its contour and the foreground change while dragging.
    void update(Rect rect,int offset,int focus,float reveal,boolean capsule) {
        float width=Math.max(0,detail.getLeft()+detail.surfaceWidth()-rect.width())*reveal;
        int h=detail.surfaceHeight();
        int y=offset+rect.top;
        if (floating==capsule && column==rect.width() && top==y && bottom==y+rect.height() && extent==width
                && (width==0 || center==focus && height==h)) return;
        floating=capsule;
        column=rect.width();
        top=y;
        bottom=y+rect.height();
        center=focus;
        height=h;
        extent=width;
        outline(path,density,column,top,bottom,center,height,width,capsule);
        invalidate();
    }

    static void outline(Path path,float density,float column,float top,float bottom,
                        float center,float height,float extent,boolean capsule) {
        path.rewind();
        float radius=Math.min(22*density,Math.min(column,bottom-top)*.5f);
        float left=capsule ? radius : -5*density;
        if (extent<=0) {
            if (capsule) {
                path.addRoundRect(0,top,column,bottom,radius,radius,Path.Direction.CW);
                return;
            }
            path.moveTo(left,top);
            path.lineTo(column-radius,top);
            path.quadTo(column,top,column,top+radius);
            path.lineTo(column,bottom-radius);
            path.quadTo(column,bottom,column-radius,bottom);
        } else {
            float a=center-height*.5f, b=center+height*.5f;
            // Round into the end cap as the focus approaches either end of the column.
            float blend=Math.min(1,extent/(22*density));
            float mid=(top+bottom)*.5f;
            float upper=Math.min(mid,top+radius*2);
            float lower=Math.max(mid,bottom-radius*2);
            if (a<upper) a=upper+(a-upper)*blend;
            if (b>lower) b=lower+(b-lower)*blend;
            if (b<a) b=a;
            top=Math.min(top,a);
            bottom=Math.max(bottom,b);
            float right=column+extent;
            float rt=Math.min(radius,(a-top)*.54f);
            float rb=Math.min(radius,(bottom-b)*.54f);
            float r=Math.min(Math.min(20*density,(b-a)*.49f),extent*.57f);
            float u=Math.min(Math.min(17*density,extent*.36f),a-top-rt);
            float v=Math.min(Math.min(17*density,extent*.36f),bottom-b-rb);
            path.moveTo(left,top);
            path.lineTo(column-rt,top);
            path.quadTo(column,top,column,top+rt);
            path.lineTo(column,a-u);
            path.quadTo(column,a,column+u,a);
            path.lineTo(right-r,a);
            path.quadTo(right,a,right,a+r);
            path.lineTo(right,b-r);
            path.quadTo(right,b,right-r,b);
            path.lineTo(column+v,b);
            path.quadTo(column,b,column,b+v);
            path.lineTo(column,bottom-rb);
            path.quadTo(column,bottom,column-rb,bottom);
        }
        path.lineTo(left,bottom);
        if (capsule) {
            path.arcTo(0,bottom-2*radius,2*radius,bottom,90,90,false);
            path.lineTo(0,top+radius);
            path.arcTo(0,top,2*radius,top+2*radius,180,90,false);
        }
        path.close();
    }
}
