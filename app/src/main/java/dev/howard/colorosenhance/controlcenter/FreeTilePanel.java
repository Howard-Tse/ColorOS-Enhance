package dev.howard.colorosenhance.controlcenter;

import android.content.SharedPreferences;
import android.graphics.Matrix;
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
    private final ViewTreeObserver.OnGlobalLayoutListener layout = () -> dirty = true;
    private final ViewTreeObserver.OnPreDrawListener draw = this::beforeDraw;
    private final float[] point = new float[2];
    private final Matrix matrix = new Matrix();
    private final FreeTileMotion motion = new FreeTileMotion();
    private boolean active, dirty, clipping, parentClip, topClip, bottomClip, topPadding, bottomPadding;
    private boolean edgePosted;
    private boolean forwarding, applied;
    private ViewGroup redirect, from;
    private FreeTileGrid grid;
    private SharedPreferences storage;
    private int user = -1, lastScroll;
    private Drag drag;
    private Object claimed;
    private int extraRows;
    private Object extendedManager;
    private Resize resize;
    private final Runnable edgeFrame = this::scrollDrag;
    private View dragHost;
    private float dragX, dragY;
    private long edgeTime;

    FreeTilePanel(ControlCenterFreeEdit edit, ControlCenterSession session, ViewGroup parent,
                  ViewGroup top, ViewGroup bottom, FreeMediaSize media) {
        this.edit = edit;
        this.session = session;
        this.parent = parent;
        this.top = top;
        this.bottom = bottom;
        this.media = media;
    }

    void settingsChanged() {
        edit.sync.changed();
        if (!session.config.get().freeEdit() || !session.config.get().enabled()) { close(); return; }
        if (!active) {
            active = true;
            session.root.getViewTreeObserver().addOnGlobalLayoutListener(layout);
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

    void close() {
        if (!active) return;
        active = false;
        var observer = session.root.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(draw);
            observer.removeOnGlobalLayoutListener(layout);
        }
        redirect = from = null;
        clear();
    }

    private void clear() {
        motion.reset();
        if (drag != null) finish();
        endResize();
        updateCapacity(0, false);
        try {
            if (applied && grid != null) grid.restore(edit);
        } finally {
            applied = false;
            grid = null;
            clip(false);
        }
    }

    private boolean beforeDraw() {
        try {
            if (!active || !session.root.isShown()) return true;
            if (!session.config.get().freeTiles(session.wide())) {
                if (grid != null) clear();
                return true;
            }
            if (dirty) {
                dirty = false;
                int current = (int) call(edit.user, null);
                if (storage == null || user != current) {
                    clear();
                    user = current;
                    storage = edit.sync.bind(session.root.getContext(), current);
                }
                var positions = storage.getAll();
                boolean resizeEnabled = session.config.get().wideMedia();
                if (!resizeEnabled && grid != null && grid.card != null) clear();
                boolean needCard = resizeEnabled && (session.editing()
                        || positions.keySet().stream().anyMatch(key -> key.startsWith(FreeTileGrid.WIDTH)));
                if (!needCard && grid != null && grid.card != null) clear();
                var next = FreeTileGrid.read(session.api, edit, top, bottom, positions,
                        needCard ? media : null, session.flattened());
                if (next == null) {
                    clear();
                    return true;
                }
                if (drag != null && (!Boolean.TRUE.equals(get(session.api.editing, session.component))
                        || !next.original.equals(grid.original) || !next.saved.equals(grid.saved)
                        || next.items.get(drag.index).view() != drag.item.view()))
                    finish();
                if (resize != null && (next.card == null || next.card.view() != resize.view
                        || !Boolean.TRUE.equals(get(session.api.editing, session.component))
                        || Boolean.TRUE.equals(get(session.api.adding, session.component))
                        || !next.original.equals(grid.original) || !next.saved.equals(grid.saved))) endResize();
                grid = next;
                updateCapacity(grid.extraRows(), grid.vertical);
                render();
            } else if (applied && grid != null) {
                clip(true);
                if (lastScroll != grid.scrollX()) render();
            }
            if (session.editing()) motion.reset();
            else if (grid != null) motion.draw(grid);
        } catch (RuntimeException | LinkageError error) { fail(error); }
        return true;
    }

    private void render() {
        List<FreeTileLayout.Tile> plan = resize != null && resize.preview != null ? resize.preview
                : drag == null ? grid.saved : drag.preview;
        boolean changed = !plan.equals(grid.original);
        if (changed) clip(true);
        lastScroll = grid.scrollX();
        if (changed || applied) grid.apply(plan, lastScroll);
        applied = changed;
        if (!changed) clip(false);
    }

    int extraRows() { return extraRows; }

    private void updateCapacity(int extra, boolean vertical) {
        if (extraRows != extra) {
            extraRows = extra;
            session.schedule();
        }
        if (extendedManager != null && (extra == 0 || vertical)) {
            if (!vertical && !session.flattened() && call(session.api.manager, bottom) == extendedManager)
                call(session.api.refreshPages, extendedManager, -1, false);
            extendedManager = null;
        }
        if (extra == 0 || vertical || session.flattened()) return;
        int count = grid.items.size() - grid.topCount;
        int pages = (count + 4 + grid.nativeRows * 4 - 1) / (grid.nativeRows * 4);
        Object manager = call(session.api.manager, bottom);
        if (pages > (int) call(session.api.pageCount, manager)) {
            extendedManager = manager;
            call(session.api.refreshPages, manager, pages, false);
        }
    }

    private void save(List<FreeTileLayout.Tile> plan) {
        var positions = new java.util.HashMap<String,Integer>();
        if (!plan.equals(grid.original)) {
            for (var tile : plan) positions.put(tile.id(), tile.cell());
            if (grid.card != null) {
                int i = grid.card.index();
                if (plan.get(i).width() != grid.original.get(i).width())
                    positions.put(FreeTileGrid.WIDTH + plan.get(i).id(), plan.get(i).width());
            }
        }
        edit.sync.save(storage, positions);
        refresh();
    }

    private static final class Resize {
        final View view;
        final float start;
        final int width;
        final boolean right;
        List<FreeTileLayout.Tile> preview;
        Resize(FreeTileGrid grid, float start) {
            this.view = grid.card.view();
            this.start = start;
            var tile = grid.saved.get(grid.card.index());
            width = tile.width();
            right = tile.cell() % 4 == 2;
        }
    }

    private void endResize() {
        if (resize == null) return;
        resize = null;
        parent.requestDisallowInterceptTouchEvent(false);
    }

    private boolean handle(ViewGroup source, MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            endResize();
            if (grid == null || grid.card == null || drag != null || !session.config.get().wideMedia()
                    || !Boolean.TRUE.equals(get(session.api.editing, session.component))
                    || Boolean.TRUE.equals(get(session.api.adding, session.component))) return false;
            var tile = grid.saved.get(grid.card.index());
            if (tile.cell() < grid.topRows * 4 && tile.width() == grid.original.get(grid.card.index()).width())
                return false;
            map(source, top, event.getX(), event.getY());
            if (!grid.card.handle(point[0], point[1], grid.cell)) return false;
            resize = new Resize(grid, event.getRawX());
            parent.requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (resize == null) return false;
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            endResize();
            render();
        } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            float dx = event.getRawX() - resize.start;
            float distance = resize.width == 4 ? -dx : resize.right ? Math.abs(dx) : dx;
            boolean change = distance > grid.cell * (resize.preview == null ? .48f : .28f);
            if (change != (resize.preview != null)) {
                resize.preview = change ? grid.resize(6 - resize.width) : null;
                render();
            }
            if (action == MotionEvent.ACTION_UP) {
                var preview = resize.preview;
                endResize();
                if (preview != null && user == (int) call(edit.user, null)) {
                    save(preview);
                    POINT.observed("resize");
                } else render();
            }
        }
        return true;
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

    boolean owns(ViewGroup view) { return active && (view == top || view == bottom); }

    void sample(ViewGroup owner, int row, boolean transform) {
        if (grid == null || !session.config.get().freeTiles(session.wide()) || session.editing()) return;
        int page = owner == top ? 0 : (int) call(session.api.pageIndex, call(session.api.manager, bottom));
        motion.sample(grid, owner, row, page, transform);
    }

    private void map(View source, View target, float x, float y) {
        matrix.reset();
        source.transformMatrixToGlobal(matrix);
        target.transformMatrixToLocal(matrix);
        point[0] = x;
        point[1] = y;
        matrix.mapPoints(point);
    }

    // A pager cannot normally hit a child beyond its own bounds. Route just that stream to
    // the original pager, so native scroll interception, long press and media seeking survive.
    Boolean route(ViewGroup source, MotionEvent event) {
        if (forwarding) return null;
        try {
            if (handle(source, event)) return true;
        } catch (RuntimeException | LinkageError error) { fail(error); return true; }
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

    private static final class Drag {
        final int index, x, y;
        final FreeTileGrid.Item item;
        final float alpha;
        List<FreeTileLayout.Tile> preview;
        boolean committed;
        int target = -1;
        Drag(int index, FreeTileGrid grid, int x, int y) {
            this.index = index;
            item = grid.items.get(index);
            alpha = item.view().getAlpha();
            preview = grid.saved;
            this.x = Math.clamp(x, 0, item.view().getWidth());
            this.y = Math.clamp(y, 0, item.view().getHeight());
        }
    }

    Boolean drag(View host, DragEvent event, Object helper) {
        Object token = event.getLocalState();
        int action = event.getAction();
        try {
            if (action == DragEvent.ACTION_DRAG_STARTED) {
                if (!active || grid == null || !session.config.get().freeTiles(session.wide())
                        || !Boolean.TRUE.equals(get(session.api.editing, session.component))
                        || Boolean.TRUE.equals(get(session.api.adding, session.component))
                        || !edit.findAnimation.getDeclaringClass().isInstance(helper)) return null;
                Object data = call(edit.dragItem, token);
                if (!edit.uniqueId.getDeclaringClass().isInstance(data)) return null;
                int i = grid.indexOf(Long.toHexString((long) call(edit.uniqueId, data)));
                if (i < 0 || grid.items.get(i).view().getRootView() != host.getRootView()) return null;
                var next = new Drag(i, grid, (int) call(edit.startX, token), (int) call(edit.startY, token));
                call(edit.resetPress, call(edit.findAnimation, helper, data));
                // ColorOS begins with a transparent shadow and draws a copy in its own drag helper.
                // Replace it with the actual tile image while this drag is under our control.
                View tile = next.item.view();
                tile.updateDragShadow(new View.DragShadowBuilder(tile) {
                    @Override public void onProvideShadowMetrics(Point size, Point touch) {
                        size.set(tile.getWidth(), tile.getHeight());
                        touch.set(next.x, next.y);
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
            } else if (action == DragEvent.ACTION_DRAG_ENDED) {
                boolean committed = drag.committed;
                finish();
                if (!committed) render();
            } else if (action == DragEvent.ACTION_DRAG_LOCATION || action == DragEvent.ACTION_DROP) {
                update(host, event);
                if (action == DragEvent.ACTION_DROP) {
                    if (drag.target < 0 || user != (int) call(edit.user, null)) return false;
                    if (!drag.preview.equals(grid.saved)) {
                        save(drag.preview);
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
        updateTarget();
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
        if (drag == null || dragHost == null || !dragHost.isAttachedToWindow()) return;
        try {
            long now = android.os.SystemClock.uptimeMillis();
            int delta = edgeScroll(dragY, session.root.getHeight(), grid.lowerHeight,
                    edgeTime == 0 ? 16 : now - edgeTime);
            edgeTime = now;
            if (delta != 0 && session.dragScroll(delta)) {
                updateTarget();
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

    private void updateTarget() {
        map(session.root, parent, dragX, dragY);
        View tile = drag.item.view();
        float x = point[0] - drag.x + tile.getWidth() / 2f;
        float y = point[1] - drag.y + tile.getHeight() / 2f;
        int target = grid.target(grid.saved.get(drag.index), x, y);
        if (target == drag.target) return;
        var preview = grid.layout.move(grid.saved, drag.index, target);
        drag.target = preview == null ? -1 : target;
        drag.preview = preview == null ? grid.saved : preview;
        render();
    }

    private void finish() {
        stopScroll();
        drag.item.view().setAlpha(drag.alpha);
        drag = null;
    }

    private void fail(Throwable error) {
        try { close(); } catch (RuntimeException | LinkageError ignored) { }
        DiagnosticReporter.failure(POINT, error);
    }
}
