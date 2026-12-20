package dev.howard.colorosenhance.controlcenter;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.function.Consumer;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Match DeformInputData.mergeTwoCols() on the preview path that bypasses LocationAlgManager. */
final class MediaResizePreview {
    private static final String QS = "com.oplus.systemui.plugins.qs.customize.";
    final Method preview, caller;
    private final Method spec, size, columns, mergeTiles, mergeGrid, mergeSpan;

    MediaResizePreview(ClassLoader loader, Class<?> span) throws ReflectiveOperationException {
        this(Class.forName(QS + "data.algorithm.DeformAlgHelper", false, loader),
                Class.forName(QS + "viewmodel.interactor.TileEditInteractor", false, loader),
                Class.forName(QS + "data.algorithm.DataConvertorKt", false, loader),
                Class.forName(QS + "data.model.TileConfig", false, loader),
                Class.forName(QS + "data.model.GridInfoEntity", false, loader), span);
    }

    MediaResizePreview(Class<?> helper, Class<?> interactor, Class<?> converter, Class<?> tile,
                       Class<?> grid, Class<?> span) throws NoSuchMethodException {
        preview = method(helper, "getActualSupportSize", List.class, tile, grid);
        caller = method(interactor, "getActualSupportSize", int.class);
        spec = method(tile, "getTileSpec");
        size = method(tile, "getSize");
        columns = method(grid, "getGridCol");
        mergeTiles = conversion(converter, List.class);
        mergeGrid = conversion(converter, grid);
        mergeSpan = conversion(converter, span);
        if (preview.getReturnType() != List.class || caller.getReturnType() != List.class
                || spec.getReturnType() != String.class || size.getReturnType() != span
                || columns.getReturnType() != int.class)
            throw new NoSuchMethodException("media preview");
    }

    private static Method conversion(Class<?> converter, Class<?> type) throws NoSuchMethodException {
        Method convert = method(converter, "mergeTwoCols", type);
        if (convert.getReturnType() != type || !Modifier.isStatic(convert.getModifiers()))
            throw new NoSuchMethodException("mergeTwoCols");
        return convert;
    }

    boolean isMedia(Object tile) {
        return "innerFake_media".equals(call(spec, tile));
    }

    interface Query { Object run(Object[] arguments) throws Throwable; }

    List<?> allowed(List<?> tiles, Object tile, Object grid, ControlCenterMedia.Sizes sizes,
                    Query query, Consumer<Throwable> report) {
        Object current = call(size, tile);
        if (!sizes.small().equals(current) && !sizes.large().equals(current)) return List.of(current);
        try {
            return checkGrid(tiles, tile, grid, current, sizes, query);
        } catch (Throwable error) {
            report.accept(error);
            return List.of(current);
        }
    }

    private List<?> checkGrid(List<?> tiles, Object tile, Object grid, Object current,
                              ControlCenterMedia.Sizes sizes, Query query) throws Throwable {
        int index = tiles.indexOf(tile);
        if (index < 0 || (int) call(columns, grid) != 4) return List.of(current);
        List<?> merged = (List<?>) call(mergeTiles, null, tiles);
        Object halfGrid = call(mergeGrid, null, grid);
        if (merged.size() != tiles.size() || !isMedia(merged.get(index))
                || (int) call(columns, halfGrid) != 2
                || !call(mergeSpan, null, current).equals(call(size, merged.get(index)))) return List.of(current);
        // The system occupancy map is two columns wide. Never retry with the four-column arguments.
        Object result = query.run(new Object[]{merged, merged.get(index), halfGrid});
        if (result instanceof List<?> valid && valid.contains(call(mergeSpan, null, sizes.small()))
                && valid.contains(call(mergeSpan, null, sizes.large())))
            return List.of(sizes.small(), sizes.large());
        return List.of(current);
    }

}
