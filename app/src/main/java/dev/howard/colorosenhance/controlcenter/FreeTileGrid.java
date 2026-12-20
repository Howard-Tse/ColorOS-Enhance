package dev.howard.colorosenhance.controlcenter;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Snapshot taken only after both RecyclerViews have laid out their complete adapter data. */
final class FreeTileGrid {
    record Item(View view, ViewGroup owner, Rect nativeRect) {}
    final List<Item> items;
    final List<Tile> original;
    final FreeTileLayout layout;
    final List<Tile> saved;
    final int topRows, pageRows, topCount, cell, upperHeight, lowerHeight;
    final int left, upperStart, lowerStart;
    final FreeMediaSize.Card card;
    final int nativeRows;
    final boolean vertical;
    static final String WIDTH = "media_width_";
    private final ViewGroup bottom;
    private final IntSupplier scroll;

    private record Area(ViewGroup view, Object manager, List<?> data, List<?> locs, int rows, int cols) {
        static Area read(NativeControlCenter api, ViewGroup view) {
            Object manager = call(api.manager, view), adapter = call(api.adapter, view);
            if (adapter == null || !api.layoutType.isInstance(manager)) return null;
            Object config = call(api.layoutConfig, manager);
            var data = (List<?>) call(api.data, adapter);
            var locations = (List<?>) call(api.locations, config);
            if (data.isEmpty() || data.size() != locations.size() || data.size() > 512
                    || view.getChildCount() < data.size() || view.getWidth() <= 0) return null;
            return new Area(view, manager, data, locations, (int) get(api.rows, config), (int) get(api.columns, config));
        }
    }

    static FreeTileGrid read(NativeControlCenter api, ControlCenterFreeEdit edit, ViewGroup top,
                             ViewGroup bottom, Map<String, ?> saved, FreeMediaSize media, boolean vertical) {
        Area a = Area.read(api, top), b = Area.read(api, bottom);
        if (a == null || b == null || a.cols != 2 || b.cols != 4 || a.rows < 1 || a.rows > 32
                || b.rows < 1 || b.rows > 64 || top.getLayoutDirection() != View.LAYOUT_DIRECTION_LTR
                || bottom.getTop() <= top.getTop() || top.getWidth() != bottom.getWidth()) return null;
        var items = new ArrayList<Item>();
        var tiles = new ArrayList<Tile>();
        int occupied = collect(api, edit, a, 0, items, tiles);
        if (occupied < 1 || occupied > a.rows) return null;
        int lower = collect(api, edit, b, occupied, items, tiles);
        if (lower < 1) return null;
        Object state = get(edit.state, b.manager);
        boolean singlePage = (int) call(api.locPage, b.locs.get(b.locs.size() - 1)) == 0;
        FreeMediaSize.Card card = media == null ? null : media.find(items, a.data.size());
        for (int i = 0; i < a.data.size(); i++) {
            Item item = items.get(i);
            if (item.nativeRect.width() != item.view.getWidth() && (card == null || card.index() != i)) return null;
        }
        var grid = new FreeTileGrid(items, tiles, a.data.size(), occupied, b.rows,
                singlePage ? Math.max(b.rows, lower) : b.rows, () -> (int) get(edit.scrollX, state), saved,
                card, singlePage && vertical);
        if (grid.saved == null || grid.cell <= 0 || grid.upperHeight <= 0 || grid.lowerHeight <= 0) return null;
        return grid;
    }

    FreeTileGrid(List<Item> items, List<Tile> tiles, int topCount, int topRows, int nativeRows,
                 int pageRows, IntSupplier scroll, Map<String, ?> plan) {
        this(items, tiles, topCount, topRows, nativeRows, pageRows, scroll, plan, null, pageRows > nativeRows);
    }

    FreeTileGrid(List<Item> items, List<Tile> tiles, int topCount, int topRows, int nativeRows,
                 int pageRows, IntSupplier scroll, Map<String, ?> plan, FreeMediaSize.Card card, boolean vertical) {
        this.items = List.copyOf(items);
        this.original = List.copyOf(tiles);
        this.topCount = topCount;
        this.topRows = topRows;
        this.scroll = scroll;
        var top = items.get(0).owner;
        bottom = items.get(topCount).owner;
        this.card = card;
        this.nativeRows = nativeRows;
        this.vertical = vertical;
        int extra = 0;
        if (card != null) {
            Tile old = tiles.get(card.index());
            if (plan.get(WIDTH + old.id()) instanceof Integer width && (width == 2 || width == 4)
                    && width != old.width() && old.height() == 2) {
                tiles = new ArrayList<>(tiles);
                tiles.set(card.index(), new Tile(old.id(), old.cell() / 4 * 4, width, 2));
                extra = Math.max(0, width - old.width()) * 2;
            }
        }
        int count = items.size() - topCount + extra;
        this.pageRows = vertical ? Math.max(pageRows, (count + 3) / 4) : pageRows;
        layout = new FreeTileLayout(topRows, vertical ? this.pageRows : nativeRows, count);
        var first = items.get(0).nativeRect;
        var small = items.get(topCount).nativeRect;
        cell = small.width();
        upperHeight = first.height() / original.get(0).height();
        lowerHeight = small.height();
        left = bottom.getLeft() + small.left;
        upperStart = top.getTop() + first.top - original.get(0).cell() / 4 * upperHeight;
        lowerStart = bottom.getTop() + small.top;
        saved = layout.restore(tiles, plan, original);
    }

    List<Tile> resize(int width) {
        if (card == null) return null;
        int i = card.index();
        int count = items.size() - topCount + Math.max(0, width - original.get(i).width()) * 2;
        int rows = vertical ? Math.max(nativeRows, (count + 3) / 4) : nativeRows;
        if (vertical && rows > 32) return null;
        return new FreeTileLayout(topRows, rows, count).resize(saved, i, width);
    }

