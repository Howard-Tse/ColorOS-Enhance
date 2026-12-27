package dev.howard.colorosenhance.controlcenter;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Snapshot taken only after both RecyclerViews have laid out their complete adapter data. */
final class FreeTileGrid {
    record Item(View view, ViewGroup owner, Rect nativeRect) {}
    final List<Item> items;
    final List<Tile> original;
    final FreeTileLayout layout;
    final List<Tile> saved;
    final FreeTileBoard board;
    final FreeTileHosts hosts;
    // Only populated by the live panel, never copied to a saved layout or drag draft.
    Map<String,FreeTileSurface> surfaces=Map.of();
    FreeTileSurface surface(FreeTileHosts.Host host) {
        return host.group()?surfaces.get(host.tile.id()):null;
    }
    View memberFrame(int index) {
        var host=hosts.owner(index);
        var surface=surface(host);
        if (surface==null) return items.get(index).view;
        int slot=board.members().get(original.get(index).id()).slot()%3;
        return ((FreeTileRows)surface.content).frame(slot);
    }
    final int topRows, pageRows, topCount, cell, left, right;
    final boolean wide;
    final Map<String,Integer> hidden;
    final FreeTileGeometry rows;
    // Keep drag targeting anchored to the saved layout while the preview reflows.
    FreeTileGeometry placed;
    private FreeTileBoard displayed;
    final int innerSide, innerTop;
    final View pair;
    final String sliderId;
    final boolean horizontal;
    final FreeMediaSize.Card card;
    final Map<Integer,FreeTileSizes.Binding> sizes;
    static final String WIDTH = "media_width_";

    private Page upper,lower;

    record Area(ViewGroup view, Object manager, Object adapter, List<?> data, List<?> locs,
                int rows, int cols, int cellHeight) {
        static Area read(NativeControlCenter api, ViewGroup view) {
            Object manager = call(api.manager, view), adapter = call(api.adapter, view);
            if (adapter == null || !api.layoutType.isInstance(manager)) return null;
            Object config = call(api.layoutConfig, manager);
            var data = (List<?>) call(api.data, adapter);
            var locations = (List<?>) call(api.locations, config);
            if (data.isEmpty() || data.size() != locations.size() || data.size() > 512
                    || view.getChildCount() < data.size() || view.getWidth() <= 0) return null;
            return new Area(view, manager, adapter, data, locations, (int) get(api.rows, config),
                    (int) get(api.columns, config), (int) get(api.cellHeight, config));
        }
    }

    // Snapshot identities separately from the mutable adapter lists. A rebind, even at the same
    // position with the same tile ID, must rediscover the native capabilities.
    static final class Page {
        private final Object manager, adapter;
        private final int rows,cols,cellHeight,left,top,width,height;
        private final Rect padding;
        private final Object[] models,locations;
        private final View[] children;

        Page(Area area) {
            manager=area.manager; adapter=area.adapter;
            rows=area.rows; cols=area.cols; cellHeight=area.cellHeight;
            ViewGroup v=area.view;
            left=v.getLeft(); top=v.getTop(); width=v.getWidth(); height=v.getHeight();
            padding=new Rect(v.getPaddingLeft(),v.getPaddingTop(),v.getPaddingRight(),v.getPaddingBottom());
            models=area.data.toArray();
            locations=area.locs.toArray();
            children=new View[v.getChildCount()];
            for (int i=0;i<children.length;i++) children[i]=v.getChildAt(i);
        }

