package dev.lsposed.fluidcloud;

import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.LocalizedText;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.List;
import java.util.function.IntConsumer;

/** Keep each icon bound to its own page while it moves through the visible window. */
@android.annotation.SuppressLint("ViewConstructor")
final class NotificationFolderTrack extends FrameLayout {
    private final View marker;
    private final NotificationFolderSpring focus=new NotificationFolderSpring(28,.6);
    private final NotificationFolderSpring scroll=new NotificationFolderSpring(28,.6);
    private final IntConsumer select;
    private final boolean liquid;
    private int rows, row, peek, selected, first;
    private float target, shown;
    private boolean dirty;

    NotificationFolderTrack(Context context,boolean liquid,IntConsumer select) {
        super(context);
        this.liquid=liquid;
        this.select=select;
        setClipChildren(false);
        marker=new View(context);
        int tint=NativeNotificationCollectionEntry.primaryText(context)&0xffffff;
        var background=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x30000000|tint,0x1a000000|tint});
        if (liquid) background.setShape(GradientDrawable.OVAL);
        else background.setCornerRadius(14*getResources().getDisplayMetrics().density);
        background.setStroke(Math.max(1,Math.round(getResources().getDisplayMetrics().density/2)),0x36ffffff);
        marker.setBackground(background);
        int size=Math.round((liquid?33:37)*getResources().getDisplayMetrics().density);
        addView(marker,new LayoutParams(size,size));
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        // Keep a single target even when the icon under DOWN scrolls out of the viewport.
        return event.getActionMasked()==MotionEvent.ACTION_DOWN;
    }

    void bind(List<NotificationFolderIndex.Section> pages,NotificationFolderLayout layout) {
        row=layout.row();
        rows=layout.rows();
        peek=layout.peek();
        int size=pages.size()+1;
        while (getChildCount()>size+1) removeViewAt(getChildCount()-1);
        for (int i=0;i<size;i++) {
            NotificationFolderIcon icon;
            if (i+1>=getChildCount()) {
                icon=new NotificationFolderIcon(getContext());
                int page=i;
                icon.setFocusable(true);
                icon.setOnClickListener(v -> select.accept(page));
                addView(icon,new LayoutParams(layout.width(),row));
            } else icon=(NotificationFolderIcon)getChildAt(i+1);
            var section=i==0 ? null : pages.get(i-1);
            icon.bind(section==null ? null : section.folder());
            icon.setContentDescription(section==null ? NotificationFolderText.center(getContext()) :
                    LocalizedText.fromModule(getContext(), R.string.folder_track, "%1$s，%2$s",
                            section.folder().displayName(getContext()), NotificationFolderText.notifications(getContext(),section.members().size())));
        }
        dirty=true;
    }

    void aim(int start,int page,float point,boolean snap) {
        selected=page;
        first=start;
        if (!liquid) point=page;
        target=point;
        if (snap) { focus.reset(point); scroll.reset(start); }
        else { focus.aim(point); scroll.aim(start); }
        dirty=true;
        invalidate();
    }

    private static float clamp(float value) { return Math.max(0f,Math.min(1f,value)); }
    private static float smooth(float value) { float x=clamp(value); return x*x*(3-2*x); }
    float center() { return peek+(.5f+Math.max(0,Math.min(rows-1,focus.value()-scroll.value())))*row; }

    boolean advance(float dt, boolean animate, float label) {
        if (!dirty && !focus.moving() && !scroll.moving() && shown==label) return false;
        if (!animate) { focus.reset(target); scroll.reset(first); }
        dirty=false;
        shown=label;
        boolean moving=focus.step(dt) | scroll.step(dt);
        float point=focus.value(), start=scroll.value();
        int diameter=marker.getLayoutParams().width;
        marker.setTranslationX((getWidth()-diameter)*.5f+row*.08f*label);
        marker.setTranslationY(center()-diameter*.5f);
        for (int i=0;i<getChildCount()-1;i++) {
            View icon=getChildAt(i+1);
            float slot=i-start;
            float depth=Math.max(0,Math.max(-slot,slot-(rows-1)));
            if (depth>=1.4f) { icon.setVisibility(INVISIBLE); continue; }
            float edge=smooth(depth);
            float weight=smooth(1-Math.abs(i-point))*(1-edge);
            float scale=(liquid?.94f+.14f*weight:1f)-.265f*edge;
            float compress=depth*(row-peek)*.5f;
            icon.setVisibility(VISIBLE);
            icon.setSelected(i==selected);
            icon.setScaleX(scale);
            icon.setScaleY(scale);
            icon.setTranslationX(weight*row*.08f*label);
            icon.setTranslationY(peek+slot*row+(slot<0 ? compress : -compress));
            icon.setAlpha((.7f+.3f*weight)*(1-.38f*edge)*(1-smooth((depth-1f)/.4f)));
        }
        return moving;
    }
}