    int extraRows() {
        return card != null && saved.get(card.index()).width() > original.get(card.index()).width() ? 1 : 0;
    }

    private static int collect(NativeControlCenter api, ControlCenterFreeEdit edit, Area area,
                               int offset, List<Item> items, List<Tile> original) {
        View[] views = new View[area.data.size()];
        for (int i = 0; i < area.view.getChildCount(); i++) {
            View child = area.view.getChildAt(i);
            int at = (int) call(edit.position, area.view, child);
            if (at < 0) continue; // Native empty-cell placeholders.
            if (at >= views.length || views[at] != null) return -1;
            views[at] = child;
        }
        int rows = 0;
        for (int i = 0; i < views.length; i++) {
            if (views[i] == null) return -1;
            Object data = area.data.get(i), loc = area.locs.get(i), size = call(api.size, data);
            int page = (int) call(api.locPage, loc), col = (int) call(api.locColumn, loc);
            int row = (int) call(api.locRow, loc), w = (int) call(api.colSpan, size), h = (int) call(api.rowSpan, size);
            if (col < 0 || row < 0 || w <= 0 || h <= 0 || col + w > area.cols || page < 0) return -1;
            if (offset == 0) {
                if (page != 0 || row + h > area.rows) return -1;
                col *= 2;
                w *= 2;
            } else {
                row += area.rows * page;
                if (w != 1 || h != 1 || row * 4 + col != i) return -1;
            }
            var rect = (Rect) call(edit.rect, area.manager, loc, size);
            if (rect.isEmpty() || offset != 0 && rect.width() != views[i].getWidth()
                    || rect.height() != views[i].getHeight()) return -1;
            items.add(new Item(views[i], area.view, rect));
            original.add(new Tile(Long.toHexString((long) call(edit.uniqueId, data)), (offset + row) * 4 + col, w, h));
            rows = Math.max(rows, row + h);
        }
        return rows;
    }

    int scrollX() { return scroll.getAsInt(); }

    // DiffUtil can keep a bound holder after its adapter has replaced the GridData instance.
    int indexOf(String id) {
        for (int i = 0; i < original.size(); i++) if (original.get(i).id().equals(id)) return i;
        return -1;
    }

    boolean hit(ViewGroup owner, float x, float y) {
        for (var item : items) {
            View view = item.view;
            if (owner != item.owner || view.getParent() != owner || view.getVisibility() != View.VISIBLE) continue;
            if (x >= view.getX() && y >= view.getY() && x < view.getX() + view.getWidth()
                    && y < view.getY() + view.getHeight()) return true;
        }
        return false;
    }

    int target(Tile tile, float x, float y) {
        if (x < left - cell / 2f || x > left + 4.5f * cell || y < upperStart - upperHeight / 2f) return -1;
        int column = Math.round((x - left) / cell - tile.width() / 2f);
        int row;
        if (y < lowerStart) {
            row = Math.clamp(Math.round((y - upperStart) / upperHeight - tile.height() / 2f), 0, topRows - 1);
        } else {
            int page = Math.max(0, Math.round((float) scrollX() / bottom.getWidth()));
            int local = Math.max(0, Math.round((y - lowerStart) / lowerHeight - tile.height() / 2f));
            if (local >= pageRows) return -1;
            row = topRows + page * pageRows + local;
        }
        return layout.target(tile, column, row);
    }

    void apply(List<Tile> plan, int scrollX) {
        if (card != null) applySize(plan.get(card.index()).width(), false);
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.view.getParent() != item.owner) continue;
            int cellIndex = plan.get(i).cell();
            if (cellIndex == original.get(i).cell()) {
                reset(item, scrollX);
                continue;
            }
            int row = cellIndex / 4, x = left + cellIndex % 4 * cell;
            int y = upperStart + row * upperHeight;
            if (row >= topRows) {
                int relative = row - topRows;
                if (!vertical) x += relative / pageRows * bottom.getWidth() - scrollX;
                y = lowerStart + (vertical ? relative : relative % pageRows) * lowerHeight;
            }
            place(item.view, x - item.owner.getLeft(), y - item.owner.getTop());
        }
    }

    void restore(ControlCenterFreeEdit edit) {
        int x = scrollX();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.view.getParent() == item.owner && (int) call(edit.position, item.owner, item.view)
                    == (i < topCount ? i : i - topCount)) {
                if (card != null && i == card.index()) applySize(original.get(i).width(), true);
                reset(item, x);
            }
        }
    }

    private void applySize(int width, boolean restoring) {
        View view = card.view();
        if (view.getParent() != items.get(card.index()).owner) return;
        int nativeWidth = original.get(card.index()).width();
        int pixels = items.get(card.index()).nativeRect.width() * width / nativeWidth;
        // Leave the upper holder's ongoing OEM deformation alone unless we own its size.
        if (width == nativeWidth && view.getWidth() == pixels
                && (!restoring || saved.get(card.index()).width() == nativeWidth)) return;
        card.show(width);
        if (view.getWidth() == pixels) return;
        view.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(view.getHeight(), View.MeasureSpec.EXACTLY));
        view.layout(view.getLeft(), view.getTop(), view.getLeft() + pixels, view.getBottom());
    }

    private void reset(Item item, int scrollX) {
        place(item.view, item.nativeRect.left - (item.owner == bottom ? scrollX : 0), item.nativeRect.top);
    }

    private static void place(View view, int x, int y) {
        if (view.getLeft() != x) view.offsetLeftAndRight(x - view.getLeft());
        if (view.getTop() != y) view.offsetTopAndBottom(y - view.getTop());
    }
}