        boolean matches(Area area) {
            if (area==null || area.manager!=manager || area.adapter!=adapter || rows!=area.rows
                    || cols!=area.cols || cellHeight!=area.cellHeight || area.data.size()!=models.length
                    || area.locs.size()!=locations.length) return false;
            ViewGroup v=area.view;
            if (left!=v.getLeft() || top!=v.getTop() || width!=v.getWidth() || height!=v.getHeight()
                    || children.length!=v.getChildCount() || padding.left!=v.getPaddingLeft()
                    || padding.right!=v.getPaddingRight() || padding.top!=v.getPaddingTop()
                    || padding.bottom!=v.getPaddingBottom()) return false;
            for (int i=0;i<models.length;i++)
                if (models[i]!=area.data.get(i) || locations[i]!=area.locs.get(i)) return false;
            for (int i=0;i<children.length;i++) if (children[i]!=v.getChildAt(i)) return false;
            return true;
        }
    }

    boolean matches(NativeControlCenter api, ViewGroup top, ViewGroup bottom) {
        return upper!=null && lower!=null && top.getLayoutDirection()==View.LAYOUT_DIRECTION_LTR
                && upper.matches(Area.read(api,top)) && lower.matches(Area.read(api,bottom));
    }

    static FreeTileGrid read(NativeControlCenter api, ControlCenterFreeEdit edit, ViewGroup top,
                             ViewGroup bottom, Map<String, ?> saved, FreeMediaSize media,boolean wide,int divider) {
        Area a = Area.read(api, top), b = Area.read(api, bottom);
        if (a == null || b == null || a.cols != 2 || b.cols != 4 || a.rows < 1 || a.rows > 32
                || b.rows < 1 || b.rows > 64 || top.getLayoutDirection() != View.LAYOUT_DIRECTION_LTR
                || bottom.getLayoutDirection()!=View.LAYOUT_DIRECTION_LTR
                || (wide ? bottom.getLeft()<=top.getLeft() || top.getParent()!=bottom.getParent()
                        : bottom.getTop() <= top.getTop() || top.getWidth() != bottom.getWidth())) return null;
        var items = new ArrayList<Item>();
        var tiles = new ArrayList<Tile>();
        int occupied = collect(api, edit, a, 0, items, tiles);
        if (occupied < 1 || occupied > a.rows) return null;
        int lower = collect(api, edit, b, occupied, items, tiles);
        if (lower < 1) return null;
        if (wide && !fitsBanks(top,bottom,items.get(0).nativeRect,tiles.get(0),items.get(a.data.size()).nativeRect))
            return null;
        FreeMediaSize.Card card = media == null ? null : media.find(items, a.data.size());
        var sizes = new HashMap<Integer,FreeTileSizes.Binding>();
        if (edit.sizes != null) for (int i = 0; i < items.size(); i++) {
            boolean upper = i < a.data.size();
            var model = upper ? a.data.get(i) : b.data.get(i - a.data.size());
            var tile = tiles.get(i);
            var binding = edit.sizes.find(items.get(i), model, upper ? a.adapter : b.adapter, upper,
                    FreeTileSizes.code(tile.width(), tile.height()));
            if (binding != null) sizes.put(i, binding);
        }
        var grid = new FreeTileGrid(items, tiles, a.data.size(), occupied, Math.max(lower, b.rows), saved, card, sizes,wide,divider);
        if (grid.saved == null || grid.cell <= 0 || grid.rows.single <= 0 || wide && grid.rows.split==0) return null;
        grid.upper=new Page(a);
        grid.lower=new Page(b);
        return grid;
    }

    FreeTileGrid(List<Item> items, List<Tile> tiles, int topCount, int topRows, int pageRows,
                 Map<String, ?> plan, FreeMediaSize.Card card, Map<Integer,FreeTileSizes.Binding> sizes) {
        this(items,tiles,topCount,topRows,pageRows,plan,card,sizes,false,0);
    }

    static boolean fitsBanks(ViewGroup top,ViewGroup bottom,Rect first,Tile anchor,Rect small) {
        int unit=small.width(), a=first.left-anchor.cell()%4*unit, b=small.left;
        return unit>0 && small.height()>=unit && a>=-1 && b>=-1
                && Math.abs(first.width()-anchor.width()*unit)<=anchor.width()
                && a+4*unit<=top.getWidth()+4 && b+4*unit<=bottom.getWidth()+4
                && top.getLeft()+a+4*unit<=bottom.getLeft()+b+1;
    }

