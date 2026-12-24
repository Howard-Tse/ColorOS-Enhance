package dev.howard.colorosenhance.controlcenter;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/** Owns only the card views. Adapter children remain attached to their pagers. */
final class FreeTileCards {
    interface Factory {
        FrameLayout outer(Context context);
        Source source(FreeTileGrid grid,int index);
        ViewGroup obtain(Source source);
        void release(Source source,ViewGroup tile,Runnable detach);
    }

    record Source(Object holder,Object tile,Object span) {
        Source {
            Objects.requireNonNull(holder);
            Objects.requireNonNull(tile);
            Objects.requireNonNull(span);
        }
    }

    private final class Member {
        final View original;
        final ViewGroup pager;
        final Source source;
        final String id;
        final ViewGroup tile;
        final int visibility,accessibility;
        FrameLayout slot;
        FreeTileSurface card;

        Member(FreeTileGrid.Item item,String id,Source source) {
            this.id=id;
            original=item.view();
            pager=item.owner();
            this.source=source;
            visibility=original.getVisibility();
            accessibility=original.getImportantForAccessibility();
            tile=Objects.requireNonNull(factory.obtain(source));
            if (tile.getParent()!=null || tile==original) throw new IllegalStateException("Tile already owned");
        }

        boolean matches(FreeTileGrid.Item item,String key,Source next) {
            return id.equals(key) && item.owner()==pager && original.getParent()==pager
                    && source.holder==next.holder && source.tile==next.tile
                    && slot!=null && tile.getParent()==slot;
        }

