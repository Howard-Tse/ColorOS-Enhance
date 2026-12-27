package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;

/** Presentation order is independent of the two adapter orders. A host owns
 * one footprint and one motion row, even when its content spans both pagers.
 * No views or controller references are retained in this index. */
final class FreeTileHosts {
    static final class Host {
        final Tile tile;
        final int firstSlot;
        private final int[] members;
        private int single=-1;

        private Host(Tile tile,int firstSlot) {
            this.tile=tile;
            this.firstSlot=firstSlot;
            members=firstSlot<0?null:new int[]{-1,-1,-1};
        }

        int size() { return members==null?1:members.length; }
        int index(int slot) { return members==null?single:members[slot]; }
        boolean group() { return firstSlot>=0; }
    }

    final List<Host> items,groups;
    final Host sliders;
    private final Map<String,Integer> indices=new HashMap<>();
    private final Host[] owners;
    private final int[] nativeRows;

    FreeTileHosts(List<Tile> original,FreeTileBoard board,String horizontal) {
        this(original,board,horizontal,java.util.Set.of());
    }

    FreeTileHosts(List<Tile> original,FreeTileBoard board,String horizontal,java.util.Set<String> hidden) {
        owners=new Host[original.size()];
        nativeRows=new int[Math.min(FreeTileLayout.MAX_ROWS,FreeTileLayout.height(original))];
        Arrays.fill(nativeRows,-1);
        for (int i=0;i<original.size();i++) {
            var tile=original.get(i);
            if (indices.put(tile.id(),i)!=null && board!=null)
                throw new IllegalArgumentException("Duplicate native tile");
            int row=tile.cell()/4;
            if (row>=0 && row<nativeRows.length && nativeRows[row]<0) nativeRows[row]=i;
        }
        var all=new ArrayList<Host>();
        var cards=new ArrayList<Host>();
        Host pair=null;
        Map<Integer,Host> bySlot=new HashMap<>();
        if (board!=null) for (var tile:board.tiles()) {
            boolean group=tile.id().startsWith(FreeTileSnapshot.GROUP);
            var host=new Host(tile,group?FreeTileBoard.firstSlot(tile.id()):-1);
            all.add(host);
            if (group) {
                cards.add(host);
                if (bySlot.put(host.firstSlot/3,host)!=null)
                    throw new IllegalArgumentException("Duplicate group");
            } else {
                if (tile.id().equals(horizontal)) pair=host;
                bind(host,0,tile.id());
            }
        }
        if (board!=null) {
            board.members().forEach((id,member)->{
                int slot=member.slot();
                bind(bySlot.get(slot/3),slot%3,id);
            });
            for (int i=0;i<owners.length;i++) if (owners[i]==null && !hidden.contains(original.get(i).id()))
                throw new IllegalArgumentException("Missing tile owner");
        }
        items=List.copyOf(all);
        groups=List.copyOf(cards);
        sliders=pair;
    }

    private void bind(Host host,int slot,String id) {
        int index=indexOf(id);
        if (host==null || slot<0 || host.index(slot)>=0 || index<0 || owners[index]!=null)
            throw new IllegalArgumentException("Conflicting tile owner");
        owners[index]=host;
        if (host.group()) host.members[slot]=index;
        else host.single=index;
    }

    int indexOf(String id) { return indices.getOrDefault(id,-1); }
    Host owner(int index) { return owners[index]; }
    int sample(int row) { return row<0 || row>=nativeRows.length?-1:nativeRows[row]; }
}
