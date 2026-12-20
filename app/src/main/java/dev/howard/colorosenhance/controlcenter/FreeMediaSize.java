package dev.howard.colorosenhance.controlcenter;

import android.view.View;
import java.lang.reflect.Method;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** The personal adapter uses half-width spans even for a card displayed in the lower grid. */
final class FreeMediaSize {
    private final ControlCenterMedia.Editor editor;
    private final Method holder, container, current, change, merge;

    FreeMediaSize(ControlCenterMedia.Editor editor, Class<?> pager, ClassLoader loader)
            throws ReflectiveOperationException {
        this.editor = editor;
        holder = method(pager, "getChildViewHolder", View.class);
        container = method(editor.bind.getDeclaringClass(), "getDeformationContainer");
        Class<?> span = editor.current.getReturnType();
        current = method(container.getReturnType(), "getCurSize");
        change = method(container.getReturnType(), "setCurSize", span);
        merge = method(Class.forName("com.oplus.systemui.plugins.qs.customize.data.algorithm.DataConvertorKt",
                false, loader), "mergeTwoCols", span);
        if (current.getReturnType() != span || change.getReturnType() != void.class
                || merge.getReturnType() != span) throw new NoSuchMethodException("QS media projection");
    }

    record Card(int index, View view, Object frame, Object small, Object large, Method current, Method change) {
        void show(int width) {
            Object span = width == 4 ? large : small;
            if (!span.equals(call(current, frame))) call(change, frame, span);
        }

        boolean handle(float x, float y, int cell) {
            float dx = view.getRight() - x, dy = view.getBottom() - y;
            return dx >= 0 && dy >= 0 && dx < cell * .62f && dy < cell * .62f;
        }
    }

    Card find(java.util.List<FreeTileGrid.Item> items, int count) {
        for (int i = 0; i < count; i++) {
            var item = items.get(i);
            Object owner = call(holder, item.owner(), item.view());
            if (!editor.bind.getDeclaringClass().isInstance(owner)) continue;
            var sizes = editor.sizes(owner);
            if (sizes == null || !editor.inflation.ready(owner)) return null;
            Object small = call(merge, null, sizes.small()), large = call(merge, null, sizes.large());
            Object frame = call(container, owner);
            if (frame == null || (int) call(editor.cols, small) != 1 || (int) call(editor.cols, large) != 2
                    || (int) call(editor.rows, small) != 2 || (int) call(editor.rows, large) != 2) return null;
            return new Card(i, item.view(), frame, small, large, current, change);
        }
        return null;
    }
}
