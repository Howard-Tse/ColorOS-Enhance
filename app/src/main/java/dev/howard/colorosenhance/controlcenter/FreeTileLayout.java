package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Physical cells in reading order. The OEM adapters keep their own (different) column units. */
final class FreeTileLayout {
    static final int COLUMNS = 4;
    static final int MAX_ROWS = 161; // 32 upper rows, 512 lower icons and one extra media row.
    record Tile(String id, int cell, int width, int height) {
        int area() { return width * height; }
        Tile at(int target) { return new Tile(id, target, width, height); }
        boolean overlapsAt(int target,Tile other) {
            int dx=target%COLUMNS-other.cell%COLUMNS, dy=target/COLUMNS-other.cell/COLUMNS;
            return dx<other.width && dx>-width && dy<other.height && dy>-height;
        }
    }

    private final int rows;
    private final int split;

    FreeTileLayout(int rows) {
        this(rows,0);
    }

    FreeTileLayout(int rows,int split) {
        if (rows < 1 || rows > MAX_ROWS) throw new IllegalArgumentException("Unsupported QS rows");
        if (split<0 || split>=rows) throw new IllegalArgumentException("Invalid column break");
        this.rows = rows;
        this.split = split;
    }

    static int height(List<Tile> tiles) {
        int height = 0;
        for (var t : tiles) height = Math.max(height, t.cell / COLUMNS + t.height);
        return height;
    }

    int target(Tile tile, int column, int row) {
        if (row < 0 || row >= rows || tile.height > rows || tile.width > COLUMNS) return -1;
        if (row<split) {
            if (tile.height>split) return -1;
            row=Math.min(row,split-tile.height);
        } else if (rows-split<tile.height) return -1;
        return COLUMNS * Math.min(row, rows - tile.height) + Math.clamp(column, 0, COLUMNS - tile.width);
    }

    boolean valid(List<Tile> tiles) {
        var ids = new HashSet<String>();
        boolean[] used = new boolean[rows * COLUMNS];
        for (Tile tile : tiles) {
            if (tile.id == null || tile.id.isEmpty() || !ids.add(tile.id)
                    || tile.width != 1 && tile.width != 2 && tile.width != 4
                    || tile.height < 1 || tile.height > 2 || !fits(used, tile, tile.cell)) return false;
            occupy(used, tile);
        }
        return true;
    }

    List<Tile> restore(List<Tile> nativeTiles, Map<String, ?> saved) {
        return restore(nativeTiles, saved, nativeTiles);
    }

    List<Tile> restore(List<Tile> nativeTiles, Map<String, ?> saved, List<Tile> fallback) {
        if (!valid(fallback)) return null;
        if (saved.isEmpty()) return fallback;
        var wanted = new ArrayList<Tile>();
        for (var tile : nativeTiles) {
            Object value = saved.get(tile.id);
            wanted.add(value instanceof Integer at && at >= 0 && at < rows * COLUMNS ? tile.at(at) : tile);
        }
        if (valid(wanted)) return List.copyOf(wanted);
        // A newly bound tile must not steal the saved position of another tile.
        var reserved = new boolean[rows * COLUMNS];
        var pending = new ArrayList<Integer>();
        var order = readingOrder(wanted);
        order.sort(Comparator.comparing(i -> !saved.containsKey(wanted.get(i).id)));
        for (int i : order) {
            Tile t = wanted.get(i);
            if (fits(reserved, t, t.cell)) occupy(reserved, t);
            else pending.add(i);
        }
        for (int i : pending) {
            var tile = wanted.get(i);
            int at = space(reserved, tile, tile.cell);
            if (at < 0) return fallback;
            wanted.set(i, tile.at(at));
            occupy(reserved, wanted.get(i));
        }
        return valid(wanted) ? List.copyOf(wanted) : fallback;
    }

    List<Tile> move(List<Tile> current, int index, int target) {
        if (!valid(current) || index < 0 || index >= current.size()) return null;
        Tile old = current.get(index);
        if (old.cell == target) return current;
        if (!fits(new boolean[rows * COLUMNS], old, target)) return null;
        return arrange(current, index, old.at(target), false);
    }

    List<Tile> insert(List<Tile> current, Tile tile, int preferred) {
        return insert(current,tile,preferred,null);
    }

    List<Tile> insert(List<Tile> current, Tile tile, int preferred, Tile fixed) {
        if (!valid(current) || !valid(List.of(tile.at(0)))) return null;
        boolean[] used = new boolean[rows * COLUMNS];
        for (Tile existing : current) {
            if (existing.id.equals(tile.id)) return null;
            occupy(used, existing);
        }
        int target = preferred < 0 ? space(used, tile, 0)
                : target(tile, preferred % COLUMNS, preferred / COLUMNS);
        // A member released from a full card can be wider than the incoming
        // icon. Never push the receiving card out from under the pointer.
        if (target>=0 && fixed!=null && tile.overlapsAt(target,fixed)) target=space(used,tile,target);
        if (target < 0) return null;
        var all = new ArrayList<>(current);
        if (fits(used, tile, target)) {
            all.add(tile.at(target));
            return List.copyOf(all);
        }
        // A new card has no former footprint to swap. Push its neighbours just
        // like resizing an icon from the chosen vacant cell.
        int vacant = preferred >= 0 && preferred < used.length && !used[preferred] ? preferred : -1;
        if (vacant < 0) {
            for (int i=0; i<used.length; i++) if (!used[i]) { vacant=i; break; }
        }
        if (vacant < 0) return null;
        all.add(new Tile(tile.id, vacant, 1, 1));
        return arrange(all, current.size(), tile.at(target), true);
    }

