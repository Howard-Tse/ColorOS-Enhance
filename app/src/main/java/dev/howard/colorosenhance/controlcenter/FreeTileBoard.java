package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;

/** Immutable edit preview. Only outer tiles occupy cells. A member retains its
 * standalone shape while its slot owns the entire presentation inside a group. */
record FreeTileBoard(List<Tile> tiles, Map<String,Member> members) {
    record Member(int slot, int span) {
        String groupId() { return group(slot/3); }
        Tile standalone(String id) { return new Tile(id,0,span/10,span%10); }
    }

    FreeTileBoard {
        tiles = List.copyOf(tiles);
        members = Map.copyOf(members);
    }

    FreeTileBoard withTiles(List<Tile> plan) {
        return plan == null ? null : new FreeTileBoard(plan,members);
    }

    static FreeTileBoard restore(FreeTileLayout layout,List<Tile> sized,List<Tile> original,
                                 Map<String,?> plan,java.util.function.IntPredicate compatible) {
        var root = new ArrayList<Tile>();
        var members = new HashMap<String,Member>();
        var taken = new java.util.HashSet<Integer>();
        var groups = new ArrayList<Tile>();
        if (plan.keySet().stream().anyMatch(k->k.startsWith(GROUP))) {
            for (int i=0;i<GROUPS;i++) if (plan.get(group(i)) instanceof Integer cell)
                groups.add(new Tile(group(i),cell,2,2));
        }
        for (int i=0;i<sized.size();i++) {
            Tile tile=sized.get(i);
            if (plan.containsKey(FreeTileProfiles.HIDDEN+tile.id())) continue;
            if (!groups.isEmpty() && plan.get(SLOT+tile.id()) instanceof Integer slot && slot>=0 &&
                    slot<GROUPS*3 && plan.containsKey(group(slot/3)) && compatible.test(i) && taken.add(slot)) {
                members.put(tile.id(),new Member(slot,tile.width()*10+tile.height()));
            } else root.add(tile);
        }
        root.addAll(groups);
        List<Tile> fallback=root.size()+members.size()-groups.size()==original.size()?original:
                original.stream().filter(t->!plan.containsKey(FreeTileProfiles.HIDDEN+t.id())).toList();
        List<Tile> restored=layout.restore(root,plan,fallback);
        if (restored==null) return null;
        if (!groups.isEmpty() && restored==fallback) return new FreeTileBoard(fallback,Map.of());
        return new FreeTileBoard(restored,members);
    }

    void writeMembers(Map<String,Integer> plan) {
        members.forEach((id,m)-> {
            plan.put(SLOT+id,m.slot);
            plan.put(FreeTileSizes.SPAN+id,m.span);
        });
    }

    Tile owner(String id) {
        Member m=members.get(id);
        int i=index(m==null?id:m.groupId());
        return i<0?null:tiles.get(i);
    }

    int index(String id) {
        for (int i=0;i<tiles.size();i++) if (tiles.get(i).id().equals(id)) return i;
        return -1;
    }

    String at(int slot) {
        for (var entry : members.entrySet()) if (entry.getValue().slot == slot) return entry.getKey();
        return null;
    }

    static int firstSlot(String groupId) {
        return Integer.parseInt(groupId.substring(GROUP.length()),16)*3;
    }

    FreeTileBoard create(FreeTileLayout layout,int preferred) {
        for (int i=0;i<GROUPS;i++) if (index(group(i))<0)
            return withTiles(layout.insert(tiles,new Tile(group(i),0,2,2),preferred));
        return null;
    }

    FreeTileBoard dissolve(FreeTileLayout layout,String groupId) {
        int i=index(groupId);
        if (i<0 || !groupId.startsWith(GROUP)) return null;
        var outer = new ArrayList<>(tiles);
        int cell = outer.remove(i).cell();
        var next = new FreeTileBoard(outer,members);
        int first = firstSlot(groupId);
        for (int slot=first;slot<first+3;slot++) {
            var id = at(slot);
            if (id == null) continue;
            next = next.release(layout,id,cell);
            if (next == null) return null;
            cell = -1;
        }
        return next;
    }

    FreeTileBoard release(FreeTileLayout layout,String id,int target) {
        Member m=members.get(id);
        if (m==null) return null;
        var outer = layout.insert(tiles,m.standalone(id),target);
        if (outer==null) return null;
        var remaining = new HashMap<>(members);
        remaining.remove(id);
        return new FreeTileBoard(outer,remaining);
    }

    // Compatibility belongs to the bound native holder. The caller must check it
    // before starting a drop. All computations start from the pre-gesture board.
    FreeTileBoard place(FreeTileLayout layout,String id,int slot) {
        if (slot<0 || slot>=GROUPS*3 || id.startsWith(GROUP)) return null;
        int destination=index(group(slot/3));
        if (destination<0) return null;
        Member from = members.get(id);
        int index = index(id);
        if (from==null && index<0) return null;
        if (from!=null && from.slot==slot) return this;
        List<Tile> outer = new ArrayList<>(tiles);
        var rows = new HashMap<>(members);
        int former = -1;
        if (from==null) {
            Tile t=outer.remove(index);
            if (t.width()==4 || t.width()==1 && t.height()!=1) return null;
            former=t.cell();
            from=new Member(-1,t.width()*10+t.height());
        } else rows.remove(id);
        String hit=at(slot);
        if (hit!=null) {
            int start=slot/3*3;
            int space=-1;
            if (from.slot>=start && from.slot<start+3) space=from.slot;
            else for (int row=start;row<start+3;row++) {
                if (at(row)==null && (space<0 || Math.abs(row-slot)<=Math.abs(space-slot))) space=row;
            }
            if (space>=0) {
                int step=Integer.signum(slot-space);
                for (int row=space;row!=slot;row+=step) {
                    String other=at(row+step);
                    if (other!=null) rows.put(other,new Member(row,members.get(other).span));
                }
            } else {
                Member displaced = rows.remove(hit);
                if (from.slot>=0) rows.put(hit,new Member(from.slot,displaced.span));
                else {
                    outer=layout.insert(outer,displaced.standalone(hit),former,tiles.get(destination));
                    if (outer==null) return null;
                }
            }
        }
        rows.put(id,new Member(slot,from.span));
        return new FreeTileBoard(outer,rows);
    }
}
