package dev.lsposed.fluidcloud;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/** ColorOS can keep filtered rows attached but GONE in its last list pass. */
final class NotificationFolderHomeRows {
    private final Field preGroup, finalizeList, gone;

    private NotificationFolderHomeRows(Class<?> list) throws NoSuchFieldException {
        preGroup = Reflect.field(list, "mNotifPreGroupFilters", List.class);
        finalizeList = Reflect.field(list, "mNotifFinalizeFilters", List.class);
        gone = Reflect.field(list, "mNotifFinalizeFiltersForKeyguard", List.class);
        Reflect.field(list, "mGoneNotifList", List.class);
    }

    static NotificationFolderHomeRows resolve(Class<?> list, Method build) {
        // The older List/List renderer also has the three fields, but not the tested section map.
        if (build.getParameterTypes()[2] != Map.class) return null;
        try {
            Reflect.method(build.getReturnType(), "getKeepGone", boolean.class);
            return new NotificationFolderHomeRows(list);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    boolean earlyPass(Object builder, Object filters) {
        if (builder == null || filters == null) return false;
        Object last = Reflect.get(gone, builder);
        // Lists may be equal when empty. Never defer exclusion in the final or an unknown pass.
        return last != null && filters != last
                && (filters == Reflect.get(preGroup, builder) || filters == Reflect.get(finalizeList, builder));
    }

    static boolean homeOnly(NotificationFolderIndex index, String key, String group) {
        return !index.destinations().containsKey(key)
                && (group == null || !index.mixedGroups().contains(group));
    }
}
