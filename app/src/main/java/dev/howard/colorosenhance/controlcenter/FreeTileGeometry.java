package dev.howard.colorosenhance.controlcenter;

import java.util.List;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;

/** Physical row boundaries in panel coordinates. Only single icons need an external name. */
final class FreeTileGeometry {
    final int compact, single;
    private final int[] tops;
    final int split;
    private final int offset;

    FreeTileGeometry(List<Tile> tiles, int start, int compact, int single) {
        this(tiles,start,compact,single,0);
    }

    FreeTileGeometry(List<Tile> tiles, int start, int compact, int single, int split) {
        this.split=split;
        this.compact = compact;
        this.single = single;
        tops = new int[Math.max(split,FreeTileLayout.height(tiles)) + 1];
        tops[0] = start;
        if (single > compact) {
            for (var tile : tiles) {
                if (tile.area() == 1) tops[tile.cell()/4 + 1] = single;
            }
        }
        for (int i = 1; i < tops.length; i++) tops[i] = tops[i-1] + Math.max(compact, tops[i]);
        offset=tops[split]-start;
    }

    // Keep the persisted board in four-column reading order. Only whole logical rows
    // can start a bank. Weigh rows by their actual heights, including external names.
    int divide(List<Tile> tiles,int preferred) {
        int last=tops.length-1;
        boolean[] blocked=new boolean[last+1];
        for (var t:tiles) if (t.height()==2) blocked[t.cell()/4+1]=true;
        if (preferred>0 && preferred<FreeTileLayout.MAX_ROWS
                && (preferred>=last || !blocked[preferred])) return preferred;
        int best=0,delta=Integer.MAX_VALUE;
        for (int r=1;r<=last && r<FreeTileLayout.MAX_ROWS;r++) {
            if (blocked[r]) continue;
            int d=Math.abs((tops[r]-tops[0])-(tops[last]-tops[r]));
            if (d<=delta) { delta=d; best=r; }
        }
        return best==1 && last>=2 && !blocked[2]?2:best;
    }

    private int boundary(int row) {
        int last = tops.length - 1;
        return row <= last ? tops[row] : tops[last] + (row-last)*compact;
    }

    int top(int row) { return boundary(row)-(row>=split?offset:0); }
    boolean right(int row) { return split>0 && row>=split; }
    int localRow(int row) { return right(row)?row-split:row; }

    int height(Tile tile) {
        return tile.area() == 1 ? single : compact * tile.height();
    }

    int rowAt(float y) {
        return rowAt(y,false);
    }

    int rowAt(float y,boolean right) {
        if (y < tops[0]) return -1;
        if (right) y+=offset;
        else if (split>0 && y>=tops[split]) return -1;
        int last = tops.length - 1;
        if (y >= tops[last]) return last + (int)((y-tops[last])/compact);
        int index = java.util.Arrays.binarySearch(tops, (int)Math.floor(y));
        return index >= 0 ? index : -index-2;
    }

    int target(Tile tile, float center) {
        return target(tile,center,false);
    }

    int target(Tile tile,float center,boolean right) {
        float y = center - height(tile)*.5f;
        int row = rowAt(y,right);
        if (y<tops[0]) return right?split:0;
        if (row<0) return -1;
        if (2*(y+(right?offset:0))>=boundary(row)+boundary(row+1)) row++;
        return split>0 && !right?Math.min(split-1,row):row;
    }

    // The editor exposes one more row of empty add buttons. An empty row
    // is compact even when the preceding row has names.
    int end(boolean editing) {
        int last=tops.length-1;
        return Math.max(tops[split],top(last+(editing && last<FreeTileLayout.MAX_ROWS?1:0)));
    }
}
