package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.FreeTileResize.choose;
import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;
import static org.junit.Assert.*;

public class FreeTileEditingTest {
    private final FreeTileLayout layout = new FreeTileLayout(160);
    private final List<Integer> ordinary = List.of(11,21,22);

    @Test public void cornerUsesBothAxesHysteresisAndRealSpansOnly() {
        assertEquals(11,choose(ordinary,11,11,0,.42f,0));
        assertEquals(21,choose(ordinary,11,11,0,.6f,0));
        assertEquals(21,choose(ordinary,11,21,0,.32f,0));
        assertEquals(11,choose(ordinary,11,21,0,.22f,0));
        assertEquals(21,choose(ordinary,11,11,3,-.7f,0));
        assertEquals(22,choose(ordinary,11,11,0,.2f,.7f));
        assertEquals(22,choose(ordinary,21,21,2,0,.7f));
        assertEquals(21,choose(ordinary,22,22,0,0,-.6f));
        assertEquals(11,choose(ordinary,22,22,0,-.6f,-.6f));
        assertEquals(11,choose(ordinary,21,21,1,-.6f,0));
        assertEquals(21,choose(List.of(11,21),21,21,2,0,.7f));
        assertEquals(22,choose(List.of(22),22,22,2,1,1));
        for (int h : List.of(1,2)) {
            int compact = 20+h, wide = 40+h;
            var spans = List.of(compact,wide);
            assertEquals(wide,choose(spans,compact,compact,0,.6f,0));
            assertEquals(wide,choose(spans,compact,compact,2,-.6f,0));
            assertEquals(compact,choose(spans,compact,wide,2,.12f,0));
            assertEquals(compact,choose(spans,wide,wide,0,-.7f,0));
            assertEquals(wide,choose(spans,wide,compact,0,0,0));
        }
    }

    @Test public void shrinkDoesNotFillHolesBeyondTheContiguousRun() {
        var start = List.of(new Tile("a",0,2,1),new Tile("b",2,1,1),new Tile("c",8,1,1));
        var small = layout.resize(start,0,1,1);
        assertEquals(1,small.get(1).cell());
        assertEquals(8,small.get(2).cell());
        assertEquals(start,layout.resize(small,0,2,1));
    }

    @Test public void cardCanGrowIntoOccupiedRowsAndOnlyTheIntersectingWidgetMoves() {
        var base = List.of(new Tile("a",2,2,2),new Tile("b",0,2,2),new Tile("c",8,4,1),
                new Tile("d",12,1,1),new Tile("e",13,1,1),new Tile("f",25,1,1));
        var result = layout.resize(base,0,4,2);
        assertTrue(layout.valid(result));
        assertEquals(new Tile("a",0,4,2), result.get(0));
        assertEquals(12,result.get(1).cell());
        assertEquals(base.get(2),result.get(2));
        assertEquals(14,result.get(3).cell());
        assertEquals(15,result.get(4).cell());
        assertEquals(base.get(5),result.get(5));
        assertSame(base,layout.resize(base,0,2,2));
    }

    @Test public void dragPreservesVisualOrderAndStopsAtIntentionalWhitespace() {
        var base = List.of(new Tile("a",0,1,1),new Tile("b",5,1,1),new Tile("c",4,1,1),
                new Tile("d",3,1,1),new Tile("e",2,1,1));
        var moved = layout.move(base,0,5);
        assertEquals(List.of(5,4,3,2,1),moved.stream().map(Tile::cell).toList());
        assertSame(base,layout.move(base,0,0));
    }

    @Test public void eachGestureStaysLocalUntilExitAndAnExternalResetWins() {
        var draft = new FreeTileDraft();
        var initial = Map.of("a",2,"b",3);
        var moved = Map.of("a",3,"b",2);
        var sized = Map.of("a",2,"b",4,FreeTileSizes.SPAN+"a",21);
        draft.stage(initial,moved);
        assertEquals(moved,draft.read(initial));
        draft.stage(initial,sized);
        assertEquals(sized,draft.read(Map.of("a",2,"b",3,"@pending_base","v1")));
        assertEquals(sized,draft.finish(initial));
        assertNull(draft.finish(initial));
        draft.stage(initial,sized);
        assertNull(draft.finish(Map.of()));
        draft.stage(initial,moved);
        draft.discard();
        assertEquals(initial,draft.read(initial));
        assertNull(draft.finish(initial));
    }

    @Test public void rejectUnsupportedClippedOrOverlappingSpans() {
        var values = Map.of("a",0,"b",8,"c",12,FreeTileSizes.SPAN+"a",22,
                FreeTileSizes.SPAN+"b",41,FreeTileGrid.WIDTH+"c",4);
        assertEquals(values,decode(encode(values)));
        for (String bad : List.of("v1|a=0|sa=22","v2|sa=21","v2|a=3|sa=21",
                "v2|a=1|sa=12","v2|a=1|sa=42","v2|a=0|sa=22|ma=2","v2|a=0|sa=22|b=5",
                "v2|a=0|sa=22|b=4|sb=21","v2|a=0|sa=11|sa=21","v2|a=640|sa=22"))
            assertFalse(bad,valid(bad));
    }

    @Test public void mixedGesturesReopenWithTheSamePhysicalFootprints() {
        var random = new Random(20261217);
        var current = new ArrayList<Tile>();
        for (int i=0;i<34;i++) current.add(new Tile(Integer.toHexString(i),i,1,1));
        for (int step=0;step<1200;step++) {
            int index=random.nextInt(current.size());
            Tile origin = current.get(index);
            int code=ordinary.get(random.nextInt(ordinary.size()));
            var preview = random.nextBoolean() ? layout.resize(current,index,code/10,code%10)
                    : layout.move(current,index,layout.target(origin,random.nextInt(4),random.nextInt(18)));
            assertNotNull(preview);
            assertTrue(layout.valid(preview));
            assertEquals(origin,current.get(index));
            assertSame(current,layout.resize(current,index,origin.width(),origin.height()));
            var snapshot = new HashMap<String,Integer>();
            for (Tile t : preview) {
                snapshot.put(t.id(),t.cell());
                if (t.area()!=1) snapshot.put(FreeTileSizes.SPAN+t.id(),FreeTileSizes.code(t.width(),t.height()));
            }
            var data = decode(encode(snapshot));
            assertEquals(snapshot,data);
            var defaults = new ArrayList<Tile>();
            var shaped = new ArrayList<Tile>();
            for (int i=0;i<preview.size();i++) {
                String id=Integer.toHexString(i);
                int restored=data.getOrDefault(FreeTileSizes.SPAN+id,11);
                defaults.add(new Tile(id,i,1,1));
                shaped.add(new Tile(id,i,restored/10,restored%10));
            }
            assertEquals(preview,layout.restore(shaped,data,defaults));
            current=new ArrayList<>(preview);
        }
    }
}
