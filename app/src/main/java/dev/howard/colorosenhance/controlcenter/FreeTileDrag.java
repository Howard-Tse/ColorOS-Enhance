package dev.howard.colorosenhance.controlcenter;

import java.util.List;
import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;

/** A native drag previews either a grid move or a card insertion, never both. */
final class FreeTileDrag {
    final int index, x, y;
    final FreeTileGrid.Item item;
    final float alpha;
    private final boolean compatible;
    private int slot=-1, target=-1;
    private List<Tile> move;
    private FreeTileGrid insertion;
    boolean committed;

    FreeTileDrag(int index,FreeTileGrid grid,int x,int y) {
        this.index=index;
        item=grid.items.get(index);
        alpha=item.view().getAlpha();
        this.x=Math.clamp(x,0,item.view().getWidth());
        this.y=Math.clamp(y,0,item.view().getHeight());
        compatible=!grid.hosts.groups.isEmpty() && grid.compatible(index);
    }

    int group() { return slot<0?-1:slot/3; }
    int highlight() { return insertion==null?-1:slot; }
    FreeTileGrid display(FreeTileGrid grid) { return insertion==null?grid:insertion; }
    List<Tile> plan(FreeTileGrid display) { return move==null?display.saved:move; }
    FreeTileBoard cardDrop() { return insertion==null?null:insertion.board; }
    List<Tile> gridDrop() { return move; }

    boolean leave() {
        boolean changed=insertion!=null || move!=null;
        slot=target=-1;
        insertion=null;
        move=null;
        return changed;
    }

    boolean snap(FreeTileGrid grid) {
        if (slot<0 || !grid.compatible(index)) return false;
        var next=grid.board.place(grid.layout,grid.original.get(index).id(),slot);
        if (next==null) return false;
        insertion=grid.withPositions(grid.capture(next));
        return true;
    }

    // Coordinates are in the unmodified grid, including the panel's scroll offset.
    boolean update(FreeTileGrid grid,float px,float py,boolean dropping) {
        if (compatible) {
            var hit=FreeTileGroups.hit(grid,px,py);
            boolean follow=hit!=null && insertion!=null && group()==hit.slot()/3;
            if (hit!=null && (!dropping || follow)) {
                if (slot==hit.slot()) return false;
                boolean changed=leave();
                slot=hit.slot();
                if (follow) snap(grid);
                return changed;
            }
        }
        var tile=grid.owner(index);
        int cell=grid.target(tile,px-x+item.view().getWidth()/2f,py-y+item.view().getHeight()/2f);
        // An off-centre grab can put the shadow over a card before the finger arrives.
        // Keep the card available for the dwell. A quick drop still moves a grid tile.
        if (slot<0 && cell==target) return false;
        boolean changed=leave();
        if (compatible && !dropping && cell>=0) {
            for (var group:grid.hosts.groups) if (tile.overlapsAt(cell,group.tile)) return changed;
        }
        target=cell;
        if (cell>=0) move=grid.layout.move(grid.saved,grid.board.index(tile.id()),cell);
        return changed || move!=null;
    }
}