    List<Tile> resize(List<Tile> current, int index, int width, int height) {
        if (index < 0 || index >= current.size() || width != 1 && width != 2 && width != 4
                || height < 1 || height > 2 || height > rows || !valid(current)) return null;
        Tile old = current.get(index);
        if (width == old.width && height == old.height) return current;
        var next = new Tile(old.id, old.cell, width, height);
        int at = target(next, old.cell % COLUMNS, old.cell / COLUMNS);
        if (at < 0) return null;
        return arrange(current, index, next.at(at), true);
    }

    private static List<Integer> readingOrder(List<Tile> tiles) {
        var order = new ArrayList<Integer>();
        for (int i = 0; i < tiles.size(); i++) order.add(i);
        order.sort(Comparator.comparingInt(i -> tiles.get(i).cell));
        return order;
    }

    // Every preview is solved against the gesture's original layout. The adapter order
    // is an identity mapping only and must never decide which neighbour moves first.
    private List<Tile> arrange(List<Tile> original, int index, Tile anchor, boolean resizing) {
        Tile old = original.get(index);
        var result = new ArrayList<>(original);
        result.set(index, anchor);
        var used = new boolean[rows * COLUMNS];
        occupy(used, anchor);
        var order = readingOrder(original);
        var displaced = new ArrayList<Integer>();
        var icons = new ArrayList<Integer>();
        boolean insert = false;
        for (int i : order) {
            if (i == index) continue;
            var t = original.get(i);
            if (t.area() == 1) {
                icons.add(i);
                if (t.cell == anchor.cell) insert = true;
            } else if (fits(used, t, t.cell)) occupy(used, t);
            else displaced.add(i);
        }
        if (!resizing && old.area() == 1 && insert) {
            // Slide the occupied slots between the source and destination, skipping
            // large widgets. A gap stops the chain, preserving intentional whitespace.
            int hole = old.cell;
            int direction = Integer.compare(old.cell, anchor.cell);
            int[] byCell = new int[used.length];
            java.util.Arrays.fill(byCell, -1);
            for (int i : icons) byCell[original.get(i).cell] = i;
            for (int p = anchor.cell + direction; p != old.cell; p += direction)
                if (!used[p] && byCell[p] < 0) { hole = p; break; }
            for (int p = hole - direction; ; p -= direction) {
                int i = byCell[p];
                if (i >= 0) {
                    result.set(i, original.get(i).at(hole));
                    hole = p;
                }
                if (p == anchor.cell) break;
            }
            return List.copyOf(result);
        }
        for (int i : displaced) {
            var tile = original.get(i);
            int swap = old.cell + tile.cell - anchor.cell;
            int at = !resizing && fits(used, tile, swap) ? swap
                    : !resizing && fits(used, tile, old.cell) ? old.cell
                    : space(used, tile, tile.cell);
            if (at < 0) return null;
            result.set(i, tile.at(at));
            occupy(used, result.get(i));
        }
        // Exchange a block of icons with the vacated cells of a moved card first.
        // For a resize only push the affected run, never repack unrelated rows.
        var free = new java.util.ArrayDeque<Integer>();
        boolean[] previouslyUsed = new boolean[used.length];
        for (var t : original) occupy(previouslyUsed, t);
        boolean[] vacant = new boolean[used.length];
        markVacancies(old, used, vacant);
        for (int i : displaced) markVacancies(original.get(i), used, vacant);
        for (int at = 0; at < used.length; at++) {
            if (vacant[at]) free.add(at);
        }
        if (!resizing) {
            for (var it = icons.iterator(); !free.isEmpty() && it.hasNext();) {
                int i = it.next();
                var tile = original.get(i);
                if (!used[tile.cell]) continue;
                int at = free.remove();
                result.set(i, tile.at(at));
                used[at] = true;
                it.remove();
            }
        }
        int cursor = 0, remaining = icons.size();
        int compactEnd = -1;
        if (resizing && old.area() > anchor.area() && !free.isEmpty()) {
            compactEnd = free.peek();
            while (compactEnd < used.length && previouslyUsed[compactEnd]) compactEnd++;
        }
        int available = 0;
        for (boolean taken : used) if (!taken) available++;
        if (available < remaining) return null;
        for (int i : icons) {
            var tile = original.get(i);
            int want = tile.cell;
            if (want < compactEnd && free.peek() < want) want = Math.max(cursor, free.peek());
            while (cursor < used.length && (used[cursor] || cursor < want && available > remaining)) {
                if (!used[cursor]) available--;
                cursor++;
            }
            if (cursor >= used.length) return null;
            result.set(i, tile.at(cursor++));
            remaining--;
            available--;
        }
        return valid(result) ? List.copyOf(result) : null;
    }

    private int space(boolean[] used, Tile tile, int start) {
        for (int at = Math.max(0, start); at < used.length; at++) if (fits(used, tile, at)) return at;
        for (int at = 0; at < Math.min(start, used.length); at++) if (fits(used, tile, at)) return at;
        return -1;
    }

    private static void markVacancies(Tile tile, boolean[] used, boolean[] vacant) {
        for (int y = 0; y < tile.height; y++) for (int x = 0; x < tile.width; x++) {
            int at = tile.cell + y * COLUMNS + x;
            if (!used[at]) vacant[at] = true;
        }
    }

    private boolean fits(boolean[] used, Tile tile, int at) {
        if (at < 0 || at >= used.length || target(tile, at % COLUMNS, at / COLUMNS) != at) return false;
        for (int y = 0; y < tile.height; y++) for (int x = 0; x < tile.width; x++)
            if (used[at + y * COLUMNS + x]) return false;
        return true;
    }

    private static void occupy(boolean[] used, Tile tile) {
        for (int y = 0; y < tile.height; y++) for (int x = 0; x < tile.width; x++)
            used[tile.cell + y * COLUMNS + x] = true;
    }
}
