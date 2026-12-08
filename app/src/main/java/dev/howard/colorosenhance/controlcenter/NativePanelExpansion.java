package dev.howard.colorosenhance.controlcenter;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Both ColorOS callbacks report raw QS expansion as the first argument. */
public final class NativePanelExpansion {
    private NativePanelExpansion() { }

    public static Method controls(ClassLoader loader) throws ReflectiveOperationException {
        return controls(Class.forName("com.oplus.systemui.separate.OplusSeparateNotificationAndQSExImpl",
                false, loader));
    }

    static Method controls(Class<?> owner) throws NoSuchMethodException {
        Method callback;
        try {
            callback = owner.getDeclaredMethod("updateQSExpandFraction",
                    float.class, float.class, float.class, boolean.class);
        } catch (NoSuchMethodException oldSignatureMissing) {
            callback = owner.getDeclaredMethod("updateQSExpandFraction",
                    float.class, float.class, boolean.class);
        }
        if (callback.getReturnType() != void.class || Modifier.isStatic(callback.getModifiers()))
            throw new NoSuchMethodException("Native QS expansion callback");
        callback.setAccessible(true);
        return callback;
    }
}
