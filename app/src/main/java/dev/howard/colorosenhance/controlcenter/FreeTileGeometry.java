package dev.howard.colorosenhance.controlcenter;

import java.util.List;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;

/** Physical row boundaries in panel coordinates. Only single icons need an external name. */
final class FreeTileGeometry {
    final int compact, single;
    private final int[] tops;

    FreeTileGeometry(List<Tile> tiles, int start, int compact, int single) {
        this.compact = compact;
        this.single = single;
        tops = new int[FreeTileLayout.height(tiles) + 1];
        tops[0] = start;
        if (single > compact) {
            for (var tile : tiles) {
                if (tile.area() == 1) tops[tile.cell()/4 + 1] = single;
            }
        }
        for (int i = 1; i < tops.length; i++) tops[i] = tops[i-1] + Math.max(compact, tops[i]);
    }

    int top(int row) {
        int last = tops.length - 1;
        return row <= last ? tops[row] : tops[last] + (row-last)*compact;
    }

    int height(Tile tile) {
        return tile.area() == 1 ? single : compact * tile.height();
    }

    int rowAt(float y) {
        if (y < tops[0]) return -1;
        int last = tops.length - 1;
        if (y >= tops[last]) return last + (int)((y-tops[last])/compact);
        int index = java.util.Arrays.binarySearch(tops, (int)Math.floor(y));
        return index >= 0 ? index : -index-2;
    }

    int target(Tile tile, float center) {
        float y = center - height(tile)*.5f;
        int row = rowAt(y);
        if (row < 0) return 0;
        return y < (top(row) + top(row+1))*.5f ? row : row+1;
    }

    // The editor exposes one more row of empty add buttons. An empty row
    // is compact even when the preceding row has names.
    int end(boolean editing) {
        return top(tops.length - 1 + (editing ? 1 : 0));
    }
}