        void hide() {
            if (original.getVisibility()==View.VISIBLE) original.setVisibility(View.INVISIBLE);
            if (original.getImportantForAccessibility()!=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
                original.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }

        void remove() {
            if (slot==null) return;
            FreeTileRow.release(slot);
            if (tile.getParent()==slot) slot.removeView(tile);
            slot=null;
        }

        void close() {
            // A recycled adapter child may already be bound to a different tile.
            // Restore only the values this lease owned, never its previous state.
            if (original.getVisibility()==View.INVISIBLE) original.setVisibility(visibility);
            if (original.getImportantForAccessibility()==View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
                original.setImportantForAccessibility(accessibility);
            factory.release(source,tile,this::remove);
        }
    }

    private final ViewGroup panel;
    private final Factory factory;
    private final Runnable invalidate;
    private final Map<String,FreeTileSurface> cards=new HashMap<>();
    private final IdentityHashMap<View,Member> members=new IdentityHashMap<>();
    private boolean editing,unavailable;
    private int panelX,panelY;
    private ViewGroup guide;
    private int startTop,endTop,visibleTop;
    private boolean changing,firstFrame;

    FreeTileCards(ViewGroup panel,Factory factory,Runnable invalidate) {
        this.panel=panel;
        this.factory=factory;
        this.invalidate=invalidate;
    }

    private FreeTileSurface create(String id) {
        var context=panel.getContext();
        var rows=new FreeTileRows(context,id,()->{
            if (cards.containsKey(id)) {
                unavailable=true;
                invalidate.run();
            }
        });
        return new FreeTileSurface(factory.outer(context),rows,panel);
    }

    private record Position(int index,FreeTileSurface card,FrameLayout frame,Source source) {}

    // Only run on a layout/identity change or an edit preview. Reconcile the
    // entire assignment before moving any rows, including full-card swaps.
    void bind(FreeTileGrid grid,boolean edit) {
        grid.surfaces=Map.of();
        if (unavailable || grid.hosts.groups.isEmpty() || !(panel.getParent() instanceof FrameLayout)) {
            clear();
            return;
        }
        try {
            var upper=grid.items.get(0).owner();
            if (guide!=upper || editing!=edit) {
                startTop=visibleTop;
                endTop=upper.getTop();
                changing=firstFrame=guide==upper && startTop!=endTop && android.animation.ValueAnimator.areAnimatorsEnabled();
                guide=upper;
            }
            if (!changing) visibleTop=upper.getTop();
            var next=new HashMap<String,FreeTileSurface>();
            var wanted=new IdentityHashMap<View,Position>();
            for (var group:grid.hosts.groups) {
                String key=group.tile.id();
                var card=cards.computeIfAbsent(key,this::create);
                next.put(key,card);
                var rows=(FreeTileRows)card.content;
                if (editing!=edit) card.changeMode();
                rows.editing(edit);
                for (int i=0;i<3;i++) {
                    int index=group.index(i);
                    if (index<0) continue;
                    var item=grid.items.get(index);
                    var source=Objects.requireNonNull(factory.source(grid,index));
                    if (item.view().getParent()!=item.owner()
                            || wanted.put(item.view(),new Position(index,card,rows.frame(i),source))!=null)
                        throw new IllegalStateException("Stale card assignment");
                }
            }
            members.values().removeIf(member->{
                var p=wanted.get(member.original);
                if (p==null || !member.matches(grid.items.get(p.index),grid.original.get(p.index).id(),p.source)) {
                    member.close();
                    return true;
                }
                if (member.slot!=p.frame) member.remove();
                return false;
            });
            wanted.forEach((original,p)->{
                var member=members.computeIfAbsent(original,v->new Member(grid.items.get(p.index),
                        grid.original.get(p.index).id(),p.source));
                if (member.slot==null) {
                    member.slot=p.frame;
                    member.card=p.card;
                    member.slot.addView(member.tile,new FrameLayout.LayoutParams(-1,-1));
                }
                member.hide();
            });
            cards.entrySet().removeIf(entry->{
                if (next.containsKey(entry.getKey())) return false;
                entry.getValue().detach();
                return true;
            });
            editing=edit;
            grid.surfaces=Map.copyOf(next);
            panelX=panel.getLeft()-panel.getScrollX();
            panelY=panel.getTop()-panel.getScrollY();
        } catch (RuntimeException | LinkageError unsupported) {
            unavailable=true;
            clear();
        }
    }

    void prepare(boolean layout) {
        if (cards.isEmpty()) return;
        int x=panel.getLeft()-panel.getScrollX(),y=panel.getTop()-panel.getScrollY();
        if (layout) for (var member:members.values()) member.hide();
        if (!changing && !layout && x==panelX && y==panelY) return;
        panelX=x;panelY=y;
        float remaining=0;
        if (changing) {
            // Native edit transitions animate layout bounds. The first layout
            // already exposes the destination before the ROM rewinds the pager.
            visibleTop=guide.getTop();
            if (firstFrame && visibleTop==endTop) {
                visibleTop=startTop;
                panel.postInvalidateOnAnimation();
            }
            firstFrame=false;
            remaining=Math.clamp((float)(visibleTop-endTop)/(startTop-endTop),0f,1f);
            changing=remaining>0;
        }
        for (var card:cards.values()) card.position(remaining);
    }

    void remember(FreeTileReflow reflow) {
        for (var member:members.values()) {
            var row=FreeTileRow.get(member.slot);
            if (row==null || !row.bound()) continue;
            var target=member.card.target;
            reflow.remember(member.original,target,member.slot,row.start);
        }
    }

    // The ROM can find an invisible pager tile before it finds the visible
    // content. Match by actual ancestry, not by global spec or a click timer.
    View origin(View view) {
        if (editing || view==null || members.isEmpty()) return view;
        for (View p=view;p!=null && p!=panel;p=p.getParent() instanceof View parent?parent:null) {
            Member member=members.get(p);
            if (member==null) for (var m:members.values()) if (m.tile==p) {member=m;break;}
            if (member==null) continue;
            var target=member.card.target;
            return member.original.getParent()==member.pager && member.tile.getParent()==member.slot
                    && target.isAttachedToWindow() && target.getWidth()>0 ? target : view;
        }
        return view;
    }

    void clear() {
        for (var member:members.values()) {
            try { member.close(); }
            catch (RuntimeException | LinkageError ignored) { /* Release the other members too. */ }
        }
        members.clear();
        for (var card:cards.values()) card.detach();
        cards.clear();
        guide=null;
        changing=firstFrame=false;
        editing=false;
    }
}
