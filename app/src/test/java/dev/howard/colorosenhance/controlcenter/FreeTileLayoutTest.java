package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static org.junit.Assert.*;

public class FreeTileLayoutTest {
    private static List<Tile> withSliders(int count) {
        var result = new ArrayList<>(List.of(new Tile("media", 0, 2, 2),
                new Tile("sliders", 2, 2, 2), new Tile("devices", 8, 4, 1)));
        result.addAll(nativeLayout(count).subList(3, count + 3));
        return result;
    }

    @Test public void lowerResizeShiftsFollowingIconsInReadingOrderAndShrinksBack() {
        var normal = new FreeTileLayout(3 + Math.max(7, (25 + 3) / 4));
        var wide = new FreeTileLayout(3 + Math.max(8, (29 + 3) / 4));
        var moved = normal.move(withSliders(25), 0, 12);
        var resized = wide.resize(moved, 0, 4, 2);
        assertTrue(wide.valid(resized));
        assertEquals(new Tile("media", 12, 4, 2), resized.get(0));
        assertEquals(moved.subList(1, 3), resized.subList(1, 3));
        assertEquals(20, resized.get(5).cell());
        assertEquals(21, resized.get(6).cell());
        assertEquals(40, resized.get(27).cell());
        assertEquals(moved, wide.resize(resized, 0, 2, 2));
        assertNull(normal.resize(moved, 0, 4, 2));
        assertNull(wide.resize(moved, 3, 3, 2));
    }

    @Test public void lowerRightOrMiddleCardUsesWholeRowAndDisplacesWithoutLosingTiles() {
        for (int count = 12; count <= 41; count++) {
            var normal = new FreeTileLayout(3 + Math.max(3, (count + 3) / 4));
            var wide = new FreeTileLayout(3 + Math.max(3, (count + 4 + 3) / 4));
            for (int column = 0; column <= 2; column++) {
                var moved = normal.move(withSliders(count), 0, 12 + column);
                var result = wide.resize(moved, 0, 4, 2);
                assertTrue(wide.valid(result));
                assertEquals(new Tile("media", 12, 4, 2), result.get(0));
                assertEquals(moved.size(), result.size());
                for (int i = 1; i < moved.size(); i++) assertEquals(moved.get(i).id(), result.get(i).id());
                assertTrue(normal.valid(wide.resize(result, 0, 2, 2)));
            }
        }
    }

    @Test public void dragScrollRunsAtEdgesOnlyAndCapsDelayedFrames() {
        assertEquals(0, FreeTilePanel.edgeScroll(540, 1000, 100, 16));
        assertEquals(0, FreeTilePanel.edgeScroll(900, 1000, 100, 16));
        assertTrue(FreeTilePanel.edgeScroll(950, 1000, 100, 16) > 0);
        assertEquals(-FreeTilePanel.edgeScroll(1000, 1000, 100, 16), FreeTilePanel.edgeScroll(0, 1000, 100, 16));
        assertEquals(FreeTilePanel.edgeScroll(990, 1000, 100, 32), FreeTilePanel.edgeScroll(990, 1000, 100, 780));
    }
    private static List<Tile> nativeLayout(int icons) {
        var items = new ArrayList<Tile>();
        items.add(new Tile("wifi", 0, 2, 1));
        items.add(new Tile("bt", 2, 2, 1));
        items.add(new Tile("media", 4, 4, 2));
        for (int i = 0; i < icons; i++) items.add(new Tile("small" + i, 12 + i, 1, 1));
        return List.copyOf(items);
    }

    @Test public void bothSwitchesEnableFollowInEitherOrientation() {
        for (boolean master : List.of(true, false)) for (boolean enabled : List.of(true, false)) {
            var config = ControlCenterConfig.from(Map.of("enabled", master, "free_edit", enabled));
            assertEquals(master && enabled, config.freeTiles(false));
            assertEquals(master && enabled,config.freeTiles(true));
            assertEquals(master && enabled, config.vertical(false));
            assertEquals(master && enabled,config.vertical(true));
            assertFalse(config.wideMedia());
        }
        assertFalse(ControlCenterConfig.from(Map.of("enabled", true)).freeTiles(false));
    }

    @Test public void wideCardAndEightIconsExchangeInReadingOrderAndReverseExactly() {
        var layout = new FreeTileLayout(3 + Math.max(4, (25 + 3) / 4));
        var base = nativeLayout(25);
        var moved = layout.move(base, 2, 16);
        assertTrue(layout.valid(moved));
        assertEquals(new Tile("media", 16, 4, 2), moved.get(2));
        for (int i = 0; i < 8; i++) assertEquals(i + 4, moved.get(i + 7).cell());
        assertEquals(base, layout.move(moved, 2, 4));
        assertEquals(nativeLayout(25), base);
    }