    FreeTileGrid(List<Item> items, List<Tile> tiles, int topCount, int topRows, int pageRows,
                 Map<String, ?> plan, FreeMediaSize.Card card, Map<Integer,FreeTileSizes.Binding> sizes,
                 boolean wide,int divider) {
        this.wide=wide;
        this.items = List.copyOf(items);
        this.original = List.copyOf(tiles);
        this.topCount = topCount;
        this.topRows = topRows;
        this.pageRows = pageRows;
        this.card = card;
        this.sizes = Map.copyOf(sizes);
        var top = items.get(0).owner;
        var bottom = items.get(topCount).owner;
        var first = items.get(0).nativeRect;
        var small = items.get(topCount).nativeRect;
        cell = small.width();
        int lowerHeight = small.height();
        right = bottom.getLeft() + small.left;
        left = wide?top.getLeft()+first.left-original.get(0).cell()%4*cell:right;
        // A personal row is square in physical columns. Older layouts with
        // no such pair of dimensions keep their original uniform pitch.
        int compact = first.height() == original.get(0).height()*cell && lowerHeight > cell
                ? cell : lowerHeight;
        int upperStart = top.getTop() + first.top - original.get(0).cell() / 4 * compact;
        if (wide) upperStart=Math.max(upperStart,bottom.getTop()+small.top);
        // The native 2x2 container reserves its spare height below the material.
        int side=Math.round(Math.min(cell,lowerHeight)*1.816f), inset=0;
        View sliders=null;
        String slider=null;
        for (int i=0;i<topCount;i++) {
            if (original.get(i).area()!=4 || original.get(i).width()!=2) continue;
            View frame=items.get(i).view();
            View pair=FreeTileRow.find(frame,"OplusQsBrightnessVolumeLayout");
            if (pair==null || pair.getWidth()!=pair.getHeight() || pair.getWidth()<=cell
                    || pair.getWidth()>2*Math.min(cell,lowerHeight)) continue;
            sliders=pair;
            slider=original.get(i).id();
            side=pair.getWidth();
            for (View v=pair;v!=frame && v.getParent() instanceof View parent;v=parent) inset+=v.getTop();
            inset=Math.clamp(inset,0,compact*2-side);
            break;
        }
        innerSide=side;innerTop=inset;
        var masked=new HashMap<String,Integer>();
        for (var tile:original)
            if (plan.get(FreeTileProfiles.HIDDEN+tile.id()) instanceof Integer span) masked.put(tile.id(),span);
        hidden=Map.copyOf(masked);
        pair=slider!=null && hidden.containsKey(slider)?null:sliders;
        sliderId=slider;
        horizontal=pair!=null && Integer.valueOf(1).equals(plan.get(FreeTileSnapshot.HORIZONTAL+slider));
        var portrait = new FreeTileLayout(FreeTileLayout.MAX_ROWS);
        var sized = new ArrayList<>(original);
        for (int i = 0; i < original.size(); i++) {
            Tile tile = original.get(i);
            boolean media = card != null && card.index() == i;
            Object override = plan.get((media ? WIDTH : FreeTileSizes.SPAN) + tile.id());
            if (!(override instanceof Integer value)) continue;
            int code = media ? FreeTileSizes.code(value,2) : value;
            if (choices(i).contains(code)) sized.set(i, new Tile(tile.id(), tile.cell(), code/10, code%10));
        }
        board = FreeTileBoard.restore(portrait,sized,original,plan,this::compatible);
        saved = board==null?null:board.tiles();
        displayed=board;
        var linear=new FreeTileGeometry(saved==null?List.of():saved,upperStart,compact,lowerHeight);
        int preferred=divider>0?divider:plan.get(FreeTileProfiles.BREAK) instanceof Integer r?r:0;
        int split=wide && saved!=null?linear.divide(saved,preferred):0;
        rows=placed=split>0?new FreeTileGeometry(saved,upperStart,compact,lowerHeight,split):linear;
        layout=split>0?new FreeTileLayout(FreeTileLayout.MAX_ROWS,split):portrait;
        hosts=new FreeTileHosts(original,board,horizontal?sliderId:null,hidden.keySet());
    }

