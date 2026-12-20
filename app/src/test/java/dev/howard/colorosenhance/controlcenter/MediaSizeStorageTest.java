package dev.howard.colorosenhance.controlcenter;

import java.util.List;
import org.junit.Test;

import static dev.howard.colorosenhance.controlcenter.ControlCenterMediaTest.*;
import static org.junit.Assert.*;

public class MediaSizeStorageTest {
    record Loc(int page, int col, int row) {
        int getPageIndex() { return page; }
        int getStartCol() { return col; }
        int getStartRow() { return row; }
    }

    static final class Tile {
        final int user;
        final String spec;
        final Loc loc;
        final String info;
        Span span;
        Tile(int user, String spec, Loc loc, Span span, String info) {
            this.user=user; this.spec=spec; this.loc=loc; this.span=span; this.info=info;
        }
        int getUserId() { return user; }
        String getTileSpec() { return spec; }
        Loc getTileLoc() { return loc; }
        Span getTileSize() { return span; }
        void setTileSize(Span value) { span=value; }
        String getExpandInfo() { return "first"; }
        String getExpandInfoTwo() { return "second"; }
        String getExpandInfoThree() { return info; }
        Tile copy(int user, String spec, Loc loc, Span span, String a, String b, String c) {
            assertEquals("first", a);
            assertEquals("second", b);
            return new Tile(user, spec, loc, span, c);
        }
    }

    static class Repository {
        void fillCache(int user, List<Tile> rows) {}
        Object setTilesByTransaction(int user, List<Tile> rows, Object continuation) { return null; }
    }

    static MediaSizeStorage adapter() throws Exception {
        return new MediaSizeStorage(Tile.class, Repository.class, Repository.class, Object.class, Span.class);
    }
    static Tile wide() { return new Tile(0, "innerFake_media", new Loc(0,0,1), LARGE, null); }

    @Test public void resumedTransactionLeavesNullListUntouched() throws Exception {
        var storage = adapter();
        assertNull(storage.encode(0, null, false));
        assertNull(storage.encode(0, null, true));
    }

    @Test public void storedLayoutIsSafeWithoutModuleAndRestoresWhenFree() throws Exception {
        var storage = adapter();
        Tile media=wide(), above=new Tile(0, "wifi", new Loc(0,2,0), new Span(2,1), null);
        var rows = List.of(above,media);
        List<?> saved=storage.encode(0, rows, true);
        assertSame(above, saved.get(0));
        assertSame(LARGE, media.span);
        Tile stored=(Tile) saved.get(1);
        assertEquals(SMALL, stored.span);
        assertNotNull(stored.info);
        assertEquals(media.loc, stored.loc);
        storage.restore(0, saved);
        assertEquals(LARGE, stored.span);
        stored.setTileSize(SMALL);
        Tile shrunk=(Tile) storage.encode(0, saved, true).get(1);
        assertNull(shrunk.info);
        storage.restore(0, List.of(shrunk));
        assertEquals(SMALL, shrunk.span);
    }

    @Test public void rejectCollisionsWrongUserAndRelocatedMedia() throws Exception {
        var storage=adapter();
        Tile tagged=(Tile) storage.encode(0, List.of(wide()), true).get(0);
        storage.restore(0, List.of(tagged,new Tile(0,"wifi",new Loc(0,2,2),SMALL,null)));
        assertEquals(SMALL, tagged.span);
        storage.restore(10, List.of(tagged));
        assertEquals(SMALL, tagged.span);
        Tile moved=new Tile(0,tagged.spec,new Loc(0,2,0),SMALL,tagged.info);
        storage.restore(0, List.of(moved));
        assertEquals(SMALL, moved.span);
        storage.restore(0, List.of(tagged,new Tile(0,"wifi",new Loc(1,2,2),SMALL,null)));
        assertEquals(LARGE, tagged.span);
    }

    @Test public void nativeLayoutsAndOemMetadataArePreserved() throws Exception {
        var storage=adapter();
        List<Tile> rows=List.of(wide());
        assertSame(rows,storage.encode(0, rows, false));
        assertSame(rows,storage.encode(10, rows, true));
        Tile foreign=new Tile(0,"innerFake_media",wide().loc,LARGE,"vendor");
        Tile safe=(Tile) storage.encode(0, List.of(foreign), true).get(0);
        assertEquals("vendor", safe.info);
        assertEquals(SMALL, safe.span);
        storage.restore(0, List.of(safe));
        assertEquals(SMALL, safe.span);
    }
}
