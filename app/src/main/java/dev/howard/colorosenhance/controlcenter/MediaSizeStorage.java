package dev.howard.colorosenhance.controlcenter;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** A stock process must never try to inflate a known-broken 4x2 XML after the module is removed. */
final class MediaSizeStorage {
    private static final String DATA = "com.oplus.systemui.plugins.qs.customize.data.";
    private static final String MARKER = "colorosenhance:media:4x2:v1";
    private final Method spec, size, location, user, first, second, third, copy, setSize;
    private final Method page, x, y, width, height;
    private final Object small, large;
    final Method write, load;

    MediaSizeStorage(ClassLoader loader, Class<?> span) throws ReflectiveOperationException {
        this(Class.forName(DATA + "model.SepTileEntity", false, loader),
                Class.forName(DATA + "model.SepTileEntityCache", false, loader),
                Class.forName(DATA + "repo.SepEditDBTileRepository", false, loader),
                Class.forName("kotlin.coroutines.Continuation", false, loader), span);
    }

    MediaSizeStorage(Class<?> entity, Class<?> cache, Class<?> repo, Class<?> continuation, Class<?> span)
            throws ReflectiveOperationException {
        write = method(repo, "setTilesByTransaction", int.class, List.class, continuation);
        load = method(cache, "fillCache", int.class, List.class);
        spec = method(entity, "getTileSpec");
        size = method(entity, "getTileSize");
        location = method(entity, "getTileLoc");
        user = method(entity, "getUserId");
        first = method(entity, "getExpandInfo");
        second = method(entity, "getExpandInfoTwo");
        third = method(entity, "getExpandInfoThree");
        Class<?> loc = location.getReturnType();
        copy = method(entity, "copy", int.class, String.class, loc, span, String.class, String.class, String.class);
        setSize = method(entity, "setTileSize", span);
        page = method(loc, "getPageIndex");
        x = method(loc, "getStartCol");
        y = method(loc, "getStartRow");
        width = method(span, "getColSpan");
        height = method(span, "getRowSpan");
        if (copy.getReturnType() != entity || size.getReturnType() != span || third.getReturnType() != String.class
                || write.getReturnType() != Object.class || load.getReturnType() != void.class)
            throw new NoSuchMethodException("QS media storage");
        var constructor = span.getDeclaredConstructor(int.class, int.class);
        small = constructor.newInstance(2, 2);
        large = constructor.newInstance(4, 2);
    }

    private boolean media(Object entity, int userId) {
        return "innerFake_media".equals(call(spec, entity)) && (int) call(user, entity) == userId;
    }

    // Copy just the media row at the persistence boundary. The running grid still occupies four columns.
    List<?> encode(int userId, List<?> rows, boolean repaired) {
        // A resumed Kotlin transaction re-enters with (0, null, continuation).
        // Its original rows are already held by the continuation.
        if (rows == null) return null;
        for (int i = 0; i < rows.size(); i++) {
            Object row = rows.get(i);
            if (!media(row, userId)) continue;
            Object extra = call(third, row);
            boolean tagged = MARKER.equals(extra);
            boolean wide = large.equals(call(size, row));
            if (!tagged && !(repaired && wide)) return rows;
            // Never overwrite OEM metadata. If the extension slot is in use, only save the safe size.
            Object marker = tagged || extra == null ? (wide ? MARKER : null) : extra;
            Object replacement = call(copy, row, userId, call(spec, row), call(location, row),
                    wide ? small : call(size, row), call(first, row), call(second, row), marker);
            var result = new ArrayList<Object>(rows);
            result.set(i, replacement);
            return result;
        }
        return rows;
    }

    // fillCache runs before the repository converts these entities into live TileConfigs.
    void restore(int userId, List<?> rows) {
        for (Object row : rows) {
            if (!media(row, userId) || !MARKER.equals(call(third, row)) || !small.equals(call(size, row))) continue;
            Object anchor = call(location, row);
            int top = (int) call(y, anchor), index = (int) call(page, anchor);
            if (index < 0 || top < 0 || (int) call(x, anchor) != 0) return;
            for (Object other : rows) {
                if (other == row) continue;
                Object loc = call(location, other);
                if ((int) call(page, loc) != index || (int) call(x, loc) < 0) continue;
                int start = (int) call(y, loc);
                Object span = call(size, other);
                if (start >= 0 && start < top + 2 && start + (int) call(height, span) > top
                        && (int) call(x, loc) < 4 && (int) call(width, span) > 0) return;
            }
            call(setSize, row, large);
            return;
        }
    }
}