    int x(Tile tile) { return bank(tile.cell()/4)+tile.cell()%4*cell; }
    int bank(int row) { return rows.right(row)?right:left; }
    boolean masked(int i) { return !hidden.isEmpty() && hidden.containsKey(original.get(i).id()); }

    boolean compatible(int i) {
        var binding = sizes.get(i);
        return binding!=null && binding.sizes().contains(21) && !binding.sizes().contains(41)
                && FreeTileRow.ordinary(items.get(i).view());
    }

    boolean supportsGroups() {
        for (int i:sizes.keySet()) if (compatible(i)) return true;
        return false;
    }

    Tile owner(int i) {
        return hosts.owner(i).tile;
    }

    boolean grouped(int i) { return !masked(i) && hosts.owner(i).group(); }

    // Hidden tiles have no cell. Preserve their independent span (1 denotes a
    // horizontal slider pair) until the user chooses where to put them back.
    Map<String,Integer> toggleVisibility(int index,int preferred) {
        if (index<0 || index>=items.size() || grouped(index)) return null;
        String id=original.get(index).id();
        String mask=FreeTileProfiles.HIDDEN+id;
        if (!masked(index)) {
            if (saved.size()<=1) return null;
            var tile=owner(index);
            var rest=new ArrayList<>(saved);
            rest.remove(tile);
            var plan=new HashMap<>(capture(rest));
            plan.put(mask,id.equals(sliderId) && horizontal?1:FreeTileSizes.code(tile.width(),tile.height()));
            return Map.copyOf(plan);
        }
        int code=hidden.get(id);
        Tile tile=choices(index).contains(code)?new Tile(id,0,code/10,code%10):original.get(index);
        var result=layout.insert(saved,tile,preferred);
        if (result==null) return null;
        var plan=new HashMap<>(capture(result));
        plan.remove(mask);
        if (code==1 && id.equals(sliderId)) plan.put(FreeTileSnapshot.HORIZONTAL+id,1);
        return Map.copyOf(plan);
    }

    List<Integer> choices(int i) {
        if (card != null && card.index() == i) return List.of(22,42);
        var binding = sizes.get(i);
        return binding == null ? List.of() : binding.sizes();
    }

    FreeTileGrid withPositions(Map<String,?> values) {
        var copy=new FreeTileGrid(items,original,topCount,topRows,pageRows,values,card,sizes,wide,rows.split);
        copy.upper=upper;
        copy.lower=lower;
        return copy;
    }

    List<Tile> resize(int index, int code) {
        if (!choices(index).contains(code)) return null;
        return layout.resize(saved, board.index(original.get(index).id()), code/10, code%10);
    }

    Map<String,Integer> snapshot(List<Tile> plan) {
        if (!wide && hidden.isEmpty() && !horizontal && plan.equals(original)) return Map.of();
        return capture(plan);
    }

    Map<String,Integer> direction(boolean wide) {
        if (sliderId==null) return snapshot(saved);
        var values=new HashMap<>(capture(saved));
        String key=FreeTileSnapshot.HORIZONTAL+sliderId;
        if (wide) values.put(key,1);
        else values.remove(key);
        return Map.copyOf(values);
    }

    // A native add may move an ordinary holder from a two-column adapter to the
    // single-cell adapter. Store its visual span even when it matched the old default.
    Map<String,Integer> capture(List<Tile> plan) {
        return capture(board.withTiles(plan));
    }