    @Test public void oneCellCanOccupyEitherHalfOfFormerDoubleSlot() {
        var layout = new FreeTileLayout(3 + Math.max(4, (16 + 3) / 4));
        var moved = layout.move(nativeLayout(16), 3, 1);
        assertTrue(layout.valid(moved));
        assertEquals(new Tile("small0", 1, 1, 1), moved.get(3));
        assertEquals(new Tile("wifi", 12, 2, 1), moved.get(0));
        assertEquals(0, moved.get(4).cell());
        assertEquals(2, moved.get(1).cell());
    }

    @Test public void mediaBrightnessAndDeviceKeepTheirOriginalSpans() {
        var nativeTiles = new ArrayList<>(List.of(new Tile("media", 0, 2, 2),
                new Tile("brightness", 2, 2, 2), new Tile("device", 8, 4, 1)));
        nativeTiles.addAll(nativeLayout(12).subList(3, 15));
        var layout = new FreeTileLayout(3 + Math.max(3, (12 + 3) / 4));
        for (int index = 0; index < 3; index++) {
            var moved = layout.move(nativeTiles, index, 12);
            assertTrue(layout.valid(moved));
            assertEquals(nativeTiles.get(index).at(12), moved.get(index));
            assertEquals(nativeTiles, layout.move(moved, index, nativeTiles.get(index).cell()));
        }
    }

    @Test public void fullCardCanStraddleBothFormerBreaksButNeverWrapScreenEdges() {
        var layout = new FreeTileLayout(3 + Math.max(3, (13 + 3) / 4));
        var base = nativeLayout(13);
        for (int at : new int[]{-1, 1, 13, 24, 28, Integer.MAX_VALUE}) assertNull(layout.move(base, 2, at));
        assertEquals(20, layout.target(base.get(2), 3, 5));
        assertEquals(20, layout.target(base.get(2), 0, 6));
        assertEquals(8, layout.target(base.get(2), 1, 2));
        for (int at : new int[]{8,20}) assertEquals(at, layout.move(base, 2, at).get(2).cell());
        assertSame(base, layout.move(base, 2, 4));
        assertNull(layout.move(base, -1, 0));
        assertNull(layout.move(base, base.size(), 0));
    }

    @Test public void restoreFollowsIdsWhenAdapterOrderChangesAndIgnoresStaleEntries() {
        var layout = new FreeTileLayout(3 + Math.max(5, (16 + 3) / 4));
        var base = nativeLayout(16);
        var moved = layout.move(base, 2, 20);
        var positions = new HashMap<String, Object>();
        for (Tile tile : moved) positions.put(tile.id(), tile.cell());
        var shuffled = new ArrayList<>(base);
        Collections.reverse(shuffled);
        positions.put("removed", 1);
        var restored = layout.restore(shuffled, positions);
        assertTrue(layout.valid(restored));
        for (var tile : restored) assertEquals(positions.get(tile.id()), tile.cell());
        positions.put("bt", "corrupt");
        positions.put("wifi", Integer.MAX_VALUE);
        positions.put("media", -1);
        positions.put("small0", 2);
        assertTrue(layout.valid(layout.restore(base, positions)));
    }

    @Test public void unexpectedNativeGeometryIsRejectedBeforeProjection() {
        var layout = new FreeTileLayout(3 + Math.max(5, (16 + 3) / 4));
        var wifi = new Tile("wifi", 0, 2, 1);
        for (Tile invalid : List.of(new Tile("wifi", 4, 1, 1), new Tile("bt", 1, 2, 1),
                new Tile("bt", 3, 2, 1), new Tile("bt", 4, 0, 1), new Tile("bt", 4, 3, 1),
                new Tile("bt", 4, 1, 0), new Tile("bt", -1, 1, 1), new Tile("", 4, 1, 1)))
            assertNull(layout.restore(List.of(wifi, invalid), Map.of()));
    }

    @Test public void randomizedMovesNeverChangeContentOrOverlap() {
        var random = new Random(601);
        for (int pageRows = 2; pageRows <= 7; pageRows++) {
            var layout = new FreeTileLayout(3 + Math.max(pageRows, (27 + 3) / 4));
            var start = nativeLayout(27);
            var current = start;
            for (int count = 0; count < 300; count++) {
                int i = random.nextInt(start.size());
                int target = layout.target(current.get(i), random.nextInt(4), random.nextInt(10));
                var moved = layout.move(current, i, target);
                if (moved == null) continue;
                assertEquals(target, moved.get(i).cell());
                assertTrue(layout.valid(moved));
                assertEquals(start.size(), moved.size());
                for (int n = 0; n < moved.size(); n++) assertEquals(start.get(n).at(moved.get(n).cell()), moved.get(n));
                current = moved;
            }
        }
    }
}
