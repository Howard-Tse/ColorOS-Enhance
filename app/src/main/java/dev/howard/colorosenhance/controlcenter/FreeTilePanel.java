package dev.howard.colorosenhance.controlcenter;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.graphics.Point;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import java.util.List;

import static dev.howard.colorosenhance.controlcenter.ControlCenterFreeEdit.POINT;
import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** A view-only arrangement of the two sibling pagers. Their adapters and holders never move. */
final class FreeTilePanel {
    private final ControlCenterFreeEdit edit;
    private final ControlCenterSession session;
    private final FreeMediaSize media;
    private final ViewGroup parent, top, bottom;
    private final View.OnLayoutChangeListener layout = (v,l,t,r,b,ol,ot,or,ob) -> layoutPending=true;
    private final ViewTreeObserver.OnPreDrawListener draw = this::beforeDraw;
    private final float[] point = new float[2];
    private final Matrix matrix = new Matrix();
    private final FreeTileMotion motion = new FreeTileMotion();
    private boolean active, dirty, clipping, parentClip, topClip, bottomClip, topPadding, bottomPadding;
    private boolean edgePosted;
    private boolean layoutPending, browsing;
    private boolean forwarding, applied, preview;
    private ViewGroup redirect, from;
    private FreeTileGrid grid;
    private boolean independent,appliedLandscape;
    private final FreeTileVisibility visibility=new FreeTileVisibility();
    private SharedPreferences storage;
    private int user = -1;
    private FreeTileDrag drag;
    private Object claimed;
    private int extraRows, gridEnd;
    private final FreeTileDraft draft = new FreeTileDraft();
    private final FreeTileChanges changes = new FreeTileChanges();
    private final FreeTileSlots slots;
    private final FreeTileGutter gutter;
    private FreeTileToolbar toolbar;
    private boolean checkedToolbar;
    private final FreeTileReflow reflow = new FreeTileReflow();
    private final FreeTileHandles handles = new FreeTileHandles();
    private final FreeTileGroups groups;
    private final FreeTileCards cards;
    private final FreeTileSliders sliders;
    private boolean sliderPicker;
    private final FreeTileLift lift;
    private int groupTarget=Integer.MIN_VALUE;
    private final FreeTileAddMenu menu;
    private FreeTileGrid projected;
    private FreeTileGroups.Hit pressed;
    private int pickerSlot=-1;
    private float pressX,pressY;
    private boolean moving;
    private int hover=-1;
    private final Runnable dwell=this::snap;
    private boolean sizing;
    private Resize resize;
    private final Runnable edgeFrame = this::scrollDrag;
    private View dragHost;
    private float dragX, dragY;
    private long edgeTime;

    FreeTilePanel(ControlCenterFreeEdit edit, ControlCenterSession session, ViewGroup parent,
                  ViewGroup top, ViewGroup bottom, FreeMediaSize media, FreeTileCards.Factory factory) {
        this.edit = edit;
        this.session = session;
        this.parent = parent;
        slots = new FreeTileSlots(parent);
        gutter = new FreeTileGutter(session.root, parent, this::acceptGutter);
        groups = new FreeTileGroups(parent,session.root);
        cards=factory==null?null:new FreeTileCards(parent,factory,this::refresh);
        sliders = new FreeTileSliders(edit.sliders);
        lift = new FreeTileLift(parent);
        menu = new FreeTileAddMenu(session.root);
        this.top = top;
        this.bottom = bottom;
        this.media = media;
    }

    void settingsChanged() {
        edit.sync.changed();
        if (!session.config.get().freeEdit() || !session.config.get().enabled()) { close(); return; }
        if (!active) {
            active = true;
            // Clock, media and notification layouts share the shade's observer.
            // Only a layout of a pager can reset its holder coordinates.
            top.addOnLayoutChangeListener(layout);
            bottom.addOnLayoutChangeListener(layout);
            session.root.getViewTreeObserver().addOnPreDrawListener(draw);
        }
        refresh();
    }

    void refresh() {
        if (active) {
            dirty = true;
            session.root.invalidate();
        }
    }

    void hidden() {
        if (!active) return;
        layoutPending=true;
        groups.pause();
    }

    View detailOrigin(View source) {
        return active && applied && browsing && cards!=null?cards.origin(source):source;
    }

    Object slideTargets(FreeTileSlide slide,Object original) {
        return active && applied && browsing && grid!=null
                ? slide.include(original,grid.surfaces.values()) : original;
    }

    void detach() {
        if (active && grid!=null && session.editing()) edit.rotation.leave(draft,user,grid.wide);
        close();
    }

