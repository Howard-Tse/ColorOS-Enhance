package dev.howard.colorosenhance.controlcenter;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.ControlCenterMediaTest.*;
import static org.junit.Assert.*;

public class MediaResizePreviewTest {
    record Grid(int columns) { int getGridCol() { return columns; } }
    record Tile(String spec, int left, Span span, List<Span> support) {
        String getTileSpec() { return spec; }
        Span getSize() { return span; }
    }
    static final Grid REAL = new Grid(4);
    static final ControlCenterMedia.Sizes SIZES = new ControlCenterMedia.Sizes(SMALL, LARGE);

    static class Firmware {
        List<Span> getActualSupportSize(int index) { throw new AssertionError(); }
        List<Span> getActualSupportSize(List<Tile> tiles, Tile target, Grid grid) {
            assertSame(tiles.get(tiles.indexOf(target)), target);
            boolean[] used = new boolean[2];
            for (Tile tile : tiles) {
                for (int i = tile.left; i < tile.left + tile.span.col(); i++) used[i] = true;
            }
            int free = 0;
            // The real crash was a four-column scan of this two-column occupancy map.
            for (int i = 0; i < grid.columns; i++) if (!used[i]) free++;
            List<Span> allowed = new ArrayList<>();
            for (Span size : target.support) {
                if (target.left + size.col() <= grid.columns && size.col() <= target.span.col() + free)
                    allowed.add(size);
            }
            return allowed;
        }
        static Grid mergeTwoCols(Grid grid) { return new Grid(grid.columns / 2); }
        static Span mergeTwoCols(Span span) { return new Span(span.col()/2, span.row()); }
        static List<Tile> mergeTwoCols(List<Tile> tiles) {
            return tiles.stream().map(t -> new Tile(t.spec, t.left/2, mergeTwoCols(t.span),
                    t.support.stream().map(Firmware::mergeTwoCols).toList())).toList();
        }
    }

    private static Tile media(int left, Span size) {
        return new Tile("innerFake_media", left, size, List.of(SMALL, LARGE));
    }

    private static MediaResizePreview adapter() throws Exception {
        return new MediaResizePreview(Firmware.class, Firmware.class, Firmware.class,
                Tile.class, Grid.class, Span.class);
    }

    private static List<?> check(List<Tile> tiles, Tile target) throws Exception {
        var adapter = adapter();
        assertTrue(adapter.isMedia(target));
        return adapter.allowed(tiles, target, REAL, SIZES, args -> {
            assertEquals(new Grid(2), args[2]);
            assertSame(((List<?>) args[0]).get(tiles.indexOf(target)), args[1]);
            return adapter.preview.invoke(new Firmware(), args);
        }, error -> { throw new AssertionError(error); });
    }

    @Test public void reproducesCrashAndConvertsPreviewWithoutChangingSavedData() throws Exception {
        Tile media = media(0, SMALL);
        List<Tile> original = List.of(media);
        assertThrows(ArrayIndexOutOfBoundsException.class,
                () -> new Firmware().getActualSupportSize(original, media, REAL));
        assertEquals(List.of(SMALL, LARGE), check(original, media));
        assertSame(media, original.get(0));
        assertEquals(SMALL, media.span);
        assertEquals(List.of(SMALL, LARGE), media.support);
    }

    @Test public void shrinkUsesTwoMergedColumnsAndReturnsRealSizes() throws Exception {
        Tile wide = media(0, LARGE);
        assertEquals(List.of(SMALL, LARGE), check(List.of(wide), wide));
    }

    @Test public void rightEdgeAndOccupiedColumnsRemainBlocked() throws Exception {
        Tile left = media(0, SMALL), right = media(2, SMALL);
        Tile neighbor = new Tile("wifi", 2, SMALL, List.of(SMALL));
        assertFalse(adapter().isMedia(neighbor));
        assertEquals(List.of(SMALL), check(List.of(right), right));
        assertEquals(List.of(SMALL), check(List.of(neighbor, left), left));
    }

    @Test public void invalidGridOrMissingTileDoesNotQueryOrEnableExpansion() throws Exception {
        var preview = adapter();
        Tile small = media(0, SMALL);
        MediaResizePreview.Query forbidden = args -> { throw new AssertionError(); };
        for (Grid grid : List.of(new Grid(2),new Grid(6),REAL)) {
            List<Tile> list = grid == REAL ? List.of() : List.of(small);
            assertEquals(List.of(SMALL), preview.allowed(list, small, grid, SIZES, forbidden,
                    error -> { throw new AssertionError(error); }));
        }
    }

    @Test public void failedPreviewPreservesCurrentSizeAndNeverRetriesWithRealGrid() throws Exception {
        Tile wide = media(0,LARGE);
        List<Throwable> errors = new ArrayList<>();
        List<Object> calls = new ArrayList<>();
        assertEquals(List.of(LARGE), adapter().allowed(List.of(wide), wide, REAL, SIZES, args -> {
            calls.add(args[2]);
            throw new ArrayIndexOutOfBoundsException();
        }, errors::add));
        assertEquals(List.of(new Grid(2)), calls);
        assertEquals(1, errors.size());
    }

    @Test public void missingConverterDisablesAdapterBeforeHooks() {
        assertThrows(NoSuchMethodException.class, () -> new MediaResizePreview(
                Firmware.class, Firmware.class, Object.class, Tile.class, Grid.class, Span.class));
    }
}