    Map<String,Integer> capture(FreeTileBoard state) {
        var values = new HashMap<String,Integer>();
        if (wide) values.put(FreeTileProfiles.BREAK,rows.split);
        hidden.forEach((id,value)->values.put(FreeTileProfiles.HIDDEN+id,value));
        state.writeMembers(values);
        for (var tile : state.tiles()) {
            int i=indexOf(tile.id());
            values.put(tile.id(), tile.cell());
            if (tile.id().equals(sliderId)) {
                if (horizontal) values.put(FreeTileSnapshot.HORIZONTAL+sliderId,1);
            } else if (card != null && card.index() == i) values.put(WIDTH + tile.id(), tile.width());
            else if (sizes.containsKey(i))
                values.put(FreeTileSizes.SPAN + tile.id(), FreeTileSizes.code(tile.width(), tile.height()));
        }
        return Map.copyOf(values);
    }

    int extraRows(List<Tile> plan, boolean editing) {
        if (wide) return 0;
        int total = FreeTileLayout.height(plan) + (editing ? 1 : 0);
        return Math.max(0, total - topRows - (items.size() - topCount + 3) / 4);
    }

    int namedEnd(boolean editing) {
        return wide || placed.single > placed.compact ? placed.end(editing) : 0;
    }

    // A row may span both native pagers and independent card surfaces.
    // Keep a fresh upward swipe available for dismissal if only padding overflows.
    int trimRange(int range) {
        if (range<=0 || range>=rows.single) return range;
        int limit=rows.end(false)-range;
        for (var host:hosts.items) {
            Tile tile=host.tile;
            int remaining=limit-rows.top(tile.cell()/4);
            if (rows.height(tile)<=remaining) continue;
            if (host.group()) {
                if (innerTop+innerSide>remaining) return range;
            } else {
                Item item=items.get(host.index(0));
                if (item.view.getParent()!=item.owner || item.view.getHeight()!=rows.height(tile)
                        || !ControlCenterPanel.contentFits(item.view,remaining)) return range;
            }
        }
        return 0;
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
            if (rect.isEmpty()) return -1;
            items.add(new Item(views[i], area.view, rect));
            original.add(new Tile(Long.toHexString((long) call(edit.uniqueId, data)), (offset + row) * 4 + col, w, h));
            rows = Math.max(rows, row + h);
        }
        return rows;
    }

    // DiffUtil can keep a bound holder after its adapter has replaced the GridData instance.
    int indexOf(String id) {
        return hosts.indexOf(id);
    }

    boolean inGutter(float x, float y, boolean editing) {
        return wide && x >= left + 4 * cell && x < right
                && y >= placed.top(0) && y < placed.end(editing);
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
        boolean second=wide && x>=(left+right+4f*cell)*.5f;
        int origin=second?right:left;
        if (x < origin - cell / 2f || x > origin + 4.5f * cell || y < rows.top(0) - rows.compact / 2f) return -1;
        int column = Math.round((x - origin) / cell - tile.width() / 2f);
        int row = rows.target(tile,y,second);
        if (row > Math.max(wide?rows.split:topRows + pageRows, FreeTileLayout.height(saved) + 1)) return -1;
        return layout.target(tile, column, row);
    }

    Tile displayed(Tile tile) {
        return displayed==board ? tile : displayed.owner(tile.id());
    }

    void apply(List<Tile> plan) {
        apply(plan,false);
    }

    // A native layout pass can put individual holders back at their adapter
    // coordinates without changing any of the models. Repair only those views.
    // The caller rebinds card decorations only if a compact row was affected.
    boolean repair() { return apply(saved,true); }

    private boolean apply(List<Tile> plan,boolean repair) {
        boolean refreshGroups=false;
        displayed=plan==saved?board:board.withTiles(plan);
        placed=plan==saved?rows:new FreeTileGeometry(plan,rows.top(0),rows.compact,rows.single,rows.split);
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.view.getParent() != item.owner || masked(i)) continue;
            String id = original.get(i).id();
            Tile tile = displayed(owner(i));
            if (tile==null) continue;
            int x = x(tile)-item.owner.getLeft();
            int y = placed.top(tile.cell()/4)-item.owner.getTop();
            var member=displayed.members().get(id);
            if (member!=null) {
                if (surfaces.containsKey(tile.id())) continue;
                var row=FreeTileRow.get(item.view);
                int slot=member.slot();
                // repair() follows a successful Page.matches(), so both the slot
                // and the native drawing order are unchanged in that case.
                boolean inPlace=row!=null && !item.view.isLayoutRequested()
                        && row.placed(x,y+innerTop,cell,innerSide);
                if (repair && inPlace) continue;
                boolean backing=firstDrawn(i);
                if (inPlace && row.matches(tile.id(),slot%3,backing,innerTop)) continue;
                refreshGroups=true;
                FreeTileSquare.release(item.view);
                sizes.get(i).label(placed.single>placed.compact,21);
                sizes.get(i).render().accept(21);
                if (FreeTileRow.apply(item.view,x,y,
                        cell,innerTop,innerSide,slot%3,backing,tile.id())) continue;
                // A theme or holder changed while opening the shade. Restore the
                // adapter projection instead of hiding the missing member.
                throw new IllegalStateException("Incompatible compact tile");
            }
            if (!repair || item.view.isLayoutRequested() || item.view.getWidth()!=cell*tile.width()
                    || item.view.getHeight()!=placed.height(tile)) size(i,tile,false);
            place(item.view,x,y);
        }
        if (!surfaces.isEmpty() && !repair) for (var tile:plan) {
            var surface=surfaces.get(tile.id());
            if (surface!=null) surface.place(this,tile);
        }
        return refreshGroups;
    }

    private boolean firstDrawn(int i) {
        var current=items.get(i);
        var host=hosts.owner(i);
        for (int slot=0;slot<host.size();slot++) {
            int other=host.index(slot);
            if (other<0 || other==i) continue;
            var candidate=items.get(other);
            if (current.owner==candidate.owner) {
                if (current.owner.indexOfChild(candidate.view)<current.owner.indexOfChild(current.view)) return false;
            } else if (current.owner.getParent() instanceof ViewGroup parent
                    && parent.indexOfChild(candidate.owner)<parent.indexOfChild(current.owner)) return false;
        }
        return true;
    }

    void restore(ControlCenterFreeEdit edit) {
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (item.view.getParent() != item.owner || (int) call(edit.position, item.owner, item.view)
                    != (i < topCount ? i : i - topCount)) continue;
            size(i,original.get(i),true);
            place(item.view,item.nativeRect.left,item.nativeRect.top);
        }
    }

    private void size(int i, Tile tile, boolean restore) {
        var item = items.get(i);
        View view = item.view;
        var binding = sizes.get(i);
        boolean labelChanged = FreeTileRow.release(view);
        if (card != null && card.index() == i) card.show(tile.width());
        else if (binding != null) {
            int code = FreeTileSizes.code(tile.width(),tile.height());
            if (restore || code != 22) FreeTileSquare.release(view);
            binding.label(!restore && placed.single>placed.compact,code);
            binding.render().accept(code);
            if (!restore && code == 22) labelChanged |= FreeTileSquare.apply(view);
        }
        int width = restore ? item.nativeRect.width() : cell * tile.width();
        int height = restore ? item.nativeRect.height() : placed.height(tile);
        if (!labelChanged && view.getWidth() == width && view.getHeight() == height) return;
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(view.getLeft(), view.getTop(), view.getLeft()+width, view.getTop()+height);
    }

    private static void place(View view, int x, int y) {
        if (view.getLeft() != x) view.offsetLeftAndRight(x - view.getLeft());
        if (view.getTop() != y) view.offsetTopAndBottom(y - view.getTop());
    }
}
