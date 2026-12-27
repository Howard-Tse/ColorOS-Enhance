package dev.howard.colorosenhance.controlcenter;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;
import java.util.ArrayList;
import java.util.List;
import java.util.IdentityHashMap;

/** Animate only the difference between the currently visible bounds and the new grid.
 * Re-targeting samples the in-flight pose before releasing the previous animation. */
final class FreeTileReflow {
    private record Pose(float x, float y, float width, float height,boolean compact) {
        static Pose read(View v) {
            float sx = v.getScaleX(), sy = v.getScaleY();
            return new Pose(v.getX() + v.getPivotX() * (1-sx), v.getY() + v.getPivotY() * (1-sy),
                    v.getWidth()*sx, v.getHeight()*sy,FreeTileRow.icon(v)!=null);
        }
    }

    private record Shift(View view, Object owner, float x, float y, float sx, float sy,
                         float dx, float dy, float dsx, float dsy) {
        void frame(float left) {
            if (view.getParent() != owner) return;
            view.setTranslationX(x + dx*left);
            view.setTranslationY(y + dy*left);
            if (dsx != 0) view.setScaleX(sx + dsx*left);
            if (dsy != 0) view.setScaleY(sy + dsy*left);
        }
    }

    private record Slot(View owner,int top,float x,float y) {}
    private final IdentityHashMap<View,Slot> slots=new IdentityHashMap<>();
    private final ArrayList<Shift> shifts = new ArrayList<>();
    private ValueAnimator animation;

    boolean running() { return animation!=null; }

    void remember(View key,View owner,View frame,View child) {
        slots.put(key,new Slot(owner,frame.getTop(),owner.getX()+frame.getLeft()+child.getTranslationX(),
                owner.getY()+frame.getTop()+child.getTranslationY()));
    }

    void stop() {
        slots.clear();
        stopAnimation();
    }

    private void stopAnimation() {
        if (animation == null) return;
        var old = animation;
        animation = null;
        old.removeAllUpdateListeners();
        old.removeAllListeners();
        old.cancel();
        for (var shift : shifts) shift.frame(0);
        shifts.clear();
    }

    void move(FreeTileGrid grid, List<FreeTileLayout.Tile> plan, int dragged) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            stop();
            grid.apply(plan);
            return;
        }
        var before = new Pose[grid.items.size()];
        for (int i=0; i<before.length; i++) {
            if (!grid.masked(i) && grid.surface(grid.hosts.owner(i))==null) before[i]=Pose.read(grid.items.get(i).view());
        }
        var cards=new IdentityHashMap<View,Pose>();
        for (var surface:grid.surfaces.values()) {
            if (surface.target.getWidth()>0) cards.put(surface.target,Pose.read(surface.target));
        }
        stopAnimation();
        grid.apply(plan);
        cards.forEach(this::shift);
        for (int i=0; i<before.length; i++) {
            if (i==dragged || grid.masked(i)) continue;
            View key=grid.items.get(i).view();
            if (before[i]!=null) shift(key,before[i]);
            else if (slots.containsKey(key)) {
                var slot=slots.get(key);
                var frame=grid.memberFrame(i);
                var row=FreeTileRow.get(frame);
                var target=grid.surface(grid.hosts.owner(i)).target;
                if (row==null || slot.owner==target && slot.top==frame.getTop()) continue;
                float dx=slot.x-target.getX()-frame.getLeft();
                float dy=slot.y-target.getY()-frame.getTop();
                // Only slide the content. The first row also carries the
                // common background, which must stay with the outer card.
                slide(row.start,dx,dy);
                slide(row.label,dx,dy);
            }
        }
        slots.clear();
        start();
    }

    private void slide(View child,float x,float y) {
        shifts.add(new Shift(child,child.getParent(),child.getTranslationX(),child.getTranslationY(),
                1,1,x,y,0,0));
    }

    private void shift(View v,Pose a) {
        if (v.getWidth()==0 || v.getHeight()==0 || v.getParent()==null || v.getAlpha()==0) return;
        var b = Pose.read(v);
        float dsx = (a.width-b.width)/v.getWidth(), dsy = (a.height-b.height)/v.getHeight();
        float dx = a.x-b.x + dsx*v.getPivotX(), dy = a.y-b.y + dsy*v.getPivotY();
        if (a.compact!=b.compact) {
            // On a full-card swap the displaced holder changes shape too.
            // Move its centre, preserving the new shape and handle aspect.
            dx=a.x-b.x+(a.width-b.width)*.5f;
            dy=a.y-b.y+(a.height-b.height)*.5f;
            dsx=dsy=0;
        }
        if (dx==0 && dy==0 && dsx==0 && dsy==0) return;
        shifts.add(new Shift(v,v.getParent(),v.getTranslationX(),v.getTranslationY(),v.getScaleX(),v.getScaleY(),
                dx,dy,dsx,dsy));
    }

    private void start() {
        if (shifts.isEmpty()) return;
        animation = ValueAnimator.ofFloat(1,0);
        animation.setDuration(290);
        animation.setInterpolator(new PathInterpolator(.2f,.78f,.24f,1.06f));
        animation.addUpdateListener(a -> {
            float left = (float)a.getAnimatedValue();
            for (var shift : shifts) shift.frame(left);
        });
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (a==animation) {
                    animation=null;
                    shifts.clear();
                }
            }
        });
        animation.start();
    }
}
