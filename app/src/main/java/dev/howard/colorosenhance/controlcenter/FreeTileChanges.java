package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;

/** The picker may rebind both adapters in several steps. Match the confirmed new
 * holders to the selected IDs, keeping all previously visible cells fixed. */
final class FreeTileChanges {
    private final Map<String,Integer> additions = new LinkedHashMap<>();
    private final Map<String,Integer> slots = new LinkedHashMap<>();
    private List<Tile> previous = List.of();
    private Map<String,Integer> capture = Map.of();
    private int anchor = -1;
    private String horizontal;

    void reset() {
        horizontal=null;
        additions.clear();
        slots.clear();
        previous = List.of();
        capture = Map.of();
        anchor = -1;
    }

    boolean ready() { return !previous.isEmpty(); }
    void requestHorizontal(String id) { horizontal=id; }
    void anchor(int cell) { anchor = cell; }
    int anchor() { return anchor; }

    void expect(String id) {
        additions.putIfAbsent(id,anchor);
        anchor = -1;
    }

    // Only items that actually reached the live adapter count as directional
    // additions. Rebinds and a cancelled native picker must never hide a tile.
    Map<String,Integer> confirmed(FreeTileGrid grid) {
        if (additions.isEmpty()) return Map.of();
        var result=new HashMap<String,Integer>();
        for (String id:additions.keySet()) {
            int index=grid.indexOf(id);
            if (index<0 || capture.containsKey(id) || capture.containsKey(FreeTileSnapshot.SLOT+id)) continue;
            var tile=grid.original.get(index);
            result.put(id,FreeTileSizes.code(tile.width(),tile.height()));
        }
        return result;
    }

    // Several taps can arrive before the native adapter binds the first
    // holder. Reserve distinct rows without mutating the edit draft yet.
    int available(FreeTileBoard board,int preferred,String id) {
        if (preferred<0 || slots.containsKey(id) || board.members().containsKey(id)
                || board.index(FreeTileSnapshot.group(preferred/3))<0) return -1;
        for (int i=0;i<3;i++) {
            int slot=preferred/3*3+(preferred+i)%3;
            if (board.at(slot)==null && !slots.containsValue(slot)) return slot;
        }
        return -1;
    }

    void reserve(String id,int slot) {
        if (slot>=0) slots.putIfAbsent(id,slot);
    }

    FreeTileGrid applyRows(FreeTileGrid grid,boolean commit) {
        if (horizontal!=null && horizontal.equals(grid.sliderId)) {
            if (commit) horizontal=null;
            if (!grid.horizontal) grid=grid.withPositions(grid.direction(true));
        }
        var board=grid.board;
        if (board==null || slots.isEmpty()) return grid;
        var iterator=slots.entrySet().iterator();
        while (iterator.hasNext()) {
            var request=iterator.next();
            String id=request.getKey();
            int slot=request.getValue();
            int i=grid.indexOf(id);
            if (i<0) continue;
            if (grid.compatible(i) && board.at(slot)==null && !board.members().containsKey(id)) {
                var next=board.place(grid.layout,id,slot);
                if (next!=null) board=next;
            }
            if (commit) iterator.remove();
        }
        return board==grid.board ? grid:grid.withPositions(grid.capture(board));
    }

    void remember(FreeTileGrid grid) {
        anchor = -1;
        previous = grid.saved;
        capture = grid.capture(previous);
    }

    FreeTileGrid reconcile(FreeTileGrid grid) {
        return reconcile(grid,true);
    }

    // Both lists can rebind while the sheet is open. Preview their contents
    // without committing a partial transfer or consuming the tapped cell.
    FreeTileGrid reconcile(FreeTileGrid grid, boolean commit) {
        if (!ready()) return grid;
        var remaining = new HashMap<String,Tile>();
        for (var tile : previous) remaining.put(tile.id(),tile);
        boolean changed = previous.size()!=grid.saved.size();
        for (var tile : grid.saved) if (!remaining.containsKey(tile.id())) changed = true;
        if (!changed) return grid;
        // An edit can remove the last item from one row. Never compact the other rows.
        var projected = grid.withPositions(capture);
        var result = merge(grid.layout,previous,projected.saved,additions);
        if (result == null) return grid;
        if (commit) for (var tile : result) additions.remove(tile.id());
        var values = projected.capture(result);
        return grid.withPositions(values);
    }

    static List<Tile> merge(FreeTileLayout layout, List<Tile> before, List<Tile> now, Map<String,Integer> requests) {
        var existing = new HashMap<String,Tile>();
        for (var tile : before) existing.put(tile.id(),tile);
        List<Tile> plan = new ArrayList<>();
        var added = new LinkedHashMap<String,Tile>();
        for (var tile : now) {
            var old = existing.get(tile.id());
            if (old == null) added.put(tile.id(),tile);
            else plan.add(tile.at(old.cell()));
        }
        if (!layout.valid(plan)) return null;
        var order = new ArrayList<>(requests.keySet());
        for (var id : added.keySet()) if (!requests.containsKey(id)) order.add(id);
        for (var id : order) {
            var tile = added.get(id);
            if (tile == null) continue;
            plan = layout.insert(plan,tile,requests.getOrDefault(id,-1));
            if (plan == null) return null;
        }
        var positions = new HashMap<String,Tile>();
        for (var tile : plan) positions.put(tile.id(),tile);
        return now.stream().map(t -> positions.get(t.id())).toList();
    }
}
