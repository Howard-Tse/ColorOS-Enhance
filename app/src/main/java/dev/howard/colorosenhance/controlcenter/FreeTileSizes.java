package dev.howard.colorosenhance.controlcenter;

import android.view.View;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Resolve the actual physical spans advertised by the live holder, not the pager's column units. */
final class FreeTileSizes {
    static final String SPAN = "tile_span_";
    static int code(int width, int height) { return width * 10 + height; }
    static boolean supported(int code) { return code == 11 || code == 21 || code == 22 || code == 41; }
    private final NativeControlCenter api;
    private final Method holder, frame, real, change, personal, merge, valid;
    private final Class<?> ordinary, plugin;
    private final Names names;
    private final Method bind, copy, id, data;
    private final java.lang.reflect.Field enabled;

    static FreeTileSizes resolve(NativeControlCenter api, Class<?> pager, ClassLoader loader) {
        try { return new FreeTileSizes(api, pager, loader); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) { return null; }
    }

    private FreeTileSizes(NativeControlCenter api, Class<?> pager, ClassLoader loader) throws ReflectiveOperationException {
        this.api = api;
        String prefix = "com.oplus.systemui.plugins.qs.customize.";
        Class<?> base = Class.forName(prefix + "view.viewholder.BaseEditableViewHolder", false, loader);
        ordinary = Class.forName(prefix + "view.viewholder.EditableTileViewHolder", false, loader);
        names = Names.resolve(base, loader);
        Class<?> model = api.size.getDeclaringClass(), span = api.size.getReturnType();
        holder = method(pager, "getChildViewHolder", View.class);
        frame = method(base, "getDeformationContainer");
        real = method(frame.getReturnType(), "getCurrRealSize");
        change = method(frame.getReturnType(), "setCurSize", span);
        personal = method(frame.getReturnType(), "setPersonalArea", boolean.class);
        merge = method(Class.forName(prefix + "data.algorithm.DataConvertorKt", false, loader), "mergeTwoCols", span);
        valid = method(model, "getAllValidSize");
        if (real.getReturnType() != span || change.getReturnType() != void.class || merge.getReturnType() != span
                || !List.class.isAssignableFrom(valid.getReturnType())) throw new NoSuchMethodException("Tile spans");
        Class<?> external = null;
        Method binding = null, duplicate = null, key = null, value = null;
        java.lang.reflect.Field flag = null;
        try {
            Class<?> type = Class.forName(prefix + "view.viewholder.EditablePluginViewHolder", false, loader);
            binding = method(type, "bindData", model);
            duplicate = method(model, "copy", long.class, span, Object.class, List.class, boolean.class);
            key = method(model, "getUniqueId");
            value = method(model, "getData");
            flag = field(model, "isEnabled");
            if (duplicate.getReturnType() == model && flag.getType() == boolean.class) external = type;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            // Ordinary tiles can still be resized on firmware without the device card.
        }
        plugin = external; bind = binding; copy = duplicate; id = key; data = value; enabled = flag;
    }

    // The adapter owns the setting. Its holder owns the external label and
    // recomputes text metrics and visibility whenever this flag changes.
    record Names(Method enabled, Method show) {
        static Names resolve(Class<?> base, ClassLoader loader) {
            try {
                Class<?> adapter = Class.forName("com.oplus.systemui.plugins.qs.customize.view.EditTileAdapter",false,loader);
                return resolve(base,adapter);
            } catch (ClassNotFoundException | LinkageError unavailable) { return null; }
        }

        static Names resolve(Class<?> base, Class<?> adapter) {
            try {
                Method enabled = method(adapter,"getTileNameEnabled");
                Method show = method(base,"setEnableTileName",boolean.class);
                if (enabled.getReturnType()!=boolean.class || show.getReturnType()!=void.class
                        || java.lang.reflect.Modifier.isStatic(enabled.getModifiers())
                        || java.lang.reflect.Modifier.isStatic(show.getModifiers())) return null;
                return new Names(enabled,show);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
        }

        java.util.function.Consumer<Boolean> bind(Object owner, Object adapter) {
            if (!enabled.getDeclaringClass().isInstance(adapter) || !show.getDeclaringClass().isInstance(owner))
                return null;
            return visible -> call(show,owner,visible==null ? call(enabled,adapter) : visible);
        }
    }

    record Binding(List<Integer> sizes, java.util.function.IntConsumer render,Object holder,Object compact,
                   java.util.function.Consumer<Boolean> name) {
        Binding(List<Integer> sizes,java.util.function.IntConsumer render) {
            this(sizes,render,null,null,null);
        }

        void label(boolean named, int code) {
            if (name!=null) name.accept(named ? Boolean.valueOf(code==11) : null);
        }
    }

    Binding find(FreeTileGrid.Item item, Object model, Object adapter, boolean upper, int original) {
        Object owner = call(holder, item.owner(), item.view());
        boolean device = upper && plugin != null && plugin.isInstance(owner);
        if (!device && !ordinary.isInstance(owner)) return null;
        if (!(call(valid, model) instanceof List<?> sizes) || sizes.size() < 2) return null;
        var choices = new HashMap<Integer,Object>();
        for (Object shape : sizes) {
            int width = (int) call(api.colSpan, shape), height = (int) call(api.rowSpan, shape);
            if (height < 1 || height > 2 || width < 1 || width > 4) continue;
            int size = code(width,height);
            if (device ? size == 21 || size == 41 : size == 11 || size == 21 || size == 22)
                choices.put(size, shape);
        }
        if (!choices.containsKey(original) || choices.size() < 2) return null;
        Object container = call(frame, owner);
        if (container == null) return null;
        return new Binding(choices.keySet().stream().sorted().toList(), size -> {
            Object shape = choices.get(size);
            if (shape == null || shape.equals(call(real, container))) return;
            // A personal slot is two physical columns. A one-cell icon needs the regular
            // frame's unit conversion, while the adapter keeps its original model.
            boolean merged = upper && size != 11;
            Object nativeShape = merged ? call(merge, null, shape) : shape;
            if (device) {
                Object entry = size == original ? model : call(copy, model, call(id, model), nativeShape,
                        call(data, model), sizes, get(enabled, model));
                call(bind, owner, entry);
            } else {
                if (upper) call(personal, container, merged);
                call(change, container, nativeShape);
            }
        },device?null:owner,device?null:choices.get(21),device || names==null ? null : names.bind(owner,adapter));
    }
}
