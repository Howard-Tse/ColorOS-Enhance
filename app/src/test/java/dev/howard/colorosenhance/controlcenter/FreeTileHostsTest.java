package dev.howard.colorosenhance.controlcenter;

import java.util.List;
import java.util.Map;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.FreeTileBoard.Member;
import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.group;
import static org.junit.Assert.*;

public class FreeTileHostsTest {
    private final Tile pair=new Tile("pair",0,2,2);
    private final List<Tile> original=List.of(pair,new Tile("wifi",2,2,1),
            new Tile("bt",6,2,1),new Tile("data",8,1,1),new Tile("torch",9,1,1));
    private final FreeTileBoard board=new FreeTileBoard(
            List.of(new Tile(group(11),0,2,2),pair.at(2),new Tile(group(0),8,2,2),
                    new Tile(group(13),10,2,2)),
            Map.of("wifi",new Member(35,21),"bt",new Member(33,21),
                    "data",new Member(34,11),"torch",new Member(1,11)));

    @Test public void reorderedSparseAndEmptyCardsEachHaveOneFootprint() {
        var hosts=new FreeTileHosts(original,board,"pair");
        assertEquals(board.tiles().size(),hosts.items.size());
        assertEquals(3,hosts.groups.size());
        assertSame(hosts.items.get(1),hosts.sliders);
        assertSame(hosts.sliders,hosts.owner(0));
        assertEquals(0,hosts.sliders.index(0));
        assertFalse(hosts.sliders.group());
        var card=hosts.groups.get(0);
        assertSame(card,hosts.owner(1));
        assertSame(card,hosts.owner(2));
        assertSame(card,hosts.owner(3));
        assertEquals(2,card.index(0));
        assertEquals(3,card.index(1));
        assertEquals(1,card.index(2));
        assertEquals(-1,hosts.groups.get(1).index(0));
        assertEquals(4,hosts.groups.get(1).index(1));
        for (int slot=0;slot<3;slot++) assertEquals(-1,hosts.groups.get(2).index(slot));
        assertEquals(-1,hosts.indexOf("missing"));
        assertEquals(0,hosts.sample(0));
        assertEquals(2,hosts.sample(1));
        assertEquals(3,hosts.sample(2));
        assertEquals(-1,hosts.sample(3));
        assertEquals(-1,hosts.sample(-1));
    }

    @Test public void exchangeReleaseAndCancelNeverReassignTheOriginalIndex() {
        var layout=new FreeTileLayout(16);
        var before=new FreeTileHosts(original,board,null);
        var swap=board.place(layout,"torch",34);
        var preview=new FreeTileHosts(original,swap,null);
        assertNull(preview.sliders);
        assertEquals(4,preview.groups.get(0).index(1));
        assertEquals(3,preview.groups.get(1).index(1));
        var next=new FreeTileHosts(original,swap.release(layout,"data",16),null);
        assertFalse(next.owner(3).group());
        assertEquals(1,next.owner(3).tile.area());
        assertEquals(-1,next.groups.get(1).index(1));
        assertEquals(3,before.groups.get(0).index(1));
        assertEquals(4,before.groups.get(1).index(1));
        assertEquals(3,next.sample(2));
    }

    @Test public void conflictingOrLostMembersCannotBindTwice() {
        var one=List.of(pair);
        var outer=List.of(new Tile(group(0),0,2,2));
        assertThrows(IllegalArgumentException.class,()->new FreeTileHosts(one,
                new FreeTileBoard(outer,Map.of()),null));
        assertThrows(IllegalArgumentException.class,()->new FreeTileHosts(one,
                new FreeTileBoard(List.of(pair,outer.get(0)),Map.of("pair",new Member(0,22))),null));
        assertThrows(IllegalArgumentException.class,()->new FreeTileHosts(one,
                new FreeTileBoard(outer,Map.of("pair",new Member(4,22))),null));
        assertThrows(IllegalArgumentException.class,()->new FreeTileHosts(original.subList(1,3),
                new FreeTileBoard(outer,Map.of("wifi",new Member(1,21),"bt",new Member(1,21))),null));
        assertTrue(new FreeTileHosts(original,null,null).items.isEmpty());
    }
}
