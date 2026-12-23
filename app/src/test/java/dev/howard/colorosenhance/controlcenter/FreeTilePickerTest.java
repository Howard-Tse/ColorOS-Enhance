package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.FreeTileRoom.Slot;
import static org.junit.Assert.*;

public class FreeTilePickerTest {
    private final FreeTileLayout layout=new FreeTileLayout(161);

    @Test public void fourColumnDeviceCardEvictsOnlyTheAdjacentOrdinaryIcon() {
        var slots=List.of(new Slot(0,0,1,1,"wifi"),new Slot(1,0,1,1,"bt"),
                new Slot(0,1,1,2,null),new Slot(1,1,1,2,null),new Slot(1,3,1,1,"mode"));
        assertEquals(List.of("mode"),FreeTileRoom.plan(slots,2,1,25));
        assertEquals(List.of(),FreeTileRoom.plan(slots,1,1,50));
        assertNull(FreeTileRoom.plan(slots,2,1,50));
        assertNull(FreeTileRoom.plan(slots,1,2,25));
        assertNull(FreeTileRoom.plan(slots,3,1,25));
    }

    @Test public void aFullNativeAreaCanReleaseTwoOrdinarySlotsForMedia() {
        var slots=List.of(new Slot(0,0,1,1,"a"),new Slot(1,0,1,2,null),
                new Slot(0,1,1,1,"b"),new Slot(0,2,2,1,null),new Slot(0,3,2,1,null));
        assertEquals(List.of("a","b"),FreeTileRoom.plan(slots,1,2,48));
        assertNull(FreeTileRoom.plan(slots,1,2,49));
        assertNull(FreeTileRoom.plan(slots,2,1,10));
    }

    @Test public void headerFindsFirstCompleteHoleAndSpecificSlotPushesOccupiedNeighbours() {
        var base=List.of(new Tile("a",0,1,1),new Tile("b",2,1,1),new Tile("c",3,1,1),
                new Tile("d",4,1,1),new Tile("e",11,1,1));
        assertEquals(1,layout.insert(base,new Tile("f",0,1,1),-1).get(5).cell());
        var card=new Tile("f",0,2,2);
        var fromHeader=layout.insert(base,card,-1);
        assertEquals(5,fromHeader.get(5).cell());
        assertEquals(base,fromHeader.subList(0,5));
        var inserted=layout.insert(base,card,1);
        assertEquals(1,inserted.get(5).cell());
        assertEquals(3,inserted.get(1).cell());
        assertEquals(4,inserted.get(2).cell());
        assertEquals(7,inserted.get(3).cell());
        assertEquals(11,inserted.get(4).cell());
        assertTrue(layout.valid(inserted));
        assertNull(layout.insert(base,base.get(1),12));
        assertNull(new FreeTileLayout(1).insert(List.of(new Tile("a",0,4,1)),card,-1));
    }

    @Test public void multipleSelectionsFollowTapOrderRegardlessOfAdapterOrder() {
        var a=new Tile("a",0,1,1);
        var b=new Tile("b",8,2,1);
        var c=new Tile("c",2,1,1);
        var added=new java.util.LinkedHashMap<String,Integer>();
        added.put("e",11);
        added.put("d",-1);
        var after=FreeTileChanges.merge(layout,List.of(a,b,c),
                List.of(new Tile("d",0,1,1),b.at(2),a.at(1),new Tile("e",4,2,2)),added);
        assertEquals(List.of(new Tile("d",1,1,1),b,a,new Tile("e",10,2,2)),after);
        assertTrue(layout.valid(after));
    }

    @Test public void allVacantCellsAcceptAnyNativeShapeAndNeverLoseAnotherTile() {
        var base=new ArrayList<Tile>();
        for (int c=0;c<28;c++) if (c%3!=0) base.add(new Tile(""+c,c,1,1));
        for (int span:new int[]{11,21,22,41,42}) for (int c=0;c<=30;c+=3) {
            var inserted=layout.insert(base,new Tile("extra",0,span/10,span%10),c);
            assertTrue(layout.valid(inserted));
            assertEquals(base.size()+1,inserted.size());
            for (int i=0;i<base.size();i++) assertEquals(base.get(i).id(),inserted.get(i).id());
            var card=inserted.get(base.size());
            assertEquals(c/4,card.cell()/4);
            assertTrue(card.cell()<=c && c<card.cell()+card.width());
        }
    }
}
