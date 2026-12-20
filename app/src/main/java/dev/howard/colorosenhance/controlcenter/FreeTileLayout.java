package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Physical cells in reading order. The OEM adapters keep their own (different) column units. */
final class FreeTileLayout {
    static final int COLUMNS = 4;
    record Tile(String id, int cell, int width, int height) {
        int area() { return width * height; }
        Tile at(int target) { return new Tile(id, target, width, height); }
    }

    private final int topRows, pageRows, rows;

    FreeTileLayout(int topRows, int pageRows, int lowerCount) {
        if (topRows < 1 || topRows > 32 || pageRows < 1 || pageRows > 64 || lowerCount < 1 || lowerCount > 512)
            throw new IllegalArgumentException("Unsupported QS geometry");
        this.topRows = topRows;
        this.pageRows = pageRows;
        rows = topRows + Math.max(pageRows, (lowerCount + COLUMNS - 1) / COLUMNS);
    }

    int target(Tile tile, int column, int row) {
        if (row < 0 || row >= rows) return -1;
        int first = row < topRows ? 0 : topRows + (row - topRows) / pageRows * pageRows;
        int end = row < topRows ? topRows : Math.min(rows, first + pageRows);
        if (end - first < tile.height) return -1;
        return COLUMNS * Math.min(row, end - tile.height) + Math.clamp(column, 0, COLUMNS - tile.width);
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
        // A resize, a removed tile or a different page height can invalidate a previously legal slot.
        var adjusted = place(wanted, -1, -1);
        return adjusted == null ? fallback : adjusted;
    }

    List<Tile> move(List<Tile> current, int index, int target) {
        if (!valid(current) || index < 0 || index >= current.size()) return null;
        if (current.get(index).cell == target) return current;
        return place(current, index, target);
    }

    // The media holder still occupies its original two-column adapter slot. Only its
    // four-column footprint changes. Pack single tiles in visual order around the cards.
    List<Tile> resize(List<Tile> current, int index, int width) {
        if (index < 0 || index >= current.size() || width != 2 && width != 4) return null;
        Tile old = current.get(index);
        if (old.height != 2 || old.width != 2 && old.width != 4) return null;
        int row = old.cell / COLUMNS;
        var card = new Tile(old.id, row * COLUMNS, width, 2);
        int at = target(card, 0, row);
        if (at < 0 && width == 2) at = target(card, 0, row - 1);
        if (at < 0) return null;
        var changed = new ArrayList<>(current);
        changed.set(index, card.at(at));
        var fixed = place(changed, index, at);
        if (fixed == null) return null;
        boolean[] used = new boolean[rows * COLUMNS];
        var singles = new ArrayList<Integer>();
        int first = Math.min(old.cell, at);
        for (int i = 0; i < fixed.size(); i++) {
            Tile tile = current.get(i);
            if (tile.area() == 1 && tile.cell >= first) singles.add(i);
            else occupy(used, fixed.get(i));
        }
        singles.sort(Comparator.comparingInt(i -> current.get(i).cell));
        var result = new ArrayList<>(fixed);
        int next = first;
        for (int i : singles) {
            while (next < used.length && used[next]) next++;
            if (next >= used.length) return fixed;
            result.set(i, current.get(i).at(next++));
        }
        return valid(result) ? List.copyOf(result) : null;
    }

    private List<Tile> place(List<Tile> tiles, int index, int target) {
        boolean[] used = new boolean[rows * COLUMNS];
        var result = new ArrayList<>(tiles);
        int vacancy = -1;
        if (index >= 0) {
            Tile dragged = tiles.get(index);
            if (!fits(used, dragged, target)) return null;
            vacancy = dragged.cell;
            result.set(index, dragged.at(target));
            occupy(used, result.get(index));
        }
        // Anchor the drop, then place the least flexible shapes first. Reserve all undisturbed
        // one-cell tiles before filling gaps, so a large card trades places with a block of icons.
        var order = new ArrayList<Integer>();
        for (int i = 0; i < tiles.size(); i++) if (i != index) order.add(i);
        order.sort(Comparator.comparingInt((Integer i) -> tiles.get(i).area()).reversed());
        var displaced = new ArrayList<Integer>();
        for (int i : order) {
            Tile tile = tiles.get(i);
            if (fits(used, tile, tile.cell)) occupy(used, tile);
            else if (tile.area() == 1) displaced.add(i);
            else if (!relocate(result, i, used, vacancy)) return null;
        }
        for (int i : displaced) {
            int anchor = vacancy;
            if (vacancy >= 0 && result.get(i).cell >= target) {
                // Preserve the relative order of a block exchanged with a large card.
                int translated = vacancy + result.get(i).cell - target;
                if (fits(used, result.get(i), translated)) anchor = translated;
            }
            if (!relocate(result, i, used, anchor)) return null;
        }
        return List.copyOf(result);
    }

    private boolean relocate(List<Tile> result, int i, boolean[] used, int vacancy) {
        Tile tile = result.get(i);
        int anchor = vacancy >= 0 ? vacancy : tile.cell;
        int best = -1, distance = Integer.MAX_VALUE;
        for (int at = 0; at < used.length; at++) {
            if (!fits(used, tile, at)) continue;
            int score = Math.abs(at / COLUMNS - anchor / COLUMNS) + Math.abs(at % COLUMNS - anchor % COLUMNS);
            if (score < distance) { best = at; distance = score; }
        }
        if (best < 0) return false;
        result.set(i, tile.at(best));
        occupy(used, result.get(i));
        return true;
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
