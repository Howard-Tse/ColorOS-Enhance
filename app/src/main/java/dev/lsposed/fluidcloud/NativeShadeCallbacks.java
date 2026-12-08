package dev.lsposed.fluidcloud;

import android.os.Bundle;
import java.lang.reflect.Method;

/** The same two native state-change events can run as methods or Kotlin function references. */
record NativeShadeCallbacks(Method panel, Method seamless, Class<?> dispatcherOwner, Object skippedResult) {
    private static final String PANEL = "onPanelExpandFractionChange";
    private static final String SEAMLESS = "onSeamlessExpandStart";
    private static final String HANDLER = "com.oplus.systemui.plugins.seedling.plugin.process.StateChangeHandler";

    static NativeShadeCallbacks resolve(ClassLoader loader) throws ReflectiveOperationException {
        try {
            Class<?> handler = Reflect.type(loader, HANDLER);
            return new NativeShadeCallbacks(Reflect.method(handler, PANEL, void.class, Bundle.class),
                    Reflect.method(handler, SEAMLESS, void.class, Bundle.class), null, null);
        } catch (ClassNotFoundException | NoSuchMethodException directMissing) {
            Class<?> handler = Reflect.type(loader, "com.oplus.systemui.plugins.seedling.plugin.process.c");
            Method dispatch = Reflect.signature(handler.getSuperclass(), Object.class, Bundle.class);
            Class<?> unit = Reflect.type(loader, "kotlin.Unit");
            var instance = Reflect.uniqueField(unit, field -> !Reflect.instance(field) && field.getType() == unit);
            return new NativeShadeCallbacks(dispatch, dispatch, handler, Reflect.get(instance, null));
        }
    }

    boolean panelEvent(Object owner, Bundle data) {
        return dispatcherOwner == null || matches(owner, data, PANEL);
    }

    boolean seamlessEvent(Object owner, Bundle data) {
        return dispatcherOwner == null || matches(owner, data, SEAMLESS);
    }

    private boolean matches(Object owner, Bundle data, String event) {
        return dispatcherOwner.isInstance(owner) && data != null && event.equals(data.getString("state"));
    }

}