    void close() {
        if (!active) return;
        active = false;
        sizing = false;
        changes.reset();
        draft.discard();
        top.removeOnLayoutChangeListener(layout);
        bottom.removeOnLayoutChangeListener(layout);
        var observer = session.root.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(draw);
        }
        redirect = from = null;
        clear();
    }

    private void clear() {
        sizing=false;
        if (toolbar!=null) toolbar.clear(session.wide());
        toolbar=null;
        checkedToolbar=false;
        redirect=from=null;
        visibility.clear();
        ControlCenterGlass.attach(null);
        browsing = false;
        cancelCards();
        menu.close();
        groups.clear();
        if (cards!=null) cards.clear();
        sliders.close();
        sliderPicker=false;
        pickerSlot=-1;
        preview = false;
        motion.reset();
        reflow.stop();
        handles.clear();
        slots.clear();
        gutter.clear();
        if (applied && !active && Boolean.TRUE.equals(get(session.api.editing, session.component))
                && !Boolean.TRUE.equals(get(session.api.adding, session.component))) setBorder(top.getBackground(),true);
        if (drag != null) finish();
        endResize();
        updateCapacity(0,0);
        try {
            if (applied && grid != null) grid.restore(edit);
        } finally {
            applied = false;
            grid = null;
            clip(false);
        }
    }

    // The ROM sets 255 on entering edit and 0 on exit. Replaying the captured entry
    // alpha after exit would paint a permanent outline over the non-editing panel.
    static void setBorder(Drawable current, boolean nativeEditing) {
        if (current == null || !"QSPersonalBorderDrawable".equals(current.getClass().getSimpleName())) return;
        int alpha = nativeEditing ? 255 : 0;
        if (current.getAlpha() != alpha) current.setAlpha(alpha);
    }

    boolean scrollPanel(ViewGroup panel) {
        return active && edit.picker != null && parent == panel && parent.getParent() == session.root
                && session.config.get().freeTiles(session.wide());
    }

    boolean banksReady() {
        return active && parent==top.getParent() && parent==bottom.getParent() && parent.getParent()==session.root
                && top.getWidth()>0 && bottom.getWidth()>0 && top.getLeft()<bottom.getLeft()
                && top.getLayoutDirection()==View.LAYOUT_DIRECTION_LTR
                && bottom.getLayoutDirection()==View.LAYOUT_DIRECTION_LTR;
    }

    boolean previewing() {
        return preview && active && session.config.get().freeTiles(session.wide());
    }

    boolean beginPreview() {
        if (!applied || grid == null || !changes.ready() || drag != null || resize != null
                || !session.verticalEditor() || !session.flattened() || !accepting()) return false;
        preview = true;
        return true;
    }

    void pickerOpened() {
        try {
            if (!session.adding()) preview = false;
            if (preview) {
                reflow.stop();
                slots.clear();
                handles.clear();
                showPreview();
            }
            refresh();
        } catch (RuntimeException | LinkageError error) { fail(error); }
    }

    private void showPreview() {
        // Restore the two containers before the transition captures its end
        // state. Never override individual tile fades or the sheet animation.
        showPager(top);
        showPager(bottom);
        session.hidePages();
        setBorder(top.getBackground(),false);
        clip(true);
    }

    static void showPager(View view) {
        if (view.getVisibility() != View.VISIBLE) view.setVisibility(View.VISIBLE);
        if (view.getAlpha() != 1f) view.setAlpha(1f);
        if (view.getTransitionAlpha() != 1f) view.setTransitionAlpha(1f);
    }

    boolean canOpenEditor() {
        return toolbar!=null && toolbar.visible() && canShowEditor();
    }

    private boolean canShowEditor() {
        return active && applied && grid!=null && grid.wide && session.readyToEdit()
                && user==(int)call(edit.user,null) && toolbar.unlocked() && edit.toolbar.available();
    }

    private void updateToolbar(boolean editing,boolean adding) {
        if (edit.toolbar==null || !applied || grid==null || !grid.wide) return;
        if (!checkedToolbar) {
            checkedToolbar=true;
            toolbar=FreeTileToolbar.find(session.root);
        }
        if (toolbar==null) return;
        if (!editing && !adding && toolbar.needsEntry() && canShowEditor()) toolbar.reveal();
        toolbar.arrange(grid.left,grid.right+4*grid.cell,editing,adding);
    }

    private boolean beforeDraw() {
        try {
            if (!active) return true;
            if (!session.root.isShown()) {
                hidden();
                return true;
            }
            boolean wide=session.wide();
            var prefs=session.config.get();
            boolean separate=prefs.separate(wide);
            if (grid!=null && (wide!=grid.wide || separate!=independent)) {
                clear();
                changes.reset();
                dirty=true;
            }
            if (!prefs.freeTiles(wide) || wide && !session.landscapeGrid() || !session.editorRows || !session.flattened()) {
                if (grid != null) clear();
                dirty = true;
                return true;
            }
            boolean editing = session.verticalEditor();
            boolean adding = preview && session.adding();
            if (preview && (adding || editing)) {
                showPreview();
                if (!adding) {
                    preview = false;
                    dirty = true;
                }
            } else preview = false;
            boolean reading = !editing && !adding;
            boolean geometry = dirty || layoutPending || browsing != reading;
            layoutPending = false;
            int current = geometry ? (int) call(edit.user, null) : user;
            if (geometry && (dirty || !reading || !browsing || current != user || !applied
                    || grid == null || !grid.matches(session.api,top,bottom))) {
                dirty = false;
                if (storage == null || user != current) {
                    clear();
                    draft.discard();
                    changes.reset();
                    user = current;
                    storage = edit.sync.bind(session.root.getContext(), current);
                    edit.rotation.enter(draft,user,wide,editing || adding,storage.getAll());
                }
                independent=separate;
                var positions = FreeTileProfiles.select(draft.read(storage.getAll()),independent);
                boolean needCard = session.config.get().wideMedia() && (editing || adding
                        || positions.keySet().stream().anyMatch(key -> key.startsWith(FreeTileGrid.WIDTH)));
                if (!needCard && grid != null && grid.card != null) clear();
                int divider=wide && (editing || adding) && grid!=null && changes.ready()?grid.rows.split:0;
                var next = FreeTileGrid.read(session.api, edit, top, bottom, positions, needCard ? media : null,wide,divider);
                if (next == null) {
                    if (!adding) clear();
                    dirty = true;
                    return true;
                }
                if (adding) {
                    next = changes.applyRows(changes.reconcile(next,false),false);
                } else if (editing) {
                    var additions=prefs.landscapeMode()==ControlCenterConfig.INDEPENDENT
                            ?changes.confirmed(next):java.util.Map.<String,Integer>of();
                    var reconciled = changes.applyRows(changes.reconcile(next),true);
                    if (next != reconciled) {
                        next = reconciled;
                        draft.stageProfile(storage.getAll(),independent,next.capture(next.saved),additions);
                        POINT.observed("items");
                    }
                    pickerSlot=-1;
                    sliderPicker=false;
                    changes.remember(next);
                } else {
                    changes.reset();
                    cancelCards();
                    menu.close();
                    pickerSlot=-1;
                    sliderPicker=false;
                }
                boolean changed = grid == null || next.horizontal!=grid.horizontal || !next.original.equals(grid.original)
                        || !next.board.equals(grid.board);
                if (changed || !lift.bound(next)) cancelCards();
                if (drag != null && (!editing || changed || next.items.get(drag.index).view() != drag.item.view()))
                    finish();
                if (resize != null && (!editing || changed || next.items.get(resize.index).view() != resize.view
                        || !next.choices(resize.index).equals(grid.choices(resize.index)))) endResize();
                grid = next;
                render(false);
                if (wide && !appliedLandscape) {
                    appliedLandscape=true;
                    POINT.observed("landscape");
                }
                browsing = reading;
            } else if (applied) {
                clip(true);
                if (geometry) {
                    visibility.sync(grid);
                    if (grid.repair()) groups.show(grid,false,-1);
                    sliders.show(grid);
                }
            }
            setBorder(top.getBackground(), false);
            updateToolbar(editing,adding);
            if (cards!=null) cards.prepare(geometry);
            if (editing || adding) motion.reset();
            else if (grid != null) motion.draw(grid);
            if (grid!=null) groups.prepare(reading,geometry,reading || !reflow.running() && !moving && drag==null);
            sliders.prepare();
            ControlCenterGlass.attach(reading?grid:null);
        } catch (RuntimeException | LinkageError error) { fail(error); }
        return true;
    }

    private void render(boolean animate) {
        var display=drag!=null?drag.display(grid):projected!=null?projected:grid;
        var plan=drag!=null?drag.plan(display):resize!=null?resize.preview:display.saved;
        boolean editing = session.verticalEditor();
        clip(true);
        applied = true;
        visibility.sync(display);
        if (cards!=null) {
            if (editing && animate && android.animation.ValueAnimator.areAnimatorsEnabled()) cards.remember(reflow);
            cards.bind(display,editing || preview);
        }
        if (editing && animate) reflow.move(display,plan,drag == null ? lift.memberIndex(display) : drag.index);
        else {
            if (!editing) reflow.stop();
            display.apply(plan);
        }
        updateCapacity(display.extraRows(plan,editing || preview),
                display.namedEnd(editing || preview));
        if (display.wide && !preview) gutter.show(display, editing);
        else gutter.clear();
        lift.concealMember(display);
        groups.show(display,editing,drag!=null?drag.highlight():hover);
        sliders.show(display);
        if (editing) handles.sync(display);
        else handles.clear();
        if (editing && edit.picker!=null && drag==null && resize==null && pressed==null) slots.show(display);
        else slots.clear();
    }

    int extraRows() { return extraRows; }
    int gridEnd() { return gridEnd; }
    int gridRange(ControlCenterPanel height) {
        int range=height.gridRange(session.root,gridEnd);
        return browsing && grid!=null ? grid.trimRange(range) : range;
    }

    private void updateCapacity(int extra,int end) {
        if (extraRows != extra || gridEnd != end) {
            extraRows = extra;
            gridEnd = end;
            session.schedule();
        }
    }

    private void stage(List<FreeTileLayout.Tile> plan) {
        draft.stageProfile(storage.getAll(),independent,grid.snapshot(plan));
        refresh();
    }

    void commit() {
        if (!active || storage == null || Boolean.TRUE.equals(get(session.api.adding, session.component))) return;
        changes.reset();
        if (grid!=null && grid.wide!=session.wide()) return;
        try {
            var result = draft.finish(storage.getAll());
            if (result != null && user == (int) call(edit.user, null)) edit.sync.save(storage,result);
        } catch (RuntimeException | LinkageError error) { fail(error); }
    }

    boolean accepting() {
        return active && session.editorRows && grid!=null && grid.wide==session.wide()
                && session.config.get().freeTiles(session.wide())
                && Boolean.TRUE.equals(get(session.api.editing,session.component))
                && session.root.isShown() && user==(int)call(edit.user,null);
    }

    boolean picking() {
        return accepting() && changes.ready() && (session.adding() || preview && pickerSlot>=0);
    }

    void expect(String id) {
        changes.expect(id);
        if (pickerSlot>=0) changes.reserve(id,availableSlot(id));
    }

    int availableSlot(String id) {
        return grid==null ? -1:changes.available(grid.board,pickerSlot,id);
    }

    int slot() { return pickerSlot; }
    boolean sliderPicker() { return sliderPicker; }
    void requestHorizontal(String id) { changes.requestHorizontal(id); }

    private void toggleSliders() {
        if (!accepting() || grid==null || grid.pair==null || edit.sliders==null || storage==null) return;
        var positions=grid.direction(!grid.horizontal);
        if (FreeTileSnapshot.encode(positions)==null) return;
        var updated=grid.withPositions(positions);
        if (updated.horizontal==grid.horizontal || !updated.board.equals(grid.board)) return;
        draft.stageProfile(storage.getAll(),independent,positions);
        changes.remember(updated);
        grid=updated;
        sliders.show(grid);
        refresh();
    }

    boolean chooseAdd() {
        if (!applied || grid==null || !accepting() || !session.verticalEditor()
                || pickerSlot>=0 || drag!=null || resize!=null) return false;
        boolean grouping=grid.supportsGroups();
        boolean manage=session.config.get().landscapeMode()==ControlCenterConfig.INDEPENDENT || !grid.hidden.isEmpty();
        if (!grouping && edit.sliders==null && !manage) return false;
        int at=changes.anchor();
        changes.anchor(-1);
        return menu.show(()->{
            if (!accepting()) return;
            changes.anchor(at);
            if (!edit.picker.system(session)) changes.anchor(-1);
        },grouping?()->{
            if (accepting() && grid!=null) accept(grid.board.create(grid.layout,at));
        }:null,edit.sliders==null?null:()->{
            if (!accepting() || grid==null) return;
            if (grid.pair!=null) { toggleSliders(); return; }
            changes.anchor(at);
            sliderPicker=true;
            if (!edit.picker.system(session)) { sliderPicker=false; changes.anchor(-1); }
        },grid.horizontal,grid.pair!=null,manage?()->{
            if (!accepting() || grid==null) return;
            menu.visibility(grid,independent,id->{
                if (grid!=null && accepting()) changeVisibility(grid.indexOf(id),at);
            });
        }:null);
    }

    private boolean changeVisibility(int index,int at) {
        var plan=grid.toggleVisibility(index,at);
        if (plan==null || FreeTileSnapshot.encode(plan)==null) return false;
        var next=grid.withPositions(plan);
        if (next.board==null || next.masked(index)==grid.masked(index)) return false;
        draft.stageProfile(storage.getAll(),independent,plan);
        changes.remember(next);
        grid=next;
        render(true);
        refresh();
        return true;
    }

    boolean placeExisting(String id) {
        if (grid==null) return false;
        int i=grid.indexOf(id);
        boolean hidden=i>=0 && grid.masked(i);
        if (hidden && !changeVisibility(i,changes.anchor())) return true;
        if (pickerSlot<0) return hidden;
        if (i>=0 && !grid.masked(i) && grid.compatible(i) && !grid.grouped(i)) {
            accept(grid.board.place(grid.layout,id,availableSlot(id)));
        }
        return true;
    }

    private boolean accept(FreeTileBoard next) {
        if (next==null || grid==null || !accepting() || storage==null) return false;
        var positions=grid.capture(next);
        if (FreeTileSnapshot.encode(positions)==null) return false;
        var updated=grid.withPositions(positions);
        if (updated.board==null || updated.board.members().size()!=next.members().size()) return false;
        draft.stageProfile(storage.getAll(),independent,positions);
        changes.remember(updated);
        grid=updated;
        projected=null;
        render(true);
        refresh();
        return true;
    }

    private void cancelCards() {
        lift.clear();
        endCardGesture();
    }

    private void endCardGesture() {
        if (pressed!=null) stopScroll();
        groupTarget=Integer.MIN_VALUE;
        hover=-1;
        projected=null;
        if (pressed!=null) parent.requestDisallowInterceptTouchEvent(false);
        pressed=null;
        moving=false;
    }

    private void snap() {
        if (grid==null || drag==null || !session.verticalEditor() || !accepting()) return;
        try {
            if (drag.snap(grid)) render(true);
        } catch (RuntimeException | LinkageError error) { fail(error); }
    }

    private boolean cardTouch(MotionEvent e) {
        int action=e.getActionMasked();
        if (action==MotionEvent.ACTION_DOWN) {
            if (pressed!=null || lift.active()) cancelCards();
            if (grid==null || !session.verticalEditor() || drag!=null || resize!=null || preview) return false;
            map(session.root,parent,e.getX(),e.getY());
            pressX=point[0]; pressY=point[1]+parent.getScrollY();
            pressed=FreeTileGroups.hit(grid,pressX,pressY);
            if (pressed==null) return false;
            reflow.stop();
            slots.clear();
            parent.requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (pressed==null) return false;
        if (action==MotionEvent.ACTION_CANCEL || e.getPointerCount()>1 || grid==null || !session.verticalEditor()) {
            endCardGesture();
            if (grid!=null) render(true);
            lift.settle(grid);
            return true;
        }
        map(session.root,parent,e.getX(),e.getY());
        float x=point[0],y=point[1]+parent.getScrollY();
        var hit=FreeTileGroups.hit(grid,x,y);
        if (!moving && Math.hypot(x-pressX,y-pressY)>grid.cell*.08f) moving=true;
        if (moving && !pressed.remove()) {
            String id=pressed.id();
            if (pressed.grip() || id==null) {
                if (!lift.active()) lift.begin(grid,pressed.group(),groups.face(pressed.group()));
                moveGroup(x,y);
            } else {
                if (!lift.active()) lift.beginMember(grid,id,pressX,pressY);
                moveMember(x,y,hit);
            }
            if (action==MotionEvent.ACTION_MOVE && lift.active()) {
                dragHost=session.root;
                dragX=e.getX();dragY=e.getY();
                if (!edgePosted) postScroll();
            }
        }
        if (action==MotionEvent.ACTION_UP) {
            var original=pressed;
            boolean click=!moving && original.equals(hit);
            var next=projected==null?null:projected.board;
            endCardGesture();
            if (click && original.remove()) {
                next=original.grip()?grid.board.dissolve(grid.layout,original.group()):
                        grid.board.release(grid.layout,original.id(),-1);
            } else if (click && !original.grip() && original.id()==null && edit.picker!=null) {
                pickerSlot=original.slot();
                if (!edit.picker.system(session)) pickerSlot=-1;
            }
            if (next!=null) accept(next);
            else render(true);
            lift.settle(grid);
        }
        return true;
    }

    private void moveGroup(float x,float y) {
        float dx=x-pressX,dy=y-pressY;
        lift.move(dx,dy);
        var group=grid.board.owner(pressed.group());
        int to=grid.target(group,grid.x(group)+grid.cell+dx,
                grid.rows.top(group.cell()/4)+grid.rows.compact+dy);
        if (to==groupTarget) return;
        groupTarget=to;
        previewBoard(grid.board.withTiles(grid.layout.move(grid.saved,grid.board.index(group.id()),to)));
    }

    private void moveMember(float x,float y,FreeTileGroups.Hit hit) {
        lift.move(x-pressX,y-pressY);
        String id=pressed.id();
        int cell=hit==null?grid.target(grid.board.members().get(id).standalone(id),x,y):-1;
        int slot=hit==null?-1:hit.slot();
        if (hover==slot && groupTarget==cell) return;
        hover=slot;
        groupTarget=cell;
        previewBoard(slot>=0 ? grid.board.place(grid.layout,id,slot) :
                cell>=0 ? grid.board.release(grid.layout,id,cell) : null);
    }

    private void previewBoard(FreeTileBoard next) {
        if (grid.board.equals(next)) next=null;
        if (projected==null ? next==null : projected.board.equals(next)) return;
        projected=next==null?null:grid.withPositions(grid.capture(next));
        render(true);
    }

    private static final class Resize {
        final int index, start, column;
        final View view;
        final float x, y;
        int size;
        List<FreeTileLayout.Tile> preview;
        Resize(FreeTileGrid grid, int index, MotionEvent event) {
            this.index = index;
            view = grid.items.get(index).view();
            x = event.getRawX();
            y = event.getRawY();
            var tile = grid.owner(index);
            start = size = FreeTileSizes.code(tile.width(),tile.height());
            column = tile.cell()%4;
            preview = grid.saved;
        }
    }

    private void endResize() {
        if (resize == null) return;
        resize = null;
        parent.requestDisallowInterceptTouchEvent(false);
    }

    boolean resizeTouch(MotionEvent event) {
        if (!active) return false;
        int action = event.getActionMasked();
        try {
            if (action==MotionEvent.ACTION_CANCEL) groups.cancelLight();
            if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) groups.releasePress();
            if (edit.sliders!=null && applied && !preview && drag==null && resize==null
                    && sliders.observe(event,grid,session.verticalEditor())) toggleSliders();
            if (cardTouch(event)) return true;
            if (action == MotionEvent.ACTION_DOWN) {
                if (applied && !preview && !session.verticalEditor()) groups.press(event.getRawX(),event.getRawY());
                endResize();
                sizing = false;
                redirect = from = null;
                if (grid == null || drag != null || !session.verticalEditor()) return false;
                for (int i = 0; i < grid.items.size(); i++) {
                    var item = grid.items.get(i);
                    var view = item.view();
                    if (view.getParent() != item.owner() || !view.isShown() || grid.masked(i) || grid.grouped(i) || grid.choices(i).size()<2) continue;
                    map(session.root, view, event.getX(), event.getY());
                    float dx = view.getWidth()-point[0], dy = view.getHeight()-point[1];
                    float grip = grid.cell * (grid.owner(i).area()==1 ? .4f : .55f);
                    if (dx < 0 || dy < 0 || dx > grip || dy > grip) continue;
                    reflow.stop();
                    slots.clear();
                    resize = new Resize(grid,i,event);
                    parent.requestDisallowInterceptTouchEvent(true);
                    return sizing = true;
                }
                return false;
            }
            if (!sizing) return false;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) sizing = false;
            if (resize == null) return true;
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN
                    || !session.verticalEditor()) {
                endResize();
                render(true);
            } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                var r = resize;
                int size = FreeTileResize.choose(grid.choices(r.index),r.start,r.size,r.column,
                        (event.getRawX()-r.x)/grid.cell,(event.getRawY()-r.y)/grid.rows.compact);
                if (size != r.size) {
                    var next = size == r.start ? grid.saved : grid.resize(r.index,size);
                    if (next != null) {
                        r.preview = next;
                        r.size = size;
                        render(true);
                    }
                }
                if (action == MotionEvent.ACTION_UP) {
                    endResize();
                    if (r.size != r.start && user == (int) call(edit.user, null)) {
                        stage(r.preview);
                        POINT.observed("resize");
                    } else render(r.size != r.start);
                }
            }
            return true;
        } catch (RuntimeException | LinkageError error) { fail(error); return true; }
    }

    private void clip(boolean allowOverflow) {
        if (allowOverflow) {
            if (!clipping) {
                parentClip = parent.getClipChildren();
                topClip = top.getClipChildren();
                bottomClip = bottom.getClipChildren();
                topPadding = top.getClipToPadding();
                bottomPadding = bottom.getClipToPadding();
                clipping = true;
            }
            if (parent.getClipChildren()) parent.setClipChildren(false);
            if (top.getClipChildren()) top.setClipChildren(false);
            if (bottom.getClipChildren()) bottom.setClipChildren(false);
            if (top.getClipToPadding()) top.setClipToPadding(false);
            if (bottom.getClipToPadding()) bottom.setClipToPadding(false);
        } else if (clipping) {
            parent.setClipChildren(parentClip);
            top.setClipChildren(topClip);
            bottom.setClipChildren(bottomClip);
            top.setClipToPadding(topPadding);
            bottom.setClipToPadding(bottomPadding);
            clipping = false;
        }
    }

    boolean trackingSlider() { return sliders.tracking(); }
    boolean routeSlider(MotionEvent e) { return sliders.route(session,e); }

    boolean owns(ViewGroup view) { return active && (view == top || view == bottom); }

    void sample(ViewGroup owner, int row, boolean transform) {
        // State is resolved once per frame by beforeDraw. Samples made while
        // entering the editor are discarded there before touching any view.
        if (grid == null || !browsing) return;
        motion.sample(grid, owner, row, transform);
    }

    private void map(View source, View target, float x, float y) {
        matrix.reset();
        source.transformMatrixToGlobal(matrix);
        target.transformMatrixToLocal(matrix);
        point[0] = x;
        point[1] = y;
        matrix.mapPoints(point);
    }

    private boolean acceptGutter(MotionEvent down) {
        if (!active || !applied || preview || grid == null || !session.canScrollGrid()) return false;
        map(gutter, parent, down.getX(), down.getY());
        return grid.inGutter(point[0] + parent.getScrollX(), point[1] + parent.getScrollY(), session.verticalEditor());
    }

    // The physical grid also covers the strip between the two native touch regions.
    boolean routeGap(MotionEvent event) {
        if (!active || forwarding || preview) return false;
        try {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (grid == null || !applied || !session.flattened()) return false;
                if (session.verticalEditor() && edit.picker!=null) {
                    map(session.root,parent,event.getX(),event.getY());
                    if (slots.begin(event,point[0],point[1]+parent.getScrollY())) {
                        from = session.root;
                        return true;
                    }
                }
                for (var owner : List.of(top,bottom)) {
                    map(session.root,owner,event.getX(),event.getY());
                    if (point[0]>=0 && point[0]<owner.getWidth() && point[1]>=0 && point[1]<owner.getHeight())
                        return false;
                }
                for (var owner : List.of(top,bottom)) {
                    map(session.root,owner,event.getX(),event.getY());
                    if (!grid.hit(owner,point[0],point[1])) continue;
                    from = session.root;
                    redirect = owner;
                    if (forward(from,event)) return true;
                    from = redirect = null;
                    break;
                }
                return false;
            }
            if (from != session.root) return false;
            boolean scroll = session.ownsTouch() || session.keepGesture(event);
            int cell = slots.update(event,scroll);
            if (scroll) {
                if (redirect != null) {
                    var cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    try { forward(from,cancel); } finally { cancel.recycle(); }
                    from = session.root;
                }
                session.scrollTouch(event);
            } else if (redirect != null) forward(from,event);
            else if (cell>=0 && session.verticalEditor() && edit.picker!=null) {
                changes.anchor(cell);
                if (!edit.picker.show(session)) changes.anchor(-1);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) from = redirect = null;
            return true;
        } catch (RuntimeException | LinkageError error) { fail(error); return false; }
    }

    // A pager cannot normally hit a child beyond its own bounds. Route just that stream to
    // the original pager, so native scroll interception, long press and media seeking survive.
    Boolean route(ViewGroup source, MotionEvent event) {
        if (forwarding || preview) return null;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            redirect = from = null;
            if (!applied || grid == null) return null;
            var other = source == top ? bottom : top;
            map(source, other, event.getX(), event.getY());
            if (grid.hit(other, point[0], point[1])) {
                from = source;
                redirect = other;
            }
        }
        if (from != source || redirect == null) return null;
        return forward(source,event);
    }

    private boolean forward(ViewGroup source, MotionEvent event) {
        int action = event.getActionMasked();
        map(source, redirect, event.getX(), event.getY());
        var copy = MotionEvent.obtain(event);
        copy.transform(matrix);
        forwarding = true;
        try {
            return redirect.dispatchTouchEvent(copy);
        } finally {
            forwarding = false;
            copy.recycle();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) redirect = from = null;
        }
    }

    Boolean drag(View host, DragEvent event, Object helper) {
        Object token = event.getLocalState();
        int action = event.getAction();
        try {
            if (action == DragEvent.ACTION_DRAG_STARTED) {
                if (claimed == token) return drag != null;
                if (!active || grid == null || resize != null || !session.verticalEditor()
                        || !session.config.get().freeTiles(session.wide())
                        || !Boolean.TRUE.equals(get(session.api.editing, session.component))
                        || Boolean.TRUE.equals(get(session.api.adding, session.component))
                        || !edit.findAnimation.getDeclaringClass().isInstance(helper)) return null;
                Object data = call(edit.dragItem, token);
                if (!edit.uniqueId.getDeclaringClass().isInstance(data)) return null;
                int i = grid.indexOf(Long.toHexString((long) call(edit.uniqueId, data)));
                if (i < 0 || grid.items.get(i).view().getRootView() != host.getRootView()) return null;
                reflow.stop();
                slots.clear();
                var next = new FreeTileDrag(i, grid, (int) call(edit.startX, token), (int) call(edit.startY, token));
                call(edit.resetPress, call(edit.findAnimation, helper, data));
                // ColorOS begins with a transparent shadow and draws a copy in its own drag helper.
                // Replace it with the actual tile image while this drag is under our control.
                View tile = next.item.view();
                tile.updateDragShadow(new View.DragShadowBuilder(tile) {
                    @Override public void onProvideShadowMetrics(Point size, Point touch) {
                        size.set(Math.round(tile.getWidth()*1.05f), Math.round(tile.getHeight()*1.05f));
                        touch.set(Math.round(next.x*1.05f), Math.round(next.y*1.05f));
                    }
                    @Override public void onDrawShadow(Canvas canvas) {
                        canvas.scale(1.05f,1.05f);
                        super.onDrawShadow(canvas);
                    }
                });
                drag = next;
                claimed = token;
                tile.setAlpha(.24f);
                return true;
            }
            // Never send a partial drag to the OEM helper if a rebind or rotation cancelled it.
            if (claimed != token) return null;
            if (action == DragEvent.ACTION_DRAG_ENDED) claimed = null;
            if (drag == null) return false;
            if (action == DragEvent.ACTION_DRAG_EXITED) {
                stopScroll();
                session.root.removeCallbacks(dwell);
                if (drag.leave()) render(true);
            } else if (action == DragEvent.ACTION_DRAG_ENDED) {
                boolean committed = drag.committed;
                finish();
                if (!committed) render(true);
            } else if (action == DragEvent.ACTION_DRAG_LOCATION || action == DragEvent.ACTION_DROP) {
                update(host, event);
                if (action == DragEvent.ACTION_DROP) {
                    if (user != (int) call(edit.user, null)) return false;
                    var next=drag.cardDrop();
                    if (next!=null) {
                        // Retire the shadow and its temporary plan before binding the draft.
                        // The claimed token still consumes the subsequent DRAG_ENDED.
                        finish();
                        if (accept(next)) return true;
                        render(true);
                        return false;
                    }
                    var plan=drag.gridDrop();
                    if (plan==null) return false;
                    if (!plan.equals(grid.saved)) {
                        stage(plan);
                        drag.committed = true;
                        POINT.observed("drop");
                    }
                    return true;
                }
            }
            return true;
        } catch (RuntimeException | LinkageError error) {
            boolean handled = drag != null;
            fail(error);
            return handled ? Boolean.FALSE : null;
        }
    }

    private void update(View host, DragEvent event) {
        map(host, session.root, event.getX(), event.getY());
        dragHost = host;
        dragX = point[0];
        dragY = point[1];
        if (session.verticalEditor() && event.getAction() == DragEvent.ACTION_DRAG_LOCATION) {
            if (!edgePosted) postScroll();
        } else stopScroll();
        updateTarget(event.getAction()==DragEvent.ACTION_DROP);
    }

    private void postScroll() {
        edgePosted = true;
        session.root.postOnAnimation(edgeFrame);
    }

    private void stopScroll() {
        if (edgePosted) session.root.removeCallbacks(edgeFrame);
        edgePosted = false;
        dragHost = null;
        edgeTime = 0;
    }

    private void scrollDrag() {
        edgePosted = false;
        if ((drag==null && (pressed==null || !lift.active())) || dragHost==null || !dragHost.isAttachedToWindow()) return;
        try {
            long now = android.os.SystemClock.uptimeMillis();
            int delta = edgeScroll(dragY, session.root.getHeight(), grid.rows.compact,
                    edgeTime == 0 ? 16 : now - edgeTime);
            edgeTime = now;
            if (delta != 0 && session.dragScroll(delta)) {
                if (drag!=null) updateTarget(false);
                else {
                    map(session.root,parent,dragX,dragY);
                    float x=point[0],y=point[1]+parent.getScrollY();
                    if (pressed.grip() || pressed.id()==null) moveGroup(x,y);
                    else moveMember(x,y,FreeTileGroups.hit(grid,x,y));
                }
                postScroll();
            } else edgeTime = 0;
        } catch (RuntimeException | LinkageError error) { fail(error); }
    }

    static int edgeScroll(float y, int height, int cell, long elapsed) {
        float zone = Math.min(cell, height / 5f);
        if (zone <= 0) return 0;
        float penetration = Math.clamp((y - height + zone) / zone, 0f, 1f)
                - Math.clamp((zone - y) / zone, 0f, 1f);
        return Math.round(penetration * cell * Math.clamp(elapsed, 1, 32) / 220f);
    }

    private void updateTarget(boolean dropping) {
        map(session.root, parent, dragX, dragY);
        int previous=drag.group();
        boolean changed=drag.update(grid,point[0],point[1]+parent.getScrollY(),dropping);
        if (dropping || previous!=drag.group()) {
            session.root.removeCallbacks(dwell);
            if (!dropping && drag.group()>=0) session.root.postDelayed(dwell,300);
        }
        if (changed) render(true);
    }

    private void finish() {
        session.root.removeCallbacks(dwell);
        stopScroll();
        drag.item.view().setAlpha(drag.alpha);
        drag = null;
    }

    private void fail(Throwable error) {
        try { close(); } catch (RuntimeException | LinkageError ignored) { }
        DiagnosticReporter.failure(POINT, error);
    }
}
