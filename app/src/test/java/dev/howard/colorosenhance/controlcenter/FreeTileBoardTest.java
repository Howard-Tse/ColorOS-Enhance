package dev.howard.colorosenhance.controlcenter;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;
import static org.junit.Assert.*;

public class FreeTileBoardTest {
    private final FreeTileLayout layout=new FreeTileLayout(24);
    private final FreeTileBoard initial=new FreeTileBoard(List.of(new Tile("a",0,1,1),
            new Tile("b",1,2,1),new Tile("c",4,2,2),new Tile("d",6,1,1),
            new Tile("e",7,1,1),new Tile("f",10,2,1)),Map.of());

    private void check(FreeTileBoard board) {
        assertTrue(layout.valid(board.tiles()));
        var ids=new HashSet<String>();
        var slots=new HashSet<Integer>();
        for (Tile t:board.tiles()) if (!t.id().startsWith(GROUP)) assertTrue(ids.add(t.id()));
        board.members().forEach((id,m)-> {
            assertTrue(ids.add(id));
            assertTrue(slots.add(m.slot()));
            assertTrue(board.index(m.groupId())>=0);
            assertEquals(initial.tiles().get(initial.index(id)).at(0),m.standalone(id));
        });
        assertEquals(6,ids.size());
    }

    @Test public void pickerReservesRowsUntilTheirNativeHoldersArrive() {
        var board=initial.create(layout,-1).create(layout,-1).place(layout,"a",1);
        var pending=new FreeTileChanges();
        assertEquals(-1,pending.available(board,2,"a"));
        assertEquals(2,pending.available(board,2,"b"));
        pending.reserve("b",2);
        assertEquals(-1,pending.available(board,2,"b"));
        assertEquals(0,pending.available(board,2,"c"));
        pending.reserve("c",0);
        assertEquals(-1,pending.available(board,2,"d"));
        assertEquals(4,pending.available(board,4,"d"));
        pending.reset();
        assertEquals(2,pending.available(board,2,"b"));
        assertEquals(-1,pending.available(board,6,"b"));
    }

    @Test public void slotOrderAndFullSwapArePreviewOnlyUntilCommitted() {
        var empty=initial.create(layout,0);
        var group=empty.place(layout,"a",0).place(layout,"b",0).place(layout,"c",1);
        assertEquals("b",group.at(0));
        assertEquals("c",group.at(1));
        assertEquals("a",group.at(2));
        var reordered=group.place(layout,"a",0);
        assertEquals("a",reordered.at(0));
        assertEquals("b",reordered.at(1));
        assertEquals("c",reordered.at(2));
        var swapped=group.place(layout,"d",1);
        assertEquals("d",swapped.at(1));
        assertTrue(swapped.index("c")>=0);
        assertEquals("c",group.at(1));
        assertTrue(empty.members().isEmpty());
        for (var board:List.of(empty,group,reordered,swapped)) check(board);
    }

    @Test public void ejectAndDissolveKeepOriginalSizesAndForbidNesting() {
        var group=initial.create(layout,-1).create(layout,-1).place(layout,"b",1).place(layout,"c",2);
        assertNull(group.place(layout,group(0),3));
        assertNull(group.place(layout,"d",6));
        var released=group.release(layout,"c",0);
        assertEquals(new Tile("c",0,2,2),released.tiles().get(released.index("c")));
        var dissolved=released.dissolve(layout,group(0));
        assertEquals(-1,dissolved.index(group(0)));
        assertTrue(dissolved.members().isEmpty());
        check(dissolved);
    }

    @Test public void fullCardStaysPutWhenTheDisplacedTileIsWiderThanTheSourceCell() {
        var card=new Tile(group(0),1,2,2);
        var board=new FreeTileBoard(List.of(new Tile("a",0,1,1),card),
                Map.of("b",new FreeTileBoard.Member(0,21),"c",new FreeTileBoard.Member(1,22),
                        "d",new FreeTileBoard.Member(2,11)));
        for (int slot=0;slot<3;slot++) {
            var next=board.place(layout,"a",slot);
            assertEquals(card,next.owner("a"));
            assertEquals("a",next.at(slot));
            String removed=board.at(slot);
            Tile restored=next.owner(removed);
            assertEquals(board.members().get(removed).standalone(removed),restored.at(0));
            if (slot==2) assertEquals(0,restored.cell());
            assertTrue(layout.valid(next.tiles()));
        }
    }

    @Test public void rearrangementsAcrossCardsPreserveEveryIdentity() {
        var random=new Random(1343);
        var board=initial.create(layout,4).create(layout,2);
        for(int i=0;i<800;i++){
            String id=initial.tiles().get(random.nextInt(6)).id();
            var next=random.nextInt(4)==0 && board.members().containsKey(id)
                    ?board.release(layout,id,random.nextInt(25)):board.place(layout,id,random.nextInt(6));
            assertNotNull(next);
            check(next);
            var member=next.members().get(id);
            if (member!=null) assertEquals(board.owner(member.groupId()),next.owner(id));
            board=next;
        }
        check(board.dissolve(layout,group(0)).dissolve(layout,group(1)));
    }
}
